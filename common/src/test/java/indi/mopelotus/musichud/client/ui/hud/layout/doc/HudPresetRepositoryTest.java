package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonParser;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetRepository.Creation.COPY;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HudPresetRepositoryTest {
    @TempDir Path root;

    private HudPresetRepository open() {
        return new HudPresetRepository(root.resolve("layout"), HudPresetFixtures.bundled("horizontal"));
    }

    @Test void localHorizontalRemainsSelectableButCannotReplaceTheFallbackOrReceiveDefaultWrites() throws IOException {
        Path file = Files.createDirectories(root.resolve("layout")).resolve("horizontal.json");
        var local = HudPresetFixtures.bundled("horizontal");
        String id = "c0000000-0000-4000-8000-000000000001";
        local.addProperty("uuid", id);
        Files.writeString(file, local.toString());
        var repo = open();
        assertEquals(id, repo.resolve("horizontal").uuid());
        assertEquals(HudPresetResources.DEFAULT_UUID, repo.effective("missing").uuid());
        var builtin = repo.defaultPreset();
        assertTrue(repo.save(builtin.uuid(), builtin.document().withScale(2)));
        assertEquals(local.toString(), Files.readString(file));

        local.addProperty("parent", "c0000000-0000-4000-8000-000000000002");
        Files.writeString(file, local.toString());
        var broken = open();
        assertThrows(IllegalArgumentException.class, () -> broken.resolve("horizontal"));
        assertEquals(HudPresetResources.DEFAULT_UUID, broken.effective("horizontal").uuid());
        assertTrue(broken.isFallback("horizontal", broken.effective("horizontal").uuid()));
        assertEquals(2f, broken.load("missing").document().scale());
        assertEquals(local.toString(), Files.readString(file));
    }

    @Test void exactFilenameWinsOverAnOlderAliasAndExplicitQuickControlsSurviveMigration() throws IOException {
        var dir = Files.createDirectories(root.resolve("layout"));
        var old = HudPresetFixtures.bundled("horizontal");
        old.addProperty("uuid", "c0000000-0000-4000-8000-000000000001");
        old.addProperty("legacyFilename", "target");
        Files.writeString(dir.resolve("a.json"), old.toString());
        var current = HudPresetFixtures.bundled("default");
        current.add("quick", JsonParser.parseString("[]"));
        Files.writeString(dir.resolve("target.json"), current.toString());
        var repo = open();
        assertNotEquals(repo.info("a").uuid(), repo.info("target").uuid());
        assertTrue(repo.resolve("target").quick().isEmpty());
        Files.delete(dir.resolve("target.json"));
        assertEquals(repo.info("a").uuid(), open().info("target").uuid());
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
        assertLegacyQuickControls(repo.resolve(info.uuid()));
        assertEquals(info.uuid(), JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("uuid").getAsString());
        assertNotEquals(repo.info("horizontal").uuid(), info.uuid());
    }

    @Test void failedMigrationRetainsTheLegacySelectionAndRetryCreatesWorkingQuickControls() throws IOException {
        Path file = Files.createDirectories(root.resolve("layout")).resolve("default.json");
        Files.writeString(file, "{");
        AtomicReference<String> selected = new AtomicReference<>("default");
        ClientConfig config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getActiveLayout" -> selected.get();
                    case "setActiveLayout" -> { selected.set((String) args[0]); yield null; }
                    case "isHudLayoutMigrated" -> true;
                    case "setHudLayoutMigrated", "save" -> null;
                    default -> throw new AssertionError(method);
                });
        var repo = open();
        assertFalse(repo.migrateLegacyDefault(config));
        assertTrue(repo.isFallback(selected.get(), repo.effective(selected.get()).uuid()));
        assertEquals("default", selected.get());
        assertEquals("{", Files.readString(file));
        Files.delete(file);
        assertTrue(repo.migrateLegacyDefault(config));
        assertFalse(repo.isFallback(selected.get(), repo.effective(selected.get()).uuid()));
        assertLegacyQuickControls(open().resolve(selected.get()));
    }

    private static void assertLegacyQuickControls(PresetDraft draft) {
        assertEquals(List.of(new PresetDraft.Key("", "scale"), new PresetDraft.Key("root", "width"),
                new PresetDraft.Key("root", "radius"), new PresetDraft.Key("lyrics", "visible"),
                new PresetDraft.Key("lyrics", "visibleWhen")),
                draft.quick().asList().stream().map(item -> PresetDraft.Key.of(item.getAsJsonObject())).toList());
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
