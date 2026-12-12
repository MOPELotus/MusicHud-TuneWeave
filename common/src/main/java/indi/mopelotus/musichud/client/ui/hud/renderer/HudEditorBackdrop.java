package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.client.ui.hud.pipelines.HudQuadStyle;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderPipelines;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.client.utils.ui.UniformDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix3x2f;

/** Composite just the rounded panel footprints between the live preview and the ModernUI layer. */
public final class HudEditorBackdrop {
    private HudEditorBackdrop() {}

    public static void render(GuiGraphics graphics) {
        var context = HudRenderContext.getCurrent();
        if (context == null || context.isDesktopOrigin() || context.getGraphics() != graphics) return;
        var window = Minecraft.getInstance().getWindow();
        var panels = EditorBackdropRegions.snapshot(window.getWidth(), window.getHeight());
        if (panels.isEmpty()) return;
        var scene = HudSceneCapture.reserveEditor();
        if (scene == null) return;
        float scale = (float) window.getGuiScale();
        for (var panel : panels) {
            float hw = (panel.right() - panel.left()) * 0.5f / scale;
            float hh = (panel.bottom() - panel.top()) * 0.5f / scale;
            var pose = new Matrix3x2f().translation(panel.left() / scale + hw, panel.top() / scale + hh);
            var bounds = UniformDataUtils.getBounds(-hw, -hh, hw, hh, pose);
            // UV2 carries corner radius in sixteenths of a GUI unit, then blur radius in pixels.
            int opacity = Math.round(Math.clamp(panel.alpha(), 0f, 1f) * 255f);
            int corner = Math.round(Math.min(Math.min(hw, hh), panel.corner() / scale) * 16f);
            var style = new HudQuadStyle(opacity << 24, corner, panel.radius(), true);
            context.submitHudRenderState(new HudRenderState(HudRenderPipelines.editorBackdrop(), new Integer[]{scene},
                    pose, hw * 2f, hh * 2f, bounds, style, null));
        }
    }
}
