package indi.mopelotus.musichud.client.ui.components;

import com.mojang.blaze3d.platform.NativeImage;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.ImageDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.image.NativeImageAccess;
import indi.mopelotus.musichud.mixin.HttpTextureAccessor;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

public class PlayerHeadView extends FrameLayout {
    private static final long RETRY_NANOS = 1_000_000_000L;
    private static final int HEAD_SIZE = 8;
    private static final int SKIN_FACE_U = 8;
    private static final int SKIN_FACE_V = 8;
    private static final int SKIN_HAT_U = 40;
    private static final int SKIN_HAT_V = 8;
    private static final float FACE_SCALE = 0.87f;
    private static final Logger logger = MusicHud.getLogger(PlayerHeadView.class);
    private final ImageView faceView;
    private final ImageView hatView;
    @Getter
    private Supplier<ResourceLocation> playerSkinSupplier;
    @Setter
    @Getter
    private ResourceLocation skin;
    private ResourceLocation lastRenderedSkin;
    private Image faceImage;
    private Image hatImage;
    private Runnable onAvatarStateChanged;
    private long bindingGeneration;
    private CompletableFuture<SkinImageResult> pendingSkin;
    private long lastFailureNanos;
    private CompletableFuture<?> pendingDownload;
    private String pendingDownloadUrl;
    private long downloadGeneration;

    public void setOnAvatarStateChangedListener(Runnable listener) {
        onAvatarStateChanged = listener;
    }

    public boolean isAvatarReady() {
        return faceImage != null;
    }

