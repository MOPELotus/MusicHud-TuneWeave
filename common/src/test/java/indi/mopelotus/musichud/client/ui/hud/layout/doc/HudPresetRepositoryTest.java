package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import indi.mopelotus.musichud.MusicHud;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HudPresetRepositoryTest {
    @TempDir Path root;
    private Path previous;

    @BeforeEach void isolateConfig() {
        previous = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(root);
    }

    @AfterEach void restoreConfig() {
        MusicHud.setConfigDirectory(previous);
    }

    @Test void activeUserCopyOverridesPackagedPresetAndCannotBeDeleted() {
        var base = HudPresetRepository.load("default").document();
        assertNotNull(base);
        assertTrue(HudPresetRepository.save("default", base.withScale(2)));
        assertTrue(HudPresetRepository.save("我的布局", base));
        var presets = HudPresetRepository.list();
        assertEquals(new HudPresetRepository.Preset("default", false), presets.getFirst());
        assertEquals(new HudPresetRepository.Preset("我的布局", false), presets.getLast());
        for (var id : HudPresetRepository.BUILT_INS) {
            var result = HudPresetRepository.loadBuiltIn(id);
            assertTrue(result.ok(), () -> id + " " + result.issues());
        }
        assertTrue(HudPresetRepository.save("compact", base));
        assertEquals(1, HudPresetRepository.list().stream().filter(p -> p.id().equals("compact")).count());
        assertTrue(HudPresetRepository.delete("compact"));
        assertTrue(HudPresetRepository.load("compact").ok());
        assertEquals(2f, HudPresetRepository.load("default").document().scale());
        assertEquals(base, HudPresetRepository.loadBuiltIn("default").document());
        assertFalse(HudPresetRepository.save("default", base.withScale(Float.NaN)));
        assertEquals(2f, HudPresetRepository.load("default").document().scale());
        assertFalse(HudPresetRepository.delete("default"));
        assertTrue(HudPresetRepository.delete("我的布局"));
        assertTrue(HudPresetRepository.hasUserCopy("default"));
        assertFalse(HudPresetRepository.hasUserCopy("我的布局"));
    }

    @Test void rejectsPathComponentsAndDeviceNames() {
        assertFalse(HudPresetRepository.isValidId(null));
        for (String invalid : List.of("", " ", ".", "..", "/tmp/x", "../outside", "..\\outside",
                "C:\\a", "nul", "LPT1", "con", "a:alt", "a".repeat(65))) {
            assertFalse(HudPresetRepository.isValidId(invalid), invalid);
            assertFalse(HudPresetRepository.load(invalid).ok());
            assertThrows(IllegalArgumentException.class, () -> HudPresetRepository.userPath(invalid));
            assertFalse(HudPresetRepository.delete(invalid));
        }
    }

    @Test void malformedOversizedOrUnrelatedFilesAreNeverOverwrittenOrDeleted() throws IOException {
        var base = HudPresetRepository.loadBuiltIn("default").document();
        var file = HudPresetRepository.userPath("default");
        Files.createDirectories(file.getParent());
        for (String content : List.of("{", "[]", "{\"unrelated\":1}", " ".repeat(524289) + "{\"root\":{\"id\":\"r\"}}")) {
            Files.writeString(file, content);
            assertFalse(HudPresetRepository.load("default").ok());
            assertFalse(HudPresetRepository.save("default", base));
            assertFalse(HudPresetRepository.delete("default"));
            assertEquals(content, Files.readString(file));
        }
    }

    @Test void symlinksCannotRedirectLayoutOperations() throws IOException {
        var base = HudPresetRepository.loadBuiltIn("default").document();
        var file = HudPresetRepository.userPath("other");
        var outside = Files.writeString(root.resolve("unrelated.json"), new HudLayoutJsonCodec().write(base));
        Files.createDirectories(file.getParent());
        try {
            Files.createSymbolicLink(file, outside);
        } catch (UnsupportedOperationException | IOException unavailable) {
            assumeTrue(false, "No symbolic link support");
        }
        assertFalse(HudPresetRepository.load("other").ok());
        assertFalse(HudPresetRepository.save("other", base));
        assertFalse(HudPresetRepository.delete("other"));
        assertTrue(Files.isSymbolicLink(file));
        Files.delete(file);
        Files.delete(file.getParent());
        Files.createSymbolicLink(file.getParent(), root);
        assertFalse(HudPresetRepository.save("unrelated", base));
        assertFalse(HudPresetRepository.delete("unrelated"));
        assertTrue(Files.isRegularFile(outside));
    }
}
