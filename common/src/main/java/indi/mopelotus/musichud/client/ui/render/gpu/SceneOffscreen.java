package indi.mopelotus.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.ColorSpaces;
import icyllis.arc3d.core.ImageInfo;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.granite.GraniteSurface;
import icyllis.arc3d.sketch.Image;
import icyllis.arc3d.sketch.Surface;
import icyllis.modernui.core.Core;
import indi.mopelotus.musichud.client.utils.text.EmojiAwareCanvas;
import icyllis.modernui.graphics.Canvas;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A reusable RGBA8 premultiplied arc3d target that a view subtree is drawn into. Wraps the
 * create/clear/translate/snapshot sequence so every offscreen isolation keeps its canvas state
 * balanced; an unbalanced translate leaks into the next frame because the surface canvas is reused.
 */
@SuppressWarnings("UnstableApiUsage")
public final class SceneOffscreen {
    public interface Content {
        void draw(@NotNull Canvas canvas);
    }

    private final String label;
    private final int colorType;
    private Surface surface;
    private int width;
    private int height;

    public SceneOffscreen(@NotNull String label) {
        this(label, ColorInfo.CT_RGBA_8888);
    }

    SceneOffscreen(@NotNull String label, int colorType) {
        this.label = label;
        this.colorType = colorType;
    }

    public @Nullable Surface surface() {
        return surface;
    }

    public boolean isReady() {
        return surface != null;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * @return true when the target was (re)created, i.e. any cached content is stale
     */
    public boolean ensure(int width, int height) {
        if (surface != null && this.width == width && this.height == height) {
            return false;
        }
        release();
        if (width < 1 || height < 1 || width > 8192 || height > 8192) {
            return false;
        }
        try {
            var context = Core.requireUiRecordingContext();
            surface = GraniteSurface.makeRenderTarget(context,
                    ImageInfo.make(width, height,
                            colorType, ColorInfo.AT_PREMUL, ColorSpaces.SRGB),
                    false, Engine.SurfaceOrigin.kUpperLeft, label);
            this.width = width;
            this.height = height;
            return surface != null;
        } catch (RuntimeException failure) {
            release();
            return false;
        }
    }

    /** Draws the content into the target, translated by {@code (dx, dy)}. Does not snapshot. */
    public boolean render(float dx, float dy, @NotNull Content content) {
        if (surface == null) {
            return false;
        }
        surface.notifyWillChange();
        var recordCanvas = surface.getCanvas();
        recordCanvas.clear(0);
        Canvas canvas = EmojiAwareCanvas.create(recordCanvas);
        canvas.save();
        try {
            canvas.translate(dx, dy);
            content.draw(canvas);
        } finally {
            canvas.restore();
        }
        return true;
    }

    /** Same as {@link #render} but also snapshots the result. The caller owns the returned image. */
    public @Nullable Image renderSnapshot(float dx, float dy, @NotNull Content content) {
        if (!render(dx, dy, content)) {
            return null;
        }
        return SceneCanvasLayer.snapshot(surface);
    }

    public void release() {
        if (surface != null) {
            surface.unref();
            surface = null;
        }
        width = 0;
        height = 0;
    }

    public void close() {
        release();
    }
}
