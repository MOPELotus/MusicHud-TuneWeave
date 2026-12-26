package indi.mopelotus.musichud.fabric;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FabricClientDependenciesTest {
    @Test void fabricRuntimeFloorsMatchLumenWithoutAnUpperBound() throws Exception {
        var metadata = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("musichud.test.fabricMetadata")))).getAsJsonObject();
        var depends = metadata.getAsJsonObject("depends");
        var loader = VersionPredicate.parse(depends.get("fabricloader").getAsString());
        assertFalse(loader.test(Version.parse("0.20.0")));
        assertTrue(loader.test(Version.parse("0.20.1")));
        assertTrue(loader.test(Version.parse("0.21.0")));
        var api = VersionPredicate.parse(depends.get("fabric-api").getAsString());
        assertFalse(api.test(Version.parse("0.101.999")));
        assertFalse(api.test(Version.parse("0.102.0-beta.1")));
        assertTrue(api.test(Version.parse("0.102.0")));
        assertTrue(api.test(Version.parse("0.999.0")));
    }

}
