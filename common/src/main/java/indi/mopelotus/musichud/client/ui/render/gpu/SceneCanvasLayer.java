package indi.mopelotus.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.Rect2i;
import icyllis.arc3d.core.RefCnt;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.engine.ISurface;
import icyllis.arc3d.engine.ImageProxy;
import icyllis.arc3d.engine.ImageProxyView;
import icyllis.arc3d.granite.GraniteImage;
import icyllis.arc3d.granite.task.CopyImageTask;
import icyllis.arc3d.granite.GraniteSurface;
import icyllis.arc3d.sketch.Canvas;
import icyllis.arc3d.sketch.Image;
import icyllis.arc3d.sketch.NWayCanvas;
import icyllis.arc3d.sketch.Surface;
import indi.mopelotus.musichud.MusicHud;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;

/**
 * Resolves the surface that owns the recording behind a canvas. An alpha-animated view wraps the
 * canvas in an {@code AlphaFilterCanvas}, which owns no surface; the recording target is the single
 * proxied canvas inside it.
 */
public final class SceneCanvasLayer {
    private static final Field NWAY_CHILDREN = lookupNwayChildren();

    private SceneCanvasLayer() {
    }

    public static @Nullable Surface resolve(@Nullable Canvas canvas) {
        if (canvas == null) {
            return null;
        }
        Surface surface = canvas.getSurface();
        if (surface != null) {
            return surface;
        }
        if (NWAY_CHILDREN == null || !(canvas instanceof NWayCanvas way)) {
            return null;
        }
        try {
            Canvas[] children = (Canvas[]) NWAY_CHILDREN.get(way);
            if (children != null && children.length > 0 && children[0] != null) {
                return resolve(children[0]);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Upstream editor composition; snapshots retain the host Vulkan sampled-copy workaround. */
    public static boolean captureBackdrop(@NotNull Surface layer, @NotNull SceneOffscreen target,
                                          int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        if (width <= 0 || height <= 0) return false;
        target.ensure(width, height);
        if (!target.isReady()) return false;
        Image snapshot = snapshot(layer, left, top, right, bottom);
        if (snapshot == null) return false;
        try {
            Image scene = HudEditorBackground.image();
            if (scene == null) return target.renderImage(snapshot, width, height);
            float sx = scene.getWidth() / (float) layer.getWidth();
            float sy = scene.getHeight() / (float) layer.getHeight();
            return target.renderComposite(scene, left * sx, top * sy, right * sx, bottom * sy,
                    snapshot, width, height);
        } finally {
            snapshot.unref();
        }
    }

    /** Full snapshots must use the same path as cropped UI panels, including the blur passes. */
    public static @Nullable Image snapshot(@NotNull Surface surface) {
        return snapshot(surface, 0, 0, surface.getWidth(), surface.getHeight());
    }

    /** Snapshots a device-space rectangle. Copy tasks take texel coordinates. */
    public static @Nullable Image snapshot(@NotNull Surface surface,
                                           int left, int top, int right, int bottom) {
        var area = new Rect2i(left, top, right, bottom);
        if (!area.intersect(0, 0, surface.getWidth(), surface.getHeight())) return null;
        if (surface instanceof GraniteSurface granite) {
            var view = granite.getReadSurfaceView();
            if (view.getOrigin() == Engine.SurfaceOrigin.kLowerLeft) {
                area = new Rect2i(area.left(), surface.getHeight() - area.bottom(),
                        area.right(), surface.getHeight() - area.top());
            }
            var desc = view.getProxy().getDesc();
            if (desc.getBackend() == Engine.BackendApi.kVulkan
                    && granite.getCommandContext().getCaps().getImageDescForSampledCopy(
                            desc, area.width(), area.height(), 1, 0) == null) {
                return copySampledRegion(granite, view, area);
            }
        }
        return surface.makeImageSnapshot(area);
    }

    /**
     * Some Arc3D Vulkan releases support GPU copies but lack the sampled-copy descriptor
     * factory. Allocate an ordinary sampled image of matching format and record the transfer
     * after the source draws. This image must be independent: the UI will keep drawing into
     * the source before the frame is submitted.
     */
    private static @Nullable Image copySampledRegion(GraniteSurface surface, ImageProxyView view,
                                                      Rect2i area) {
        var context = surface.getCommandContext();
        var info = surface.getImageInfo();
        var source = view.getProxy().getDesc();
        if (source.isMultisampled() || source.isProtected()) return null;
        var desc = context.getCaps().getDefaultColorImageDesc(Engine.ImageType.k2D, info.colorType(),
                area.width(), area.height(), 1, ISurface.FLAG_SAMPLED_IMAGE);
        if (desc == null || desc.getVkFormat() != source.getVkFormat()) return null;

        surface.flush();
        var target = ImageProxy.make(context, desc, false, "MusicHud UI snapshot");
        if (target == null) return null;
        try {
            var copy = CopyImageTask.make(view.refProxy(), area, RefCnt.create(target), 0, 0, 0);
            if (copy == null) return null;
            context.addTask(copy);
            var result = new GraniteImage(context,
                    new ImageProxyView(target, view.getOrigin(), view.getSwizzle()),
                    info.colorType(), info.alphaType(), info.colorSpace());
            target = null; // The result now owns our reference; the task holds its own.
            return result;
        } finally {
            if (target != null) target.unref();
        }
    }

    private static @Nullable Field lookupNwayChildren() {
        try {
            Field field = NWayCanvas.class.getDeclaredField("mList");
            field.setAccessible(true);
            return field;
        } catch (Throwable failure) {
            MusicHud.getLogger(SceneCanvasLayer.class)
                    .warn("Layer backdrop blur disabled while canvases are alpha-filtered", failure);
            return null;
        }
    }
}