    private final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
        updateHeadImage();
        return true;
    };

    public PlayerHeadView(Context context) {
        super(context);
        faceView = new ImageView(context);
        faceView.setScaleType(ImageView.ScaleType.FIT_XY);
        hatView = new ImageView(context);
        hatView.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(faceView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        addView(hatView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int w = right - left;
        int h = bottom - top;
        if (w > 0 && h > 0) {
            faceView.setPivotX(w / 2f);
            faceView.setPivotY(h / 2f);
            faceView.setScaleX(FACE_SCALE);
            faceView.setScaleY(FACE_SCALE);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        bindingGeneration++;
        lastRenderedSkin = null;
        getViewTreeObserver().addOnPreDrawListener(preDrawListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        bindingGeneration++;
        super.onDetachedFromWindow();
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
        clearImages();
        lastRenderedSkin = null;
    }

    public void setPlayerSkinSupplier(@Nullable Supplier<ResourceLocation> playerSkinSupplier) {
        boolean changed = playerSkinSupplier == null || this.playerSkinSupplier != playerSkinSupplier;
        long generation = ++bindingGeneration;
        this.playerSkinSupplier = playerSkinSupplier;
        if (changed) {
            skin = null;
            clearImages();
        }
        if (generation == bindingGeneration) updateHeadImage();
    }

    private void updateHeadImage() {
        if (ClientGraphicsResources.RENDER.isStopped()) return;
        long generation = bindingGeneration;
        Supplier<ResourceLocation> supplier = playerSkinSupplier;
        ResourceLocation resolved = supplier == null ? null : supplier.get();
        // A supplier may synchronously trigger a clear/rebind while resolving.
        if (generation != bindingGeneration || supplier != playerSkinSupplier) return;
        if (resolved != null && !resolved.equals(skin)) {
            pendingSkin = null;
            lastFailureNanos = 0;
            cancelPendingDownload();
            skin = resolved;
        }
        // Keep a latched skin during a transient player-list miss. A new binding clears it above.
        if (skin == null || skin.equals(lastRenderedSkin) || pendingSkin != null || !isAttachedToWindow()) return;
        if (lastFailureNanos != 0 && System.nanoTime() - lastFailureNanos < RETRY_NANOS) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        ResourceLocation requestedSkin = skin;
        // Minecraft owns dynamic textures. Copy their pixels on its thread without waiting in pre-draw.
        var request = ClientGraphicsResources.RENDER.submit(minecraft, () -> loadSkinImage(requestedSkin));
        pendingSkin = request;
        request.whenComplete((result, failure) -> MuiModApi.postToUiThread(() -> {
            // Request identity also rejects A -> B -> A, detach and same-skin player changes.
            if (pendingSkin != request) return;
            pendingSkin = null;
            if (ClientGraphicsResources.RENDER.isStopped() || !requestedSkin.equals(skin)
                    || requestedSkin.equals(lastRenderedSkin) || !isAttachedToWindow()) return;
            lastFailureNanos = System.nanoTime();
            if (failure != null) {
                logger.debug("Failed to load player skin {}", requestedSkin, failure);
                return;
            }
            if (result == null) return;
            if (result.downloadUrl != null) {
                downloadAndRenderSkin(result.downloadUrl, requestedSkin);
                return;
            }
            cancelPendingDownload();
            try {
                renderHead(result, requestedSkin, bindingGeneration);
            } catch (RuntimeException error) {
                if (!ClientGraphicsResources.RENDER.isStopped()) logger.debug("Failed to display player skin", error);
            }
        }));
    }

    // Only the two small ARGB arrays cross threads. A discarded callback owns no native resources.
    private static SkinImageResult copyHead(NativeImage image) {
        if (image.getWidth() < SKIN_HAT_U + HEAD_SIZE || image.getHeight() < SKIN_HAT_V + HEAD_SIZE) return null;
        return new SkinImageResult(copyLayer(image, SKIN_FACE_U, SKIN_FACE_V),
                copyLayer(image, SKIN_HAT_U, SKIN_HAT_V), null);
    }

    private static int[] copyLayer(NativeImage image, int u, int v) {
        int[] pixels = new int[HEAD_SIZE * HEAD_SIZE];
        for (int y = 0; y < HEAD_SIZE; y++) {
            for (int x = 0; x < HEAD_SIZE; x++) {
                pixels[y * HEAD_SIZE + x] = NativeImageAccess.argb(image.getPixelRGBA(u + x, v + y));
            }
        }
        return pixels;
    }

    private void renderHead(SkinImageResult pixels, ResourceLocation requestedSkin, long generation) {
        Image nextFace = null;
        Image nextHat = null;
        try (Bitmap faceBitmap = Bitmap.createBitmap(HEAD_SIZE, HEAD_SIZE, Bitmap.Format.RGBA_8888);
             Bitmap hatBitmap = Bitmap.createBitmap(HEAD_SIZE, HEAD_SIZE, Bitmap.Format.RGBA_8888)) {
            faceBitmap.setPixels(pixels.face, 0, HEAD_SIZE, 0, 0, HEAD_SIZE, HEAD_SIZE);
            hatBitmap.setPixels(pixels.hat, 0, HEAD_SIZE, 0, 0, HEAD_SIZE, HEAD_SIZE);
            nextFace = ClientGraphicsResources.createImage(faceBitmap);
            nextHat = ClientGraphicsResources.createImage(hatBitmap);
            if (nextFace == null || nextHat == null || generation != bindingGeneration
                    || !requestedSkin.equals(skin) || ClientGraphicsResources.RENDER.isStopped()) return;
            var resources = getContext().getResources();
            var faceDrawable = new ImageDrawable(resources, nextFace);
            var hatDrawable = new ImageDrawable(resources, nextHat);
            faceDrawable.setFilter(false);
            hatDrawable.setFilter(false);
            Image previousFace = faceImage;
            Image previousHat = hatImage;
            faceView.setImageDrawable(faceDrawable);
            hatView.setImageDrawable(hatDrawable);
            faceImage = nextFace;
            hatImage = nextHat;
            nextFace = nextHat = null;
            lastRenderedSkin = requestedSkin;
            lastFailureNanos = 0;
            ClientGraphicsResources.releaseImage(previousFace);
            ClientGraphicsResources.releaseImage(previousHat);
            if (onAvatarStateChanged != null) onAvatarStateChanged.run();
        } finally {
            ClientGraphicsResources.releaseImage(nextFace);
            ClientGraphicsResources.releaseImage(nextHat);
        }
    }

    /** Same URL path as upstream, with bounded public-media transport and privately owned pixels. */
    private void downloadAndRenderSkin(String url, ResourceLocation requestedSkin) {
        if (url.equals(pendingDownloadUrl)) return;
        cancelPendingDownload();
        pendingDownloadUrl = url;
        long generation = downloadGeneration;
        pendingDownload = ImageUtils.downloadAsync(url, stream -> {
            try { return stream.readAllBytes(); }
            catch (java.io.IOException failure) { throw new UncheckedIOException(failure); }
        }, false).thenAccept(bytes -> MuiModApi.postToUiThread(() -> {
            // Attaching or rebinding the same player refreshes the supplier lookup, not the download.
            if (generation != downloadGeneration || !requestedSkin.equals(skin)
                    || ClientGraphicsResources.RENDER.isStopped()) return;
            try (NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes))) {
                var pixels = copyHead(image);
                if (pixels != null) renderHead(pixels, requestedSkin, bindingGeneration);
            } catch (Exception failure) {
                logger.debug("Failed to decode player skin", failure);
            }
        })).exceptionally(failure -> {
            if (!ClientGraphicsResources.RENDER.isStopped()) logger.debug("Failed to load player skin", failure);
            return null;
        });
    }

    private void cancelPendingDownload() {
        downloadGeneration++;
        if (pendingDownload != null) pendingDownload.cancel(true);
        pendingDownload = null;
        pendingDownloadUrl = null;
    }

    private void clearImages() {
        pendingSkin = null;
        lastFailureNanos = 0;
        cancelPendingDownload();
        Image previousFace = faceImage;
        Image previousHat = hatImage;
        boolean wasReady = previousFace != null;
        faceImage = hatImage = null;
        lastRenderedSkin = null;
        faceView.setImageDrawable(null);
        hatView.setImageDrawable(null);
        ClientGraphicsResources.releaseImage(previousFace);
        ClientGraphicsResources.releaseImage(previousHat);
        if (wasReady && onAvatarStateChanged != null) onAvatarStateChanged.run();
    }

    private @Nullable SkinImageResult loadSkinImage(ResourceLocation requestedSkin) {
        Minecraft minecraft = Minecraft.getInstance();
        AbstractTexture texture = minecraft.getTextureManager().getTexture(requestedSkin);
        if (texture instanceof DynamicTexture dt) {
            NativeImage pixels = dt.getPixels();
            return pixels == null ? null : copyHead(pixels);
        }
        if (texture instanceof HttpTextureAccessor http) {
            var file = http.music_hud$cacheFile();
            if (file != null && file.isFile()) {
                try (InputStream stream = Files.newInputStream(file.toPath());
                     NativeImage image = NativeImage.read(stream)) {
                    var pixels = copyHead(image);
                    if (pixels != null) return pixels;
                } catch (Exception ignored) {
                    // The cache may still be incomplete. Keep the bounded HTTP fallback.
                }
            }
            String url = http.music_hud$url();
            return url == null ? null : new SkinImageResult(null, null, url);
        }
        try {
            var resource = minecraft.getResourceManager().getResource(requestedSkin).orElse(null);
            if (resource != null) {
                try (InputStream stream = resource.open(); NativeImage image = NativeImage.read(stream)) {
                    return copyHead(image);
                }
            }
        } catch (Exception error) {
            logger.debug("Failed to read player skin pixels {}", requestedSkin, error);
        }
        return null;
    }

    private record SkinImageResult(int[] face, int[] hat, String downloadUrl) {}
}
