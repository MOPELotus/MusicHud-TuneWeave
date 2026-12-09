package indi.mopelotus.musichud.fabric;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FabricClientDependenciesTest {
    @Test void dedicatedServerDoesNotRequireTheClientUiHost() throws Exception {
        FabricClientDependencies.requireModernUi(false, null, VersionPredicate.parse(">=3.13.0.12"));
    }

    @Test void clientRejectsMissingOldAndMalformedVersionsBeforeUiInitialization() throws Exception {
        var required = VersionPredicate.parse(">=3.13.0.12");
        var failure = assertThrows(IllegalStateException.class, () -> FabricClientDependencies.requireModernUi(true, null, required));
        String download = "cf".equals(System.getProperty("musichud.test.distribution"))
                ? "https://www.curseforge.com/minecraft/mc-mods/modernui-lumen"
                : "https://github.com/MOPELotus/ModernUI-MC-Lumen/releases";
        assertTrue(failure.getMessage().endsWith(download));
        assertTrue(failure.getMessage().contains("or newer"));
        assertTrue(failure.getMessage().contains("或更新版本"));
        for (String version : new String[]{"3.12.0", "3.13.0.6", "3.13.0.11", "not-a-version"}) {
            assertThrows(IllegalStateException.class, () -> FabricClientDependencies.requireModernUi(true, Version.parse(version), required));
        }
        for (String version : new String[]{"3.13.0.12", "3.13.0.13", "3.14.0.0", "4.0.0"})
            FabricClientDependencies.requireModernUi(true, Version.parse(version), required);
    }

    @Test void packagedMetadataKeepsUiRequirementClientOnly() throws Exception {
        var metadata = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("musichud.test.fabricMetadata")))).getAsJsonObject();
        assertFalse(metadata.getAsJsonObject("depends").has("modernui"));
        var loaderRange = VersionPredicate.parse(metadata.getAsJsonObject("depends").get("fabricloader").getAsString());
        assertFalse(loaderRange.test(Version.parse("0.20.0")), "Loader requirement must match the corresponding Lumen artifact");
        assertTrue(loaderRange.test(Version.parse("0.20.1")));
        assertEquals("*", metadata.get("environment").getAsString());
        assertEquals(FabricClientDependencies.class.getName(), metadata.getAsJsonObject("entrypoints").getAsJsonArray("preLaunch").get(0).getAsString());
        String constraint = metadata.getAsJsonObject("custom").get("musichud_tuneweave_client_modernui").getAsString();
        assertNotNull(FabricClientDependencies.parseModernUiRequirement(constraint));
        for (String malformed : new String[]{">=???", ">=not-a-version", "", "*", null}) {
            assertThrows(net.fabricmc.loader.api.VersionParsingException.class, () -> FabricClientDependencies.parseModernUiRequirement(malformed));
        }
    }

    @Test void fabricRuntimeFloorsMatchLumenWithoutAnUpperBound() throws Exception {
        var metadata = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("musichud.test.fabricMetadata")))).getAsJsonObject();
        var depends = metadata.getAsJsonObject("depends");
        var loader = VersionPredicate.parse(depends.get("fabricloader").getAsString());
        assertFalse(loader.test(Version.parse("0.20.0")));
        assertTrue(loader.test(Version.parse("0.20.1")));
        assertTrue(loader.test(Version.parse("0.21.0")));
        var api = VersionPredicate.parse(depends.get("fabric-api").getAsString());
        assertFalse(api.test(Version.parse("0.165.1")));
        assertFalse(api.test(Version.parse("0.165.2-beta.1")));
        assertTrue(api.test(Version.parse("0.165.2")));
        assertTrue(api.test(Version.parse("0.999.0")));
    }

}
