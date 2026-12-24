package indi.mopelotus.musichud.client.ui.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import indi.mopelotus.musichud.client.ui.render.pipeline.RenderStateUtil;

/** Upstream render-thread hand-off; the callback keeps the editor's class/package out of the GPU API. */
public final class HudEditorCapture {
    private static Screen requested;
    private static Runnable capture;
    private static GuiRenderState requestedState;
    private static final RenderStateUtil STATES = new RenderStateUtil();

    private HudEditorCapture() {}

    public static void request(Screen screen, GuiGraphicsExtractor graphics, Runnable capturePreview) {
        requested = screen;
        capture = capturePreview;
        requestedState = STATES.getGuiRenderState(graphics);
    }

    public static void clear(Screen screen) {
        if (requested == screen) {
            requested = null;
            capture = null;
            requestedState = null;
        }
    }

    public static boolean captureNow(GuiRenderState state) {
        Screen screen = requested;
        if (screen == null || requestedState != state) return false;
        Runnable callback = capture;
        requested = null;
        capture = null;
        requestedState = null;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui.screen() != screen) return false;
        callback.run();
        return true;
    }
}
