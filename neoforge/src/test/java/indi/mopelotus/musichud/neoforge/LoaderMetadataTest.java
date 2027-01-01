package indi.mopelotus.musichud.neoforge;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import indi.mopelotus.musichud.client.compat.ModernUiHost;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.fml.i18n.FMLTranslations;
import net.neoforged.fml.i18n.I18nManager;
import net.neoforged.neoforgespi.language.MavenVersionAdapter;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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
        assertTrue(range.containsVersion(new DefaultArtifactVersion("21.9.16-beta")));
        assertTrue(range.containsVersion(new DefaultArtifactVersion("21.10.64")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.10.63")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.9.16-alpha")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.8.99")));
        assertFalse(range.containsVersion(new DefaultArtifactVersion("21.11.0")));
    }

    @Test
    void minecraftRangeRejectsOutOfGroupVersions() throws Exception {
        VersionRange minecraft = dependencyRange("minecraft");
        for (String version : List.of("1.21.9", "1.21.10")) {
            assertTrue(minecraft.containsVersion(new DefaultArtifactVersion(version)));
        }
        for (String version : List.of("1.21.8", "1.21.11")) {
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

        String reason = modernUi.get("reason");
        assertNotNull(reason);
        assertTrue(reason.contains("ModernUI is unavailable or incompatible"));
        assertTrue(reason.contains("ModernUI 缺失或不兼容"));
        assertTrue(reason.contains("cf".equals(System.getProperty("musichud.test.distribution"))
                ? "https://www.curseforge.com/minecraft/mc-mods/modernui-lumen"
                : lumen + "/releases/tag/v" + System.getProperty("musichud.test.lumenRevision").split("-", 2)[1]));
    }

    @Test
    void loaderFormatterPreservesOptionalHostHelpInBothLocales() throws Exception {
        String reason = dependency("modernui").get("reason");
        VersionRange range = MavenVersionAdapter.createFromVersionSpec(dependency("modernui").get("versionRange"));
        for (String locale : List.of("en_us", "zh_cn")) {
            String pattern = I18nManager.loadTranslations(locale).get("fml.modloadingissue.missingdependency");
            assertNotNull(pattern, "The actual loader must have its native dependency-error pattern");
            for (String installed : List.of("null", "3.12.0.5-build.4+mc1.21.10")) {
                // This is the same argument order used by ModSorter.buildErrorMessages.
                // 'null' is the loader's real missing-artifact sentinel, not a fake version.
                String rendered = FMLTranslations.parseFormat(pattern, "modernui", "musichud_tuneweave", range,
                        new DefaultArtifactVersion(installed), Optional.of(reason));
                assertTrue(rendered.contains(reason), locale + " native error must retain both languages and the URL");
                assertTrue(rendered.contains("musichud_tuneweave"));
                assertFalse(rendered.contains("{4,optional"), "Reason must be formatted, not an unresolved message key");
                if (!installed.equals("null")) assertTrue(rendered.contains(installed));
            }
        }
    }

}
