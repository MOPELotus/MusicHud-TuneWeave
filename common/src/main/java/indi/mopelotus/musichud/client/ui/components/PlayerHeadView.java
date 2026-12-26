package indi.mopelotus.musichud.client.ui.components;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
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
import indi.mopelotus.musichud.mixin.HttpTextureAccessor;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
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
        if (resolved != null && !resolved.equals(skin)) cancelPendingDownload();
        if (supplier == null || resolved != null) skin = resolved;
        if (skin == null) {
            clearImages();
            return;
        }
        if (skin.equals(lastRenderedSkin)) return;
        ResourceLocation requestedSkin = skin;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;

        NativeImage skinImage = null;
        boolean readFromStream = false;
        try {
            SkinImageResult skinImageResult;
            if (RenderSystem.isOnRenderThread()) {
                skinImageResult = loadSkinImage(requestedSkin);
            } else {
                skinImageResult = ClientGraphicsResources.RENDER.submit(minecraft::execute,
                        () -> loadSkinImage(requestedSkin)).get();
            }
            skinImage = skinImageResult.skinImage;
            readFromStream = skinImageResult.readFromStream;
            if (skinImage == null && skinImageResult.downloadUrl != null
                    && generation == bindingGeneration && Objects.equals(skin, requestedSkin)) {
                downloadAndRenderSkin(skinImageResult.downloadUrl, requestedSkin);
                return;
            }
            if (skinImage == null || generation != bindingGeneration || !Objects.equals(skin, requestedSkin)) return;

            // The local texture can become available while the HTTP result is queued.
            cancelPendingDownload();
            renderFromNativeImage(skinImage, requestedSkin, generation);
        } catch (Exception e) {
            if (!ClientGraphicsResources.RENDER.isStopped()) logger.warn(e);
        } finally {
            if (readFromStream && skinImage != null) {
                skinImage.close();
            }
        }
    }

    private void renderFromNativeImage(NativeImage skinImage, ResourceLocation requestedSkin, long generation) {
        try (NativeImage faceNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false);
             NativeImage hatNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false)) {
            skinImage.copyRect(faceNat, SKIN_FACE_U, SKIN_FACE_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);
            skinImage.copyRect(hatNat, SKIN_HAT_U, SKIN_HAT_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);
            Image nextFace = null;
            Image nextHat = null;
            try (Bitmap faceBitmap = ImageUtils.convertNativeImageToBitmap(faceNat);
                 Bitmap hatBitmap = ImageUtils.convertNativeImageToBitmap(hatNat)) {
                nextFace = ClientGraphicsResources.createImage(faceBitmap);
                nextHat = ClientGraphicsResources.createImage(hatBitmap);
                if (nextFace == null || nextHat == null || generation != bindingGeneration
                        || !Objects.equals(skin, requestedSkin) || ClientGraphicsResources.RENDER.isStopped()) return;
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
                ClientGraphicsResources.releaseImage(previousFace);
                ClientGraphicsResources.releaseImage(previousHat);
                if (onAvatarStateChanged != null) onAvatarStateChanged.run();
            } finally {
                ClientGraphicsResources.releaseImage(nextFace);
                ClientGraphicsResources.releaseImage(nextHat);
            }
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
                renderFromNativeImage(image, requestedSkin, bindingGeneration);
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

    private @NotNull PlayerHeadView.SkinImageResult loadSkinImage(ResourceLocation requestedSkin) {
        NativeImage skinImage = null;
        Minecraft minecraft = Minecraft.getInstance();
        boolean readFromStream = false;
        String downloadUrl = null;
        AbstractTexture texture = minecraft.getTextureManager().getTexture(requestedSkin);
        if (texture instanceof DynamicTexture dt) {
            NativeImage pixels = dt.getPixels();
            if (pixels != null) {
                skinImage = new NativeImage(pixels.getWidth(), pixels.getHeight(), false);
                skinImage.copyFrom(pixels);
                readFromStream = true;
            }
        } else if (texture instanceof HttpTextureAccessor http) {
            var file = http.music_hud$cacheFile();
            if (file != null && file.isFile()) {
                try (InputStream stream = Files.newInputStream(file.toPath())) {
                    skinImage = NativeImage.read(stream);
                    readFromStream = true;
                } catch (Exception ignored) {
                    // Minecraft may still be writing the cache. Retry on the next pre-draw.
                }
            }
            if (skinImage == null) downloadUrl = http.music_hud$url();
        } else {
            try {
                var resource = minecraft.getResourceManager()
                        .getResource(requestedSkin).orElse(null);
                if (resource != null) {
                    try (InputStream stream = resource.open()) {
                        skinImage = NativeImage.read(stream);
                        readFromStream = true;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new SkinImageResult(skinImage, readFromStream, downloadUrl);
    }

    private record SkinImageResult(NativeImage skinImage, boolean readFromStream, String downloadUrl) {
    }
}
