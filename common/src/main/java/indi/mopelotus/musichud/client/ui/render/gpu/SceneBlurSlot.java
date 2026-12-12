package indi.mopelotus.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.Rect2f;
import icyllis.arc3d.core.SamplingOptions;
import icyllis.arc3d.sketch.BlendMode;
import icyllis.arc3d.sketch.Canvas;
import icyllis.arc3d.sketch.Image;
import icyllis.arc3d.sketch.Paint;
import icyllis.arc3d.sketch.Surface;
import org.jetbrains.annotations.Nullable;

/**
 * UI-thread GPU blur. Source, both separable passes, and composite belong to the same Arc3D
 * recording, so neither a partial UI submission nor a shared native GL/Vulkan image is needed.
 * The slot owns its result until the next request, invalidation or detach.
 */
public final class SceneBlurSlot {
    private final SceneOffscreen horizontal;
    private final SceneOffscreen vertical;
    private final boolean bloom;
    private final Paint tap = new Paint();
    private boolean registered;
    private boolean disabled;
    private int scale = 1;
    private Image published;

    public SceneBlurSlot() {
        this(SceneTextureFormat.RGBA8, false);
    }

    public SceneBlurSlot(SceneTextureFormat format, boolean bloom) {
        int colorType = format == SceneTextureFormat.RGBA16F
                ? ColorInfo.CT_R16G16B16A16_FLOAT : ColorInfo.CT_RGBA_8888;
        horizontal = new SceneOffscreen("musichud-blur-x", colorType);
        vertical = new SceneOffscreen("musichud-blur-y", colorType);
        this.bloom = bloom;
    }

    public void register() {
        registered = !disabled;
    }

    public void unregister() {
        registered = false;
        discardPublished();
        horizontal.close();
        vertical.close();
        tap.reset();
    }

    public void shutdown() {
        disabled = true;
        unregister();
    }

    public boolean isDisabled() {
        return disabled;
    }

    public void discardPublished() {
        if (published != null) {
            published.unref();
            published = null;
        }
    }

    public int publishedScale() {
        return scale;
    }

    public @Nullable Image image() {
        return published;
    }

    /** The returned snapshot is owned by the caller until handed to request. */
    public static @Nullable Image imageOf(@Nullable Surface surface) {
        return surface != null ? SceneCanvasLayer.snapshot(surface) : null;
    }

    public void request(Image image, float u0, float v0, float u1, float v1,
                        int width, int height, float sigma) {
        request(image, u0, v0, u1, v1, width, height, sigma, false);
    }

    /** Takes ownership of the source, including when the slot has detached. */
    public void request(Image image, float u0, float v0, float u1, float v1,
                        int width, int height, float sigma, boolean downscaleToSigma) {
        discardPublished();
        if (image == null) return;
        try {
            if (!registered || width < 1 || height < 1 || width > 8192 || height > 8192
                    || !(sigma > 0) || !Float.isFinite(sigma)
                    || !(u0 >= 0 && v0 >= 0 && u1 <= 1 && v1 <= 1 && u0 < u1 && v0 < v1)) return;
            scale = 1;
            if (downscaleToSigma || bloom) {
                while (sigma / scale > 4 && scale < 4) scale *= 2;
            }
            int w = Math.ceilDiv(width, scale);
            int h = Math.ceilDiv(height, scale);
            horizontal.ensure(w, h);
            vertical.ensure(w, h);
            if (!horizontal.isReady() || !vertical.isReady()) return;
            float lowSigma = Math.min(8f, sigma / scale);
            Rect2f crop = new Rect2f(image.getWidth() * u0, image.getHeight() * v0,
                    image.getWidth() * u1, image.getHeight() * v1);
            Image scratch = axis(image, crop, horizontal, lowSigma, true);
            if (scratch == null) return;
            try {
                published = axis(scratch, new Rect2f(0, 0, w, h), vertical, lowSigma, false);
            } finally {
                scratch.unref();
            }
        } finally {
            image.unref();
        }
    }

    private Image axis(Image source, Rect2f crop, SceneOffscreen target, float sigma, boolean x) {
        Surface surface = target.surface();
        surface.notifyWillChange();
        Canvas canvas = surface.getCanvas();
        canvas.clear(0);
        int radius = (int) Math.ceil(3 * sigma);
        float inverseVariance = -0.5f / (sigma * sigma);
        float total = 1;
        for (int i = 1; i <= radius; i++) total += 2 * weight(i, inverseVariance);
        // Dim the long-note alpha mask once, after both passes, leaving the text itself untouched.
        float gain = (bloom && !x ? 0.3f : 1f) / total;
        tap.setBlendMode(BlendMode.PLUS);
        tap.setAlpha(gain);
        sample(canvas, source, crop, target.width(), target.height(), 0, 0);
        // A bilinear sample between adjacent texels reproduces their weighted pair in one draw.
        for (int i = 1; i <= radius; i += 2) {
            float a = weight(i, inverseVariance);
            float b = i < radius ? weight(i + 1, inverseVariance) : 0;
            if (a + b <= 0) break;
            float offset = i + b / (a + b);
            tap.setAlpha((a + b) * gain);
            float dx = x ? offset : 0;
            float dy = x ? 0 : offset;
            sample(canvas, source, crop, target.width(), target.height(), dx, dy);
            sample(canvas, source, crop, target.width(), target.height(), -dx, -dy);
        }
        return SceneCanvasLayer.snapshot(surface);
    }

    private static float weight(int i, float inverseVariance) {
        return (float) Math.exp(i * i * inverseVariance);
    }

    private void sample(Canvas canvas, Image source, Rect2f crop, int w, int h, float dx, float dy) {
        canvas.drawImageRect(source, crop, new Rect2f(dx, dy, w + dx, h + dy),
                SamplingOptions.LINEAR, tap, Canvas.SRC_RECT_CONSTRAINT_FAST);
    }
}
