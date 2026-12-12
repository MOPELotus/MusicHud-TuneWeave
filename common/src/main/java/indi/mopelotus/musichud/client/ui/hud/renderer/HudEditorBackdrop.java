package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudQuadStyle;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderPipelines;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.client.ui.hud.pipelines.RenderStateUtil;
import indi.mopelotus.musichud.client.utils.ui.UniformDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;

/** Composite just the rounded panel footprints between the live preview and the ModernUI layer. */
public final class HudEditorBackdrop {
    private HudEditorBackdrop() {}

    private static GuiRenderState pending;

    private static final class Editor {
        static final RenderStateUtil STATES = new RenderStateUtil();
    }

    /** Only the matching GUI may consume the split. A desktop replay has its own state. */
    public static boolean capture(GuiRenderState state) {
        if (pending == null || pending != state) return false;
        pending = null;
        var minecraft = Minecraft.getInstance();
        HudSceneCapture.copy(minecraft.gameRenderer.mainRenderTarget());
        return true;
    }

    public static void render(GuiGraphicsExtractor graphics) {
        var window = Minecraft.getInstance().getWindow();
        var panels = EditorBackdropRegions.snapshot(window.getWidth(), window.getHeight());
        if (panels.isEmpty()) return;
        var scene = HudSceneCapture.reserveEditor();
        if (scene == null) return;
        var state = Editor.STATES.getGuiRenderState(graphics);
        try {
            graphics.blurBeforeThisStratum();
        } catch (IllegalStateException alreadySplit) {
            // Another overlay already requested vanilla blur. Leave that request alone.
            return;
        }
        pending = state;
        var textures = TextureSetup.singleTexture(scene, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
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
            Editor.STATES.submitGuiElementRenderState(graphics, new HudRenderState(HudRenderPipelines.EDITOR_BACKDROP, textures,
                    pose, hw * 2f, hh * 2f, bounds, style, null, null));
        }
    }
}
