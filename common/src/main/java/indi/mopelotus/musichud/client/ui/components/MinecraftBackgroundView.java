package indi.mopelotus.musichud.client.ui.components;

import icyllis.arc3d.core.RefCnt;
import icyllis.arc3d.core.SamplingOptions;
import icyllis.arc3d.sketch.Image;
import icyllis.arc3d.sketch.Paint;
import icyllis.arc3d.sketch.Vertices;
import icyllis.arc3d.sketch.shaders.ImageShader;
import icyllis.arc3d.sketch.shaders.Shader;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.pipeline.ArcCanvas;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.View;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.ImagePublication;
import indi.mopelotus.musichud.client.ui.render.FluidBackgroundSettings;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneBlurSlot;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.interfaces.Unregister;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Bottom layer of the music window. Minecraft draws the blurred world underneath. The UI thread
 * bakes the cover once per source or radius change, then animates the two sampling transforms.
 * All texture reads and writes stay in the host's own Arc3D recording on both graphics backends.
 */
public final class MinecraftBackgroundView extends View {
    private static MinecraftBackgroundView active;
    private final ArtworkOverrides overrides = new ArtworkOverrides();
    private final ImagePublication<ImageTextureData> publication =
            new ImagePublication<>(MuiModApi::postToUiThread, ImageTextureData::close);
    private final Paint paint = new Paint();
    private final CoverWarp warp = new CoverWarp();
    private Unregister subscription;
    private String requested;
    private Cover current;
    private Cover previous;
    private long changedAt;
    private long attachedAt;

    public MinecraftBackgroundView(Context context) {
        super(context);
        setWillNotDraw(false);
    }

    /** A fully transparent background stops scheduling frames until the slider changes. */
    public static void refreshOpacity() {
        if (active != null) active.invalidate();
    }

    /** Register on attach, even with a null URL, so async updates preserve the route order. */
    public static void setArtworkOverride(Object owner, String url) {
        var target = active;
        if (target != null && target.overrides.set(owner, url)) target.refresh();
    }

    public static void clearArtworkOverride(Object owner) {
        var target = active;
        if (target != null && target.overrides.remove(owner)) target.refresh();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        active = this;
        attachedAt = System.nanoTime();
        subscription = NowPlayingInfo.getInstance().addPlaybackStateListener(ignored ->
                MuiModApi.postToUiThread(() -> {
                    if (active == this) refresh();
                }));
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (active == this) active = null;
        publication.next();
        if (subscription != null) subscription.unregister();
        subscription = null;
        requested = null;
        overrides.clear();
        if (previous != null) previous.close();
        if (current != null) current.close();
        previous = current = null;
        paint.reset();
        super.onDetachedFromWindow();
    }

    private void refresh() {
        var detail = NowPlayingInfo.getInstance().snapshot().musicDetail();
        String url = overrides.currentOr(detail == null || detail.getAlbum() == null ? null : detail.getAlbum().getPicUrl());
        if (Objects.equals(requested, url)) return;
        requested = url;
        long ticket = publication.next();
        if (url == null || url.isBlank()) {
            transitionTo(null);
            return;
        }
        int edge = FluidBackgroundSettings.COVER_TARGET_MAX_LONG_EDGE;
        boolean owned = url.startsWith("data:");
        CompletableFuture<ImageTextureData> future = owned
                ? CompletableFuture.supplyAsync(() -> ImageUtils.loadBase64(url), MusicHud.EXECUTOR)
                : ImageUtils.downloadSquareScaledAsync(url, edge, edge);
        future.whenComplete((data, error) -> publication.complete(ticket, data, error, owned, texture -> {
            if (active != this || ClientGraphicsResources.isUiStopped()) return;
            try (var pixels = texture.convertToBitmap()) {
                var image = pixels == null ? null : ClientGraphicsResources.createImage(pixels);
                transitionTo(image == null ? null : new Cover(image));
            }
        }, failure -> transitionTo(null)));
    }

    private void transitionTo(Cover next) {
        if (previous != null) previous.close();
        previous = current;
        current = next;
        changedAt = System.nanoTime();
        invalidate();
    }

