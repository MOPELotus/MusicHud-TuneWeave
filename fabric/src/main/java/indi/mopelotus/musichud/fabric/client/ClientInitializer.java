package indi.mopelotus.musichud.fabric.client;

import indi.mopelotus.musichud.client.ui.ModernUiSupport;
import indi.mopelotus.musichud.fabric.render.VulkanModBackendRegistrar;
import net.fabricmc.api.ClientModInitializer;

public final class ClientInitializer implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        VulkanModBackendRegistrar.register();
        if (ModernUiSupport.available()) {
            ClientUiBootstrap.start();
        }
    }
}
