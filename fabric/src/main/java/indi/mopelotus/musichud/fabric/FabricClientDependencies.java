package indi.mopelotus.musichud.fabric;

import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/** The UI host is required on clients, while dedicated servers do not load a UI host. */
public final class FabricClientDependencies implements net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) {
            indi.mopelotus.musichud.client.compat.ModernUiHost.isLumen();
            var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            var requirement = loader.getModContainer(indi.mopelotus.musichud.MusicHud.MOD_ID).orElseThrow().getMetadata()
                    .getCustomValue("musichud_tuneweave_client_modernui").getAsString();
            try {
                FabricClientDependencies.requireModernUi(true,
                        loader.getModContainer("modernui").map(mod -> mod.getMetadata().getVersion()).orElse(null),
                        FabricClientDependencies.parseModernUiRequirement(requirement));
            } catch (net.fabricmc.loader.api.VersionParsingException malformed) {
                throw new IllegalStateException("Invalid packaged ModernUI client requirement", malformed);
            }
        }
    }

    static VersionPredicate parseModernUiRequirement(String constraint)
            throws net.fabricmc.loader.api.VersionParsingException {
        if (constraint == null || !constraint.startsWith(">=")) {
            throw new net.fabricmc.loader.api.VersionParsingException("Invalid ModernUI client constraint");
        }
        net.fabricmc.loader.api.SemanticVersion.parse(constraint.substring(2));
        return VersionPredicate.parse(constraint);
    }

    static void requireModernUi(boolean client, Version installed, VersionPredicate required) {
        if (!client) return;
        if (installed == null || !required.test(installed)) {
            throw new IllegalStateException("Modern UI 版本过低 / Modern UI version is too old. 请下载 ModernUI Lumen 3.13.0.13 或更新版本。 / Download ModernUI Lumen 3.13.0.13 or newer: " + indi.mopelotus.musichud.client.compat.ModernUiHost.DOWNLOAD + "");
        }
    }
}
