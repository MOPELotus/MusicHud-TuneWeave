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
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

public class PlayerHeadView extends FrameLayout {
    private static final long RETRY_NANOS = 1_000_000_000L;
    private static final long INITIAL_RETRY_MS = 2_000;
    private static final long MAX_RETRY_MS = 30_000;
    private static final int HEAD_SIZE = 8;
    private static final int TEXTURE_WIDTH = 2 * HEAD_SIZE;
    private static final int SKIN_FACE_U = 8;
    private static final int SKIN_FACE_V = 8;
    private static final int SKIN_HAT_U = 40;
    private static final int SKIN_HAT_V = 8;
    private static final float FACE_SCALE = 0.87f;
    private static final Logger logger = MusicHud.getLogger(PlayerHeadView.class);
    // UI thread only. A pending read owns no native resources. A live texture has one user per view.
    private static final Map<ResourceLocation, CompletableFuture<SkinImageResult>> PENDING = new HashMap<>();
    private static final Map<ResourceLocation, HeadTexture> ACTIVE = new HashMap<>();
    private final ImageView faceView;
    private final ImageView hatView;
    @Getter
    private Supplier<ResourceLocation> playerSkinSupplier;
    @Setter
    @Getter
    private ResourceLocation skin;
    private HeadTexture headTexture;
    private Runnable onAvatarStateChanged;
    private long bindingGeneration;
    private long readGeneration;
    private CompletableFuture<SkinImageResult> pendingSkin;
    private long lastFailureNanos;
    private CompletableFuture<?> pendingDownload;
    private String pendingDownloadUrl;
    private long downloadGeneration;
    private long retryDelayMs = INITIAL_RETRY_MS;
    private Runnable retryDownload;

    public void setOnAvatarStateChangedListener(Runnable listener) {
        onAvatarStateChanged = listener;
    }

    public boolean isAvatarReady() {
        return headTexture != null && !headTexture.image.isClosed();
    }

    private boolean isShowing(ResourceLocation id) {
        return headTexture != null && id.equals(headTexture.skin);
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
        getViewTreeObserver().addOnPreDrawListener(preDrawListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        bindingGeneration++;
        super.onDetachedFromWindow();
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
        clearImages();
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
        if (skin == null || isShowing(skin) || pendingSkin != null || !isAttachedToWindow()) return;
        if (lastFailureNanos != 0 && System.nanoTime() - lastFailureNanos < RETRY_NANOS) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || ClientGraphicsResources.isUiStopped()) return;
        ResourceLocation requestedSkin = skin;
        if (tryRenderHead(requestedSkin, null)) return;
        // Minecraft owns dynamic textures. Copy their pixels on its thread without waiting in pre-draw.
        var request = PENDING.compute(requestedSkin, (id, current) -> {
            if (current != null && !current.isDone()) return current;
            return ClientGraphicsResources.RENDER.submit(minecraft, () -> loadSkinImage(id));
        });
        long attempt = ++readGeneration;
        pendingSkin = request;
        request.whenComplete((result, failure) -> MuiModApi.postToUiThread(() -> {
            PENDING.remove(requestedSkin, request);
            // A -> B -> A can subscribe twice to the same in-flight read.
            if (attempt != readGeneration || pendingSkin != request) return;
            pendingSkin = null;
            if (ClientGraphicsResources.RENDER.isStopped() || ClientGraphicsResources.isUiStopped()
                    || !requestedSkin.equals(skin) || isShowing(requestedSkin) || !isAttachedToWindow()) return;
            lastFailureNanos = System.nanoTime();
            if (failure != null) {
                logger.debug("Failed to load player skin {}", requestedSkin, failure);
                return;
            }
            if (result != null && !tryRenderHead(requestedSkin, result.pixels) && result.downloadUrl != null) {
                downloadAndRenderSkin(result.downloadUrl, requestedSkin);
            }
        }));
    }

    // Pack the two 8x8 layers side by side before leaving the owner of the borrowed skin.
    private static @Nullable SkinImageResult copyHead(NativeImage image) {
        if (image.format() != NativeImage.Format.RGBA
                || image.getWidth() < SKIN_HAT_U + HEAD_SIZE || image.getHeight() < SKIN_HAT_V + HEAD_SIZE) {
            return null;
        }
        int[] pixels = new int[TEXTURE_WIDTH * HEAD_SIZE];
        for (int y = 0; y < HEAD_SIZE; y++) {
            for (int x = 0; x < HEAD_SIZE; x++) {
                int offset = y * TEXTURE_WIDTH + x;
                pixels[offset] = NativeImageAccess.argb(image.getPixelRGBA(SKIN_FACE_U + x, SKIN_FACE_V + y));
                pixels[offset + HEAD_SIZE] = NativeImageAccess.argb(image.getPixelRGBA(SKIN_HAT_U + x, SKIN_HAT_V + y));
            }
        }
        return new SkinImageResult(pixels, null);
    }

