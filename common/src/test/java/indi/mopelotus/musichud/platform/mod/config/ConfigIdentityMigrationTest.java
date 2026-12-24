package indi.mopelotus.musichud.platform.mod.config;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.ProjectIdentity;
import indi.mopelotus.musichud.beans.music.ScrobbleMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class ConfigIdentityMigrationTest {
    @TempDir Path directory;

    @Test void freshInstallAndExistingPreLayoutConfigUseDifferentDefaults() throws Exception {
        Path previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory);
        try {
            var config = new ClientConfigDefinition(directory.resolve("private/client-accounts.json"));
            config.load();
            assertEquals("horizontal", config.getActiveLayout());
            Files.writeString(directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml"), "hudWidth = 188\n");
            config.load();
            assertEquals("default", config.getActiveLayout());
            assertFalse(config.isHudLayoutMigrated());
        } finally {
            MusicHud.setConfigDirectory(previous);
        }
    }

    @Test void hudLayoutIdAndMigrationFlagRoundTripWithoutAcceptingPaths() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory);
        try {
            Files.writeString(active, "hudLayout = \"../outside\"\nhudWidth = 188\nverticalPosition = \"LEFT\"\nhorizontalPosition = \"TOP\"\n");
            var config = new ClientConfigDefinition(directory.resolve("private/client-accounts.json"));
            config.load();
            assertEquals("horizontal", config.getActiveLayout());
            assertFalse(config.isHudLayoutMigrated());
            assertEquals(188, config.getHudWidth());
            assertEquals("TOP", config.getHudVerticalPosition());
            assertEquals("LEFT", config.getHudHorizontalPosition());
            config.setHudVerticalPosition("BOTTOM");
            config.setHudHorizontalPosition("CENTER");
            config.setActiveLayout("my-layout");
            assertThrows(IllegalArgumentException.class, () -> config.setActiveLayout("a/b"));
            config.setHudLayoutMigrated(true);
            config.save();
            var restored = new ClientConfigDefinition(directory.resolve("private/client-accounts.json"));
            restored.load();
            assertEquals("my-layout", restored.getActiveLayout());
            assertTrue(restored.isHudLayoutMigrated());
            assertEquals("BOTTOM", restored.getHudVerticalPosition());
            assertEquals("CENTER", restored.getHudHorizontalPosition());
        } finally {
            MusicHud.setConfigDirectory(previous);
        }
    }

    @Test void appearanceSettingsMigrateClampAndRoundTrip() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory);
        try {
            Files.writeString(active, """
                    mainScreenAdditionalBackgroundDarken = 0.38
                    panelBrightness = NaN
                    panelOpacity = Infinity
                    guiBackgroundSamplingBlurRadius = -3
                    hudBackgroundSamplingBlurRadius = 4096
                    hudBackgroundFluidOpacity = 2.0
                    """);
            var config = new ClientConfigDefinition(directory.resolve("private/client-accounts.json"));
            config.load();
            assertEquals(0.38, config.getGuiBackgroundSamplingBlackOverlay());
            assertEquals(config.getDefaultPanelBrightness(), config.getPanelBrightness());
            assertEquals(config.getDefaultPanelOpacity(), config.getPanelOpacity());
            assertEquals(0, config.getGuiBackgroundBlurRadius());
            assertEquals(1024, config.getHudBackgroundBlurRadius());
            assertEquals(1.0, config.getHudBackgroundFluidOpacity());
            config.setGuiBackgroundSamplingBlackOverlay(0.61);
            config.setHudBackgroundSamplingBlackOverlay(0.23);
            config.setPanelBrightness(0.52);
            config.setGuiBackgroundFluidOpacity(Double.NEGATIVE_INFINITY);
            var restored = new ClientConfigDefinition(directory.resolve("private/client-accounts.json"));
            restored.load();
            assertEquals(0.61, restored.getGuiBackgroundSamplingBlackOverlay());
            assertEquals(0.23, restored.getHudBackgroundSamplingBlackOverlay());
            assertEquals(0.52, restored.getPanelBrightness());
            assertEquals(config.getDefaultGuiBackgroundFluidOpacity(), restored.getGuiBackgroundFluidOpacity());
        } finally {
            MusicHud.setConfigDirectory(previous);
        }
    }

    @Test void configLoadAndSaveUsesOnlyProjectOwnedName() throws Exception {
        String original = "soundVolume = 37\nscrobbleMode = \"ALL\"\n";
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml"); Files.writeString(active, original);
        Path previous = MusicHud.getConfigDirectory(); MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ClientConfigDefinition.class.getDeclaredConstructor(Path.class); constructor.setAccessible(true);
            var config = constructor.newInstance(directory.resolve("private/client-accounts.json")); config.load();
            assertEquals(37, config.getSoundVolume()); assertEquals(ScrobbleMode.ALL, config.getScrobbleMode());
            config.setSoundVolume(63); config.save();
            assertEquals("63", SimpleTomlConfig.read(active).get("soundVolume"));
        } finally { MusicHud.setConfigDirectory(previous); }
    }

    @Test void audioOutputPreferenceLoadsSavesAndRejectsUnknownValues() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory(); MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ClientConfigDefinition.class.getDeclaredConstructor(Path.class); constructor.setAccessible(true);
            var config = constructor.newInstance(directory.resolve("private/client-accounts.json"));
            Files.writeString(active, "audioOutputMode = \"STEREO\"\n"); config.load();
            assertEquals(indi.mopelotus.musichud.beans.music.AudioOutputMode.STEREO, config.getAudioOutputMode());
            config.save(); assertEquals("STEREO", SimpleTomlConfig.read(active).get("audioOutputMode"));
            Files.writeString(active, "audioOutputMode = \"unknown\"\n"); config.load();
            assertEquals(indi.mopelotus.musichud.beans.music.AudioOutputMode.MULTICHANNEL, config.getAudioOutputMode());
            config.setAudioOutputMode(null);
            assertEquals(indi.mopelotus.musichud.beans.music.AudioOutputMode.MULTICHANNEL, config.getAudioOutputMode());
        } finally { MusicHud.setConfigDirectory(previous); }
    }

    @Test void voteRateRejectsNonFiniteConfigurationValues() throws Exception {
        var constructor = ServerConfigDefinition.class.getDeclaredConstructor(); constructor.setAccessible(true);
        var config = constructor.newInstance();
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            config.setPusherVoteAdditionalRate(invalid);
            assertEquals(0.5, config.getPusherVoteAdditionalRate());
        }
        config.setPusherVoteAdditionalRate(-1); assertEquals(0, config.getPusherVoteAdditionalRate());
        config.setPusherVoteAdditionalRate(2); assertEquals(1, config.getPusherVoteAdditionalRate());
    }

    @Test void currentServerConfigIsProjectOwned() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + (indi.mopelotus.musichud.BuildDistribution.EDITION.equals("cf") ? "-cf-server.toml" : "-server.toml")); Files.writeString(active, "port = 7002\n");
        Path previous = MusicHud.getConfigDirectory(); MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ServerConfigDefinition.class.getDeclaredConstructor(); constructor.setAccessible(true);
            var config = constructor.newInstance(); config.load();
            assertEquals(7002, config.getPort());
        } finally { MusicHud.setConfigDirectory(previous); }
    }

    @Test void lyricsSidebarDefaultsAndPersistedChoiceSurviveReloads() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ClientConfigDefinition.class.getDeclaredConstructor(Path.class);
            constructor.setAccessible(true);
            var config = constructor.newInstance(directory.resolve("private/client-accounts.json"));
            config.load();
            assertTrue(config.getEnableLyricsSidebar());
            config.setEnableLyricsSidebar(false);
            config.save();
            var reloaded = constructor.newInstance(directory.resolve("private/client-accounts.json"));
            reloaded.load();
            assertFalse(reloaded.getEnableLyricsSidebar());
            Files.writeString(active, "enableLyricsSidebar = invalid\n");
            reloaded.load();
            assertTrue(reloaded.getEnableLyricsSidebar());
            Files.writeString(active, "soundVolume = 25\n");
            reloaded.load();
            assertTrue(reloaded.getEnableLyricsSidebar());
            assertEquals(25, reloaded.getSoundVolume());
        } finally {
            MusicHud.setConfigDirectory(previous);
        }
    }
    @Test void lyricBlurPersistsAndMalformedOrMissingSettingRestoresDefault() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory(); MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ClientConfigDefinition.class.getDeclaredConstructor(Path.class); constructor.setAccessible(true);
            var config = constructor.newInstance(directory.resolve("private/client-accounts.json")); config.load(); assertTrue(config.getEnableLyricBlur());
            config.setEnableLyricBlur(false);
            var next = constructor.newInstance(directory.resolve("private/client-accounts.json")); next.load(); assertFalse(next.getEnableLyricBlur());
            for (String text : new String[]{"enableLyricBlur = invalid\n", "enableLyricBlur = 2\n", "soundVolume = 25\n"}) {
                Files.writeString(active, text); next.load(); assertTrue(next.getEnableLyricBlur());
            }
        } finally { MusicHud.setConfigDirectory(previous); }
    }

    @Test void hudLayerChoicePersistsAndRejectsMalformedValues() throws Exception {
        Path active = directory.resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml");
        Path previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory);
        try {
            var constructor = ClientConfigDefinition.class.getDeclaredConstructor(Path.class);
            constructor.setAccessible(true);
            var config = constructor.newInstance(directory.resolve("private/client-accounts.json"));
            config.load();
            assertTrue(config.getHudOnTop());
            config.setHudOnTop(false);
            var next = constructor.newInstance(directory.resolve("private/client-accounts.json"));
            next.load();
            assertFalse(next.getHudOnTop());
            for (String text : new String[]{"hudOnTop = invalid\n", "hudOnTop = 2\n", "soundVolume = 25\n"}) {
                Files.writeString(active, text);
                next.load();
                assertTrue(next.getHudOnTop());
            }
        } finally { MusicHud.setConfigDirectory(previous); }
    }
}