    @Override
    protected void onDraw(@NotNull Canvas canvas) {
        if (!(canvas instanceof ArcCanvas arc) || getWidth() <= 0 || getHeight() <= 0
                || (current == null && previous == null) || ClientGraphicsResources.isUiStopped()) return;
        long now = System.nanoTime();
        float seconds = (now - attachedAt) * 1e-9f;
        float t = Math.clamp((now - changedAt) * 1e-9f / FluidBackgroundSettings.COVER_TRANSITION_SECONDS, 0f, 1f);
        t = t * t * (3 - 2 * t);
        if (previous != null && t >= 1) {
            previous.close();
            previous = null;
        }
        ClientConfig config = ClientConfig.getInstance();
        float opacity = Math.clamp((float) config.getGuiBackgroundFluidOpacity(), 0f, 1f);
        if (opacity <= 0) return;
        int radius = config.getGuiBackgroundBlurRadius();
        var player = StreamAudioPlayer.getInstance();
        float extent = (float) Math.hypot(getWidth(), getHeight())
                * CoverWarp.zoom(player.reactiveBass(), player.reactiveMid());
        if (previous != null) {
            // Source-over weights sum to opacity, including when the world is partially visible.
            float oldAlpha = current == null ? opacity * (1 - t)
                    : opacity * (1 - t) / Math.max(0.0001f, 1 - opacity * t);
            drawCover(arc, previous, seconds, radius, extent, oldAlpha);
        }
        if (current != null) drawCover(arc, current, seconds, radius, extent, opacity * t);
        if (current != null || previous != null) invalidate();
    }

    private void drawCover(ArcCanvas arc, Cover cover, float seconds, int radius, float side, float opacity) {
        Image image;
        try {
            image = cover.texture(radius);
        } catch (RuntimeException | LinkageError failure) {
            cover.blur.shutdown();
            MusicHud.LOGGER.warn("Cannot prepare the cover background, keeping the world backdrop", failure);
            return;
        }
        if (image == null || opacity <= 0) return;
        float phase = seconds * FluidBackgroundSettings.COVER_DRIFT_SPEED;
        float angle = seconds * FluidBackgroundSettings.COVER_ROTATION_SPEED_DEGREES_PER_SECOND;
        var mesh = warp.mesh(seconds, image.getWidth(), image.getHeight());
        Shader shader = ImageShader.make(RefCnt.create(image), Shader.TILE_MODE_CLAMP,
                Shader.TILE_MODE_CLAMP, SamplingOptions.LINEAR, null);
        if (shader == null) return;
        var canvas = arc.getCanvas();
        paint.setShader(shader);
        canvas.save();
        try {
            canvas.clipRect(0, 0, getWidth(), getHeight());
            canvas.translate(getWidth() * 0.5f, getHeight() * 0.5f);
            float driftX = (float) Math.sin(phase) * FluidBackgroundSettings.COVER_DRIFT_X;
            float driftY = (float) Math.cos(phase) * FluidBackgroundSettings.COVER_DRIFT_Y;
            // Compose two independently moving samples with the same combined opacity.
            float top = opacity * 0.38f;
            drawLayer(canvas, mesh, angle, side, driftX, driftY, (opacity - top) / (1 - top));
            drawLayer(canvas, mesh, -angle * 0.7f + 115f, side, -driftY, driftX, top);
            canvas.drawColor(0f, 0f, 0f, opacity * (1f - FluidBackgroundSettings.BACKGROUND_OVERALL_BRIGHTNESS));
        } finally {
            paint.setShader(null);
            canvas.restore();
        }
    }

    private void drawLayer(icyllis.arc3d.sketch.Canvas canvas, Vertices mesh, float angle, float side,
                           float dx, float dy, float opacity) {
        canvas.save();
        try {
            canvas.rotate(angle);
            canvas.translate(side * dx, side * dy);
            paint.setAlpha(opacity);
            float half = side * 1.05f;
            canvas.scale(half, half);
            canvas.drawVertices(mesh, null, paint);
        } finally {
            canvas.restore();
        }
    }

    private static final class Cover {
        private final icyllis.modernui.graphics.Image source;
        private final SceneBlurSlot blur = new SceneBlurSlot();
        private int cachedRadius = -1;

        Cover(icyllis.modernui.graphics.Image source) {
            this.source = source;
            blur.register();
        }

        Image texture(int radius) {
            if (source.isClosed() || blur.isDisabled()) return null;
            if (radius != cachedRadius) {
                cachedRadius = radius;
                // The source occupies a square roughly twice the screen diagonal. Keep wide
                // filters bounded and smooth, even on high-DPI displays.
                float sigma = Math.min(32f, 4f + radius / 32f);
                var nativeImage = source.getNativeImage();
                int edge = Math.min(128, Math.min(nativeImage.getWidth(), nativeImage.getHeight()));
                blur.request(RefCnt.create(nativeImage), 0, 0, 1, 1, edge, edge, sigma, true);
            }
            return blur.image();
        }

        void close() {
            blur.unregister();
            ClientGraphicsResources.releaseImage(source);
        }
    }
}
