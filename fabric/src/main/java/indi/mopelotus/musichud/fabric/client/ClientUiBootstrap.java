package indi.mopelotus.musichud.fabric.client;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.server.packs.PackType;
import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.VanillaSceneGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
                ClientConfig clientConfig = ClientConfig.getInstance();
                HudElementRegistry.addFirst(
                        ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "main_hud"),
                        (graphics, deltaTracker) -> {
                            if (clientConfig.getHudOnTop() || scene.isScreenOwnedPreview()) {
                                return;
                            }
                            RenderRuntime.getInstance()
                                    .renderFrame(new VanillaSceneGraphics(graphics), scene);
                        }
                );
                HudElementRegistry.attachElementAfter(
                        VanillaHudElements.MISC_OVERLAYS,
                        ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "main_hud_top"),
                        (graphics, deltaTracker) -> {
                            if (!clientConfig.getHudOnTop() || scene.isScreenOwnedPreview()) {
                                return;
                            }
                            graphics.nextStratum();
                            RenderRuntime.getInstance()
                                    .renderFrame(new VanillaSceneGraphics(graphics), scene);
                        }
                );
    }
}