    // A null pixel array only looks up an existing upload, including one made by a sibling callback.
    private boolean tryRenderHead(ResourceLocation requestedSkin, int @Nullable [] pixels) {
        long generation = bindingGeneration;
        HeadTexture next = null;
        try {
            next = HeadTexture.acquire(requestedSkin, pixels);
            if (next == null || generation != bindingGeneration || !requestedSkin.equals(skin)
                    || !isAttachedToWindow() || ClientGraphicsResources.RENDER.isStopped()) return false;
            var resources = getContext().getResources();
            var faceDrawable = new ImageDrawable(resources, next.image);
            var hatDrawable = new ImageDrawable(resources, next.image);
            faceDrawable.setSrcRect(0, 0, HEAD_SIZE, HEAD_SIZE);
            hatDrawable.setSrcRect(HEAD_SIZE, 0, TEXTURE_WIDTH, HEAD_SIZE);
            faceDrawable.setFilter(false);
            hatDrawable.setFilter(false);
            HeadTexture previous = headTexture;
            faceView.setImageDrawable(faceDrawable);
            hatView.setImageDrawable(hatDrawable);
            headTexture = next;
            next = null;
            lastFailureNanos = 0;
            cancelPendingDownload();
            if (previous != null) previous.release();
            if (onAvatarStateChanged != null) onAvatarStateChanged.run();
            return true;
        } catch (RuntimeException error) {
            if (!ClientGraphicsResources.RENDER.isStopped()) logger.debug("Failed to display player skin", error);
            return false;
        } finally {
            if (next != null) next.release();
        }
    }

    // Register the whole owner so UI shutdown also removes the lookup entry before closing the image.
    private static final class HeadTexture implements AutoCloseable {
        private final ResourceLocation skin;
        private final Image image;
        private int users;

        private HeadTexture(ResourceLocation skin, Image image) {
            this.skin = skin;
            this.image = image;
        }

        static @Nullable HeadTexture acquire(ResourceLocation skin, int @Nullable [] pixels) {
            HeadTexture texture = ACTIVE.get(skin);
            if (texture == null) {
                if (pixels == null) return null;
                try (Bitmap bitmap = Bitmap.createBitmap(TEXTURE_WIDTH, HEAD_SIZE, Bitmap.Format.RGBA_8888)) {
                    bitmap.setPixels(pixels, 0, TEXTURE_WIDTH, 0, 0, TEXTURE_WIDTH, HEAD_SIZE);
                    bitmap.setImmutable();
                    texture = ClientGraphicsResources.createUiResource(() -> {
                        Image image = Image.createTextureFromBitmap(bitmap);
                        return image == null ? null : new HeadTexture(skin, image);
                    });
                }
                if (texture == null) return null;
                ACTIVE.put(skin, texture);
            }
            texture.users++;
            return texture;
        }

        void release() {
            if (--users == 0) ClientGraphicsResources.releaseUiResource(this);
        }

        @Override public void close() {
            ACTIVE.remove(skin, this);
            image.close();
        }
    }

    /** Same URL path as upstream, with bounded public-media transport and privately owned pixels. */
    private void downloadAndRenderSkin(String url, ResourceLocation requestedSkin) {
        if (!url.equals(pendingDownloadUrl)) {
            cancelPendingDownload();
            pendingDownloadUrl = url;
        }
        if (pendingDownload != null || retryDownload != null) return;
        long generation = ++downloadGeneration;
        CompletableFuture<byte[]> download;
        try {
            download = ImageUtils.downloadAsync(url, stream -> {
                try { return stream.readAllBytes(); }
                catch (java.io.IOException failure) { throw new UncheckedIOException(failure); }
            }, false);
        } catch (RuntimeException failure) {
            download = CompletableFuture.failedFuture(failure);
        }
        // ImageUtils shares the source bytes. Only this view's dependent stage is cancellable here.
        pendingDownload = download.whenComplete((bytes, failure) -> MuiModApi.postToUiThread(() -> {
            // Attaching or rebinding the same player refreshes the supplier lookup, not the download.
            if (generation != downloadGeneration || !requestedSkin.equals(skin)
                    || ClientGraphicsResources.RENDER.isStopped() || ClientGraphicsResources.isUiStopped()) return;
            pendingDownload = null;
            if (tryRenderHead(requestedSkin, null)) return;
            if (failure != null) {
                logger.debug("Failed to load player skin", failure);
            } else {
                try (NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes))) {
                    var pixels = copyHead(image);
                    if (pixels != null) tryRenderHead(requestedSkin, pixels.pixels);
                } catch (Exception error) {
                    logger.debug("Failed to decode or display player skin", error);
                }
            }
            // A successful render can synchronously notify a listener that rebinds the view.
            if (generation != downloadGeneration) return;
            retryDownload = () -> {
                if (generation != downloadGeneration || retryDownload == null) return;
                retryDownload = null;
                // Recheck local pixels even on an idle screen after a recent cache miss.
                lastFailureNanos = 0;
                updateHeadImage();
            };
            if (postDelayed(retryDownload, retryDelayMs)) {
                retryDelayMs = Math.min(MAX_RETRY_MS, retryDelayMs * 2);
            } else {
                retryDownload = null;
            }
        }));
    }

    private void cancelPendingDownload() {
        downloadGeneration++;
        if (retryDownload != null) removeCallbacks(retryDownload);
        retryDownload = null;
        retryDelayMs = INITIAL_RETRY_MS;
        if (pendingDownload != null) pendingDownload.cancel(false);
        pendingDownload = null;
        pendingDownloadUrl = null;
    }

    private void clearImages() {
        pendingSkin = null;
        lastFailureNanos = 0;
        cancelPendingDownload();
        HeadTexture previous = headTexture;
        headTexture = null;
        faceView.setImageDrawable(null);
        hatView.setImageDrawable(null);
        if (previous != null) {
            previous.release();
            if (onAvatarStateChanged != null) onAvatarStateChanged.run();
        }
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
            return url == null ? null : new SkinImageResult(null, url);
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

    private record SkinImageResult(int[] pixels, String downloadUrl) {}
}
