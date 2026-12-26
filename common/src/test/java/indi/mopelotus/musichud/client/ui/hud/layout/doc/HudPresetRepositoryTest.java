package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetRepository.Creation.COPY;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HudPresetRepositoryTest {
    @TempDir Path root;

    private HudPresetRepository open() {
        return new HudPresetRepository(root.resolve("layout"), HudPresetFixtures.bundled("horizontal"));
    }

    @Test void overridesResetWithoutChangingBundledIdentityAndCopiesRemainIndependent() {
        var repo = open();
        var base = repo.resolve("horizontal").document();
        String builtin = repo.info("horizontal").uuid();
        assertTrue(repo.save(builtin, base.withScale(2)));
        assertTrue(repo.info(builtin).shadow());
        String local = repo.create(builtin, COPY, "我的布局");
        assertNotNull(local);
        assertNotEquals(builtin, local);
        assertEquals("我的布局", repo.info(local).name());
        assertFalse(repo.save(builtin, base.withScale(Float.NaN)));
        assertEquals(2f, open().resolve(builtin).document().scale());
        assertFalse(repo.delete(builtin, true));
        assertTrue(repo.reset(builtin, false));
        assertEquals(base, repo.resolve(builtin).document());
        assertEquals(2f, repo.resolve(local).document().scale());
        assertTrue(repo.delete(local, false));
        assertNull(repo.info(local));
    }

    @Test void unknownIdentifiersAreNotPathsAndDisplayNamesCannotEscapeThePresetDirectory() throws IOException {
        var repo = open();
        for (String id : List.of("../outside", "..\\outside", "/tmp/x", "C:\\a")) {
            assertNull(repo.info(id));
            assertThrows(IllegalArgumentException.class, () -> repo.resolve(id));
            assertFalse(repo.delete(id, true));
        }
        String id = repo.create("horizontal", COPY, "../NUL");
        assertNotNull(id);
        assertEquals("../NUL", repo.info(id).name());
        assertTrue(Files.isRegularFile(root.resolve("layout/preset_nul.json")));
        assertFalse(Files.exists(root.resolve("NUL.json")));
    }

    @Test void malformedOversizedOrUnrelatedLegacyFilesRemainAvailableForRecovery() throws IOException {
        Path directory = Files.createDirectories(root.resolve("layout"));
        Path file = directory.resolve("default.json");
        for (String content : List.of("{", "[]", "{\"unrelated\":1}",
                " ".repeat(524289) + "{\"root\":{\"id\":\"r\"}}")) {
            Files.writeString(file, content);
            var repo = open();
            assertFalse(repo.delete("a0000000-0000-4000-8000-000000000001", true));
            assertEquals(content, Files.readString(file));
        }
    }

    @Test void migrationTemplateStaysOutsideTheLivePresetDirectory() {
        assertNull(getClass().getResource("/assets/musichud_tuneweave/hud/layout/default.json"));
        assertTrue(HudPresetFixtures.legacyDefault().ok());
    }

    @Test void legacyDefaultAcquiresItsOwnIdentityAndRetainsThePlatformElement() throws IOException {
        Path directory = Files.createDirectories(root.resolve("layout"));
        Path file = directory.resolve("default.json");
        Files.writeString(file, new HudLayoutJsonCodec().write(HudPresetFixtures.legacyDefault().document()));
        var repo = open();
        var info = repo.info("default");
        assertNotNull(info);
        assertEquals("a0000000-0000-4000-8000-000000000001", info.uuid());
        assertFalse(info.builtin());
        var platform = assertInstanceOf(NodeDoc.LeafDoc.class,
                HudLayoutEdits.findNode(repo.resolve(info.uuid()).document().root(), "platform"));
        assertEquals(HudElementKind.PLATFORM, platform.kind());
        assertEquals(info.uuid(), JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("uuid").getAsString());
        assertNotEquals(repo.info("horizontal").uuid(), info.uuid());
    }

    @Test void symlinksCannotRedirectExistingPresetWritesOrDeletes() throws IOException {
        var repo = open();
        String id = repo.create("horizontal", COPY, "other");
        assertNotNull(id);
        Path file = root.resolve("layout/other.json");
        Path outside = root.resolve("unrelated.json");
        Files.move(file, outside);
        String content = Files.readString(outside);
        try {
            Files.createSymbolicLink(file, outside);
        } catch (UnsupportedOperationException | IOException unavailable) {
            assumeTrue(false, "No symbolic link support");
        }
        assertFalse(repo.writable(id));
        assertFalse(repo.save(id, repo.resolve(id).document().withScale(2)));
        assertFalse(repo.delete(id, true));
        assertTrue(Files.isSymbolicLink(file));
        assertEquals(content, Files.readString(outside));
        Files.delete(file);
        Files.delete(file.getParent());
        Files.createSymbolicLink(file.getParent(), root);
        assertNull(repo.create("horizontal", COPY, "unrelated"));
        assertEquals(content, Files.readString(outside));
    }
}
