package indi.mopelotus.musichud.neoforge;

import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.VanillaSceneGraphics;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Registers the ModernUI-backed HUD. Only loaded when {@code ModernUiSupport} reports availability. */
public final class ClientUiBootstrap {
    private static HudScene scene;
    private static ClientConfig clientConfig;

    private ClientUiBootstrap() {
    }

    static void registerReloadListener(IEventBus bus) {
        bus.addListener((AddClientReloadListenersEvent event) ->
                event.addListener(HudPresetReloadListener.ID, new HudPresetReloadListener()));
    }

    public static void ensureStarted() {
        if (scene != null) {
            return;
        }
        scene = HudScene.getInstance();
        clientConfig = ClientConfig.getInstance();
        HudRenderEvents.register(NeoForge.EVENT_BUS, clientConfig::getHudOnTop,
                graphics -> renderFrame(graphics, false), graphics -> renderFrame(graphics, true));
    }

    private static void renderFrame(GuiGraphicsExtractor graphics, boolean aboveCamera) {
        if (scene.isScreenOwnedPreview()) return;
        if (aboveCamera) graphics.nextStratum();
        RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(graphics), scene);
    }
}
