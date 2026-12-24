package indi.mopelotus.musichud.fabric;


/** Early client capability probe; unsupported hosts use the vanilla-only warning screen. */
public final class FabricClientDependencies implements net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) {
            indi.mopelotus.musichud.client.ui.ModernUiSupport.ensureProbed();
        }
    }

}
