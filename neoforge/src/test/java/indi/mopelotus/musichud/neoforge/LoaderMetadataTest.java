package indi.mopelotus.musichud.neoforge;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import indi.mopelotus.musichud.client.compat.ModernUiHost;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.language.MavenVersionAdapter;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LoaderMetadataTest {
    private static Config metadata() throws Exception {
        String content = Files.readString(Path.of(System.getProperty("musichud.test.neoMetadata")));
        assertFalse(content.contains("${"), "Loader metadata contains an unresolved build placeholder");
        return new TomlParser().parse(content);
    }

    private static Config dependency(String modId) throws Exception {
        List<Config> dependencies = metadata().get("dependencies.musichud_tuneweave");
        List<Config> matching = dependencies.stream()
                .filter(config -> modId.equals(config.get("modId"))).toList();
        assertEquals(1, matching.size(), "Expected one declaration for " + modId);
        return matching.getFirst();
    }

    private static VersionRange dependencyRange(String modId) throws Exception {
        Config dependency = dependency(modId);
        assertEquals("required", dependency.get("type"));
        String spec = dependency.get("versionRange");
        assertNotNull(spec);
        assertFalse(spec.isBlank());
        VersionRange range = MavenVersionAdapter.createFromVersionSpec(spec);
        assertTrue(range.hasRestrictions(), "Dependency must have a version restriction");
        assertNotNull(range.getRestrictions().getFirst().getLowerBound(), "Dependency must have a lower bound");
        return range;
    }

    @Test
    void loaderMetadataDeclaresUpstreamMusicHudIncompatibleForAllVersions() throws Exception {
        Config upstream = dependency("music_hud");
        assertEquals("incompatible", upstream.get("type"));
        assertEquals("BOTH", upstream.get("side"));
        assertEquals("NONE", upstream.get("ordering"));
        assertEquals("MusicHud TuneWeave cannot run with upstream MusicHud (music_hud). Remove upstream MusicHud.",
                upstream.get("reason"));
        assertNull(upstream.get("versionRange"), "Use the loader default for all upstream versions");
        VersionRange range = IModInfo.UNBOUNDED;
        for (String version : List.of("0", "1.3.1+26.3", "2.0.0-alpha", "999.0")) {
            assertTrue(range.containsVersion(new DefaultArtifactVersion(version)),
                    () -> "Upstream incompatibility must apply to " + version);
        }
    }

    @Test
    void loaderMetadataAcceptsTheVersionsUsedToBuildTheMod() throws Exception {
        for (String modId : List.of("neoforge", "minecraft")) {
            String version = System.getProperty("musichud.test." + modId + "Version");
            assertTrue(dependencyRange(modId).containsVersion(new DefaultArtifactVersion(version)),
                    () -> "Loader metadata rejects the configured " + modId + " " + version);
        }
    }

    @Test
    void neoforgeMinimumAcceptsTheSupportedBetaAndRejectsOlderVersions() throws Exception {
        VersionRange range = dependencyRange("neoforge");
        assertTrue(range.containsVersion(new DefaultArtifactVersion("21.6.20-beta")));
        assertTrue(range.containsVersion(new DefaultArtifactVersion("21.8.54")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.6.20-alpha")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.5.99")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.9.0")));
    }

    @Test
    void minecraftRangeRejectsOutOfGroupVersions() throws Exception {
        VersionRange minecraft = dependencyRange("minecraft");
        for (String version : List.of("1.21.6", "1.21.7", "1.21.8")) {
            assertTrue(minecraft.containsVersion(new DefaultArtifactVersion(version)));
        }
        for (String version : List.of("1.21.5", "1.21.9")) {
            assertFalse(minecraft.containsVersion(new DefaultArtifactVersion(version)));
        }
    }

    @Test
    void optionalClientHostReachesTheRuntimeProbeWithBilingualHelp() throws Exception {
        Config modernUi = dependency("modernui");
        assertEquals("CLIENT", modernUi.get("side"));
        assertEquals("optional", modernUi.get("type"), "Missing hosts use the vanilla warning screen");
        assertEquals("AFTER", modernUi.get("ordering"));
        String spec = modernUi.get("versionRange");
        assertEquals("*", spec);
        VersionRange range = MavenVersionAdapter.createFromVersionSpec(spec);
        String lumen = "https://github.com/MOPELotus/ModernUI-MC-Lumen";
        for (String old : List.of("3.12.0", "3.12.0.5-build.4+mc1.21.10", "3.13.0.9", "3.13.0.11")) {
            assertTrue(range.containsVersion(new DefaultArtifactVersion(old)), old);
            assertThrows(IllegalStateException.class, () -> ModernUiHost.accepts("ModernUI Lumen", old, lumen));
        }
        for (String supported : List.of("3.13.0.12", "3.13.1")) {
            assertTrue(range.containsVersion(new DefaultArtifactVersion(supported)), supported);
            assertTrue(ModernUiHost.accepts("ModernUI Lumen", supported, lumen));
        }
        String upstream = "https://github.com/BloCamLimb/ModernUI-MC";
        // The official ABI selects the non-Lumen path. Other revisions must trigger the fallback.
        assertTrue(range.containsVersion(new DefaultArtifactVersion("3.13.0.3")));
        assertFalse(ModernUiHost.accepts("Modern UI", "3.13.0.3", upstream));
        for (String old : List.of("3.13.0.2", "3.13.0.3-beta")) {
            assertThrows(IllegalStateException.class, () -> ModernUiHost.accepts("Modern UI", old, upstream));
        }

        String reason = modernUi.get("reason");
        assertNotNull(reason);
        assertTrue(reason.contains("ModernUI is unavailable or incompatible"));
        assertTrue(reason.contains("ModernUI 缺失或不兼容"));
        assertTrue(reason.contains("cf".equals(System.getProperty("musichud.test.distribution"))
                ? "https://www.curseforge.com/minecraft/mc-mods/modernui-lumen"
                : lumen + "/releases/tag/v" + System.getProperty("musichud.test.lumenRevision").split("-", 2)[1]));
    }
}
