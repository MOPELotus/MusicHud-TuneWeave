package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.utils.LegacyDataMigration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.ArrayDeque;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LocalUniFailureIsolationTest {
    @TempDir Path directory;
    private Path previous;
    @BeforeEach void isolate() { previous = MusicHud.getConfigDirectory(); MusicHud.setConfigDirectory(directory); }
    @AfterEach void restore() { MusicHud.setConfigDirectory(previous); }
    private Path file() { return LegacyDataMigration.uniPlaylists(directory); }
    private JsonObject track(int id) {
        return TuneWeaveUniPlaylistService.materializeLocalTrack(MusicDetail.fromTuneWeave(id, "qq:" + id,
                "track", "Track " + id, 1000, Album.NONE, List.of()), 0);
    }

    @Test void failedEditsNeverPublishOrLeakIntoTheNextSuccessfulWrite() throws Exception {
        var store = new LocalUniPlaylistStore();
        String ref = "local:" + store.create("Saved", "").get("id").getAsString();
        var posted = new ArrayDeque<Runnable>();
        store.onDirectoryChanged(posted::add, () -> {});
        assertThrows(IllegalArgumentException.class, () -> store.update(ref, "Invalid", "x".repeat(4001)));
        assertEquals("Saved", store.list().getFirst().get("name").getAsString());
        Path block = Files.createDirectory(file().resolveSibling(file().getFileName() + ".tmp"));
        assertThrows(IllegalStateException.class, () -> store.update(ref, "Rejected", ""));
        assertTrue(Files.isDirectory(block));
        assertTrue(posted.isEmpty());
        assertEquals("Saved", store.list().getFirst().get("name").getAsString());
        Files.delete(block);
        store.create("Next", "");
        assertEquals("Saved", new LocalUniPlaylistStore().list().getFirst().get("name").getAsString());
    }

    @Test void unreadableNewDirectoryCannotReuseTheLastLoadedDatabase() throws Exception {
        var store = new LocalUniPlaylistStore();
        store.create("Previous", "");
        Path other = Files.createDirectory(directory.resolve("other"));
        Path target = LegacyDataMigration.uniPlaylists(other);
        Files.createDirectories(target.getParent());
        Files.writeString(target, "{broken");
        MusicHud.setConfigDirectory(other);
        assertThrows(IllegalStateException.class, store::list);
        assertThrows(IllegalStateException.class, () -> store.create("Next", ""));
        assertEquals("{broken", Files.readString(target));
        MusicHud.setConfigDirectory(directory);
        assertEquals("Previous", store.list().getFirst().get("name").getAsString());
    }

    @Test void directoryChangesAreQueuedOnlyAfterSuccessfulEditsThatAffectCards() {
        var store = new LocalUniPlaylistStore();
        var posted = new ArrayDeque<Runnable>();
        var cards = new java.util.ArrayList<String>();
        var subscription = store.onDirectoryChanged(posted::add, () -> {
            assertFalse(Thread.holdsLock(store));
            for (var row : store.list()) cards.add(row.get("name").getAsString() + ":" + row.get("item_count").getAsInt());
        });
        var doc = store.create("Old", "");
        String ref = "local:" + doc.get("id").getAsString();
        assertTrue(cards.isEmpty());
        posted.remove().run();
        store.update(ref, "New", "Updated");
        posted.remove().run();
        store.append(ref, List.of(track(1), track(2)));
        posted.remove().run();
        var ids = store.items(ref).stream().map(item -> item.get("id").getAsString()).toList();
        store.reorder(ref, ids.reversed());
        assertThrows(IllegalArgumentException.class, () -> store.removeItem(ref, "missing"));
        assertTrue(posted.isEmpty());
        store.removeItem(ref, ids.getFirst());
        posted.remove().run();
        assertEquals(List.of("Old:0", "New:0", "New:2", "New:1"), cards);
        subscription.unregister();
        store.delete(ref);
        assertTrue(posted.isEmpty());
    }

    @Test void rejectedListenerDoesNotUndoOrMaskASuccessfulWrite() {
        var store = new LocalUniPlaylistStore();
        store.onDirectoryChanged(command -> { throw new java.util.concurrent.RejectedExecutionException(); }, () -> {});
        var posted = new ArrayDeque<Runnable>();
        store.onDirectoryChanged(posted::add, () -> {});
        store.create("Saved", "");
        assertEquals(1, posted.size());
        assertEquals("Saved", new LocalUniPlaylistStore().list().getFirst().get("name").getAsString());
    }

    @Test void corruptSiblingsAreHiddenButSurviveUnrelatedEditsAndVisibleItemReordering() throws Exception {
        var initial = new LocalUniPlaylistStore();
        var document = initial.create("Healthy", "");
        String ref = "local:" + document.get("id").getAsString();
        initial.append(ref, List.of(track(1), track(2)));
        var database = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
        var brokenDocument = JsonParser.parseString("{\"format\":\"broken\",\"unrelated\":\"keep exactly\"}");
        var brokenItem = JsonParser.parseString("{\"id\":\"broken\",\"kind\":\"unknown\",\"original\":\"keep exactly\"}");
        database.getAsJsonArray("playlists").add(brokenDocument.deepCopy());
        database.getAsJsonArray("playlists").get(0).getAsJsonObject().getAsJsonArray("items").add(brokenItem.deepCopy());
        Files.writeString(file(), database.toString());
        var store = new LocalUniPlaylistStore();
        assertEquals(1, store.list().size());
        assertEquals(2, store.items(ref).size());
        var ids = store.items(ref).stream().map(item -> item.get("id").getAsString()).toList();
        store.reorder(ref, List.of(ids.get(1), ids.get(0)));
        assertEquals(List.of("qq:2", "qq:1"), store.items(ref).stream().map(item -> item.get("source_ref").getAsString()).toList());
        store.create("Another healthy playlist", "");
        var saved = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
        assertTrue(saved.getAsJsonArray("playlists").asList().contains(brokenDocument));
        assertTrue(saved.getAsJsonArray("playlists").get(0).getAsJsonObject().getAsJsonArray("items").asList().contains(brokenItem));
        assertEquals(2, new LocalUniPlaylistStore().list().size());
        assertEquals(2, store.exportDocument(ref).getAsJsonArray("items").size());
    }

    @Test void mixedAppendAndImportKeepValidItemsWithoutPersistingRejectedInput() {
        var store = new LocalUniPlaylistStore();
        var document = store.create("Mixed", "");
        String ref = "local:" + document.get("id").getAsString();
        var bad = track(9); bad.addProperty("credential", "must-not-be-imported");
        store.append(ref, List.of(track(1), bad, track(2)));
        assertEquals(List.of("qq:1", "qq:2"), store.items(ref).stream().map(item -> item.get("source_ref").getAsString()).toList());
        var exported = store.exportDocument(ref); exported.getAsJsonArray("items").add(bad);
        var original = exported.deepCopy();
        var imported = store.importDocument(exported);
        assertEquals(2, imported.getAsJsonArray("items").size());
        assertFalse(imported.toString().contains("credential"));
        assertEquals(original, exported);
    }

    @Test void malformedDatabaseEnvelopeIsNeverRewritten() throws Exception {
        Files.createDirectories(file().getParent());
        String original = "{\"schema_version\":999,\"playlists\":[]}";
        Files.writeString(file(), original);
        assertThrows(IllegalStateException.class, () -> new LocalUniPlaylistStore().list());
        assertEquals(original, Files.readString(file()));
    }

    @Test void portableExportsKeepMvEntriesQualityMetadataAndUsableCovers() {
        var store = new LocalUniPlaylistStore();
        String ref = LocalUniPlaylistStore.reference(store.create("Mix", ""));
        var video = track(2);
        video.addProperty("kind", "mv");
        var snapshot = video.getAsJsonObject("snapshot");
        snapshot.addProperty("cover_url", "https://example.org/cover.jpg");
        snapshot.add("extensions", JsonParser.parseString("{\"available_qualities\":[\"lossless\"],\"video_kind\":\"mv\"}"));
        var placeholder = track(1);
        placeholder.getAsJsonObject("snapshot").addProperty("cover_url", MusicHud.ICON_BASE64);
        store.append(ref, List.of(placeholder, video, video));
        var exported = store.exportDocument(ref);
        var items = exported.getAsJsonArray("items");
        assertEquals(3, items.size());
        var audio = items.get(0).getAsJsonObject().getAsJsonObject("snapshot");
        assertTrue(audio.get("cover_url").isJsonNull());
        assertTrue(audio.getAsJsonObject("extensions").getAsJsonArray("available_qualities").isEmpty());
        assertEquals(MusicHud.ICON_BASE64, store.items(ref).getFirst().getAsJsonObject("snapshot").get("cover_url").getAsString());
        var copy = store.importDocument(exported);
        var imported = store.items(LocalUniPlaylistStore.reference(copy));
        assertEquals(List.of("track", "mv", "mv"), imported.stream().map(i -> i.get("kind").getAsString()).toList());
        assertNotEquals(imported.get(1).get("id"), imported.get(2).get("id"));
        assertEquals(snapshot.get("extensions"), imported.get(1).getAsJsonObject("snapshot").get("extensions"));
        assertEquals(snapshot.get("cover_url"), imported.get(1).getAsJsonObject("snapshot").get("cover_url"));
    }

    @Test void clockSkewCannotMakeImportedAndEditedListsDisappear() throws Exception {
        var store = new LocalUniPlaylistStore();
        var source = store.create("Original", "");
        long future = System.currentTimeMillis() + 86_400_000L;
        source.addProperty("created_at_ms", future);
        source.addProperty("updated_at_ms", future + 10);
        String ref = LocalUniPlaylistStore.reference(store.importDocument(source));
        store.update(ref, "Changed", "");
        store.append(ref, List.of(track(1), track(2)));
        var ids = store.items(ref).stream().map(i -> i.get("id").getAsString()).toList();
        store.reorder(ref, ids.reversed());
        store.removeItem(ref, ids.getFirst());
        var exported = new LocalUniPlaylistStore().exportDocument(ref);
        assertEquals("Changed", exported.get("name").getAsString());
        assertTrue(exported.get("updated_at_ms").getAsLong() >= future + 10);
        assertEquals(1, exported.get("item_count").getAsInt());
        assertEquals(2, new LocalUniPlaylistStore().list().size());
    }

    @Test void malformedTimestampOrOverflowedSchemaCannotTriggerAWrite() throws Exception {
        var store = new LocalUniPlaylistStore();
        var document = store.create("Original", "");
        String saved = Files.readString(file());
        for (String value : List.of("1.5", "18446744073709551617", "\"2\"", "false", "[]", "-1")) {
            document.add("created_at_ms", JsonParser.parseString(value));
            assertThrows(IllegalArgumentException.class, () -> store.importDocument(document), value);
            assertEquals(saved, Files.readString(file()));
        }
        for (String version : List.of("4294967297", "1.5", "\"1\"")) {
            String invalid = "{\"schema_version\":" + version + ",\"playlists\":[]}";
            Files.writeString(file(), invalid);
            assertThrows(IllegalStateException.class, () -> new LocalUniPlaylistStore().create("No", ""));
            assertEquals(invalid, Files.readString(file()));
        }
    }

    @Test void readerAcceptsTheProtocolLimitAndRejectsExcessOrBrokenUtf8BeforeLoading() throws Exception {
        byte[] limit = new byte[UniPlaylistDocument.MAX_BYTES + 1];
        java.util.Arrays.fill(limit, (byte) ' ');
        limit[0] = '{'; limit[1] = '}';
        assertTrue(UniPlaylistDocument.read(new java.io.ByteArrayInputStream(limit, 0, limit.length - 1)).entrySet().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> UniPlaylistDocument.read(new java.io.ByteArrayInputStream(limit)));
        assertThrows(java.nio.charset.CharacterCodingException.class, () ->
                UniPlaylistDocument.read(new java.io.ByteArrayInputStream(new byte[]{'{', '"', (byte) 0xff, '"', ':', '0', '}'})));
        assertFalse(Files.exists(file()));
    }

    @Test void onlyBoundedHttpsCoversAreExportedAndBrokenOptionalFieldsAreIsolated() {
        var store = new LocalUniPlaylistStore();
        String ref = LocalUniPlaylistStore.reference(store.create("Portable artwork", ""));
        var bad = track(1);
        bad.getAsJsonObject("snapshot").add("album", new JsonObject());
        var overflow = track(2);
        overflow.getAsJsonObject("snapshot").addProperty("duration_ms", 4294967297L);
        store.append(ref, List.of(bad, overflow, track(3)));
        for (String cover : List.of("http://example.org/cover", "https://example.org/\nname",
                "https://example.org/" + "封".repeat(1500), "https://example.org/" + "x".repeat(4097))) {
            var track = track(4);
            track.getAsJsonObject("snapshot").addProperty("cover_url", cover);
            store.append(ref, List.of(track));
        }
        var items = store.exportDocument(ref).getAsJsonArray("items");
        assertEquals(5, items.size());
        for (var item : items)
            assertTrue(item.getAsJsonObject().getAsJsonObject("snapshot").get("cover_url").isJsonNull());
    }

    @Test void olderClockRollbackIsRepairedOnReadWithoutModifyingUnrelatedStoredData() throws Exception {
        var store = new LocalUniPlaylistStore();
        String ref = LocalUniPlaylistStore.reference(store.create("Recovered", ""));
        store.append(ref, List.of(track(7)));
        var saved = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
        var raw = saved.getAsJsonArray("playlists").get(0).getAsJsonObject();
        long future = System.currentTimeMillis() + 86_400_000L;
        raw.addProperty("created_at_ms", future);
        raw.addProperty("updated_at_ms", future - 60000);
        raw.getAsJsonArray("items").get(0).getAsJsonObject().addProperty("added_at_ms", future + 10);
        Files.writeString(file(), saved.toString());
        var restored = new LocalUniPlaylistStore();
        var doc = restored.exportDocument(ref);
        assertEquals(1, doc.get("item_count").getAsInt());
        assertEquals(future + 10, doc.get("updated_at_ms").getAsLong());
        assertEquals(saved.toString(), Files.readString(file()));
        assertThrows(IllegalArgumentException.class, () -> restored.importDocument(raw));
        restored.update(ref, "Edited", "");
        assertEquals("Edited", new LocalUniPlaylistStore().exportDocument(ref).get("name").getAsString());
    }
}
