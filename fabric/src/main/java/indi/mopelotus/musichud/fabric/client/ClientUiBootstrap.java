package indi.mopelotus.musichud.fabric.client;

import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.server.packs.PackType;
import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.VanillaSceneGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.resources.ResourceLocation;

/** Registers the ModernUI-backed HUD. Only loaded when {@code ModernUiSupport} reports availability. */
public final class ClientUiBootstrap {
    private ClientUiBootstrap() {
    }

    private static final class Presets extends HudPresetReloadListener implements IdentifiableResourceReloadListener {
        @Override public ResourceLocation getFabricId() { return ID; }
    }

    public static void start() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new Presets());
        HudScene scene = HudScene.getInstance();
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> {
            if (!scene.isScreenOwnedPreview()) {
                RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(graphics), scene);
            }
        });
    }
}
