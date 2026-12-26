package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.lang.reflect.Proxy;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class LocalUniItemReuseTest {
    @Test void appendBatchesOnlyTheMissingItemsAndCommitsOnce(@TempDir Path directory) {
        var previous = MusicHud.getConfigDirectory();
        try {
            MusicHud.setConfigDirectory(directory);
            var requests = new ArrayList<List<String>>();
            var entities = new TuneWeaveEntityMapper(platform -> session(platform, "a"));
            entities.cacheTrack(track(102, "netease:102", "Local"));
            var store = new LocalUniPlaylistStore();
            var service = new TuneWeaveUniPlaylistService(gateway(requests), entities, store);
            String ref = LocalUniPlaylistStore.reference(store.create("Batch", ""));
            var events = new ArrayDeque<Runnable>();
            store.onDirectoryChanged(events::add, () -> {});
            var refs = java.util.stream.IntStream.rangeClosed(1, 205).mapToObj(i -> "netease:" + i).toList();
            service.addItems(ref, refs);
            var items = new LocalUniPlaylistStore().items(ref);
            assertEquals(refs, items.stream().map(item -> item.get("source_ref").getAsString()).toList());
            assertEquals(List.of(100, 1, 100, 3), requests.stream().map(List::size).toList());
            assertEquals(1, events.size());
            assertEquals("Local", items.get(101).getAsJsonObject("snapshot").get("title").getAsString());
            for (int i = 0; i < items.size(); i++) assertEquals(i, items.get(i).get("position").getAsInt());

            var failing = new TuneWeaveUniPlaylistService(gateway(new ArrayList<>() {
                @Override public boolean add(List<String> batch) {
                    if (!isEmpty()) throw new IllegalStateException("second batch failed");
                    return super.add(batch);
                }
            }), entities, store);
            assertThrows(IllegalStateException.class, () -> failing.addItems(ref, refs));
            assertEquals(1, events.size());
            assertEquals(items, new LocalUniPlaylistStore().items(ref));
        } finally {
            MusicHud.setConfigDirectory(previous);
        }
    }

    @Test void oversizedRequestsAreRejectedWithoutImportingOnlyAPrefix() {
        var requests = new ArrayList<List<String>>();
        var service = new TuneWeaveUniPlaylistService(gateway(requests),
                new TuneWeaveEntityMapper(platform -> session(platform, "a")), new LocalUniPlaylistStore());
        assertThrows(IllegalArgumentException.class,
                () -> service.importPlaylists("Too many", Collections.nCopies(51, "netease:1")));
        assertThrows(IllegalArgumentException.class,
                () -> service.addItems("local:test", Collections.nCopies(100_001, "netease:1")));
        assertTrue(requests.isEmpty());
    }

    @Test void mixesScopedLocalTracksAndMissingRunsInCallerOrder() {
        Map<TuneWeavePlatform, TuneWeaveSession> sessions = new EnumMap<>(TuneWeavePlatform.class);
        sessions.put(TuneWeavePlatform.NETEASE, session(TuneWeavePlatform.NETEASE, "a"));
        sessions.put(TuneWeavePlatform.QQ, session(TuneWeavePlatform.QQ, "q"));
        var entities = new TuneWeaveEntityMapper(sessions::get);
        entities.cacheTrack(track(1, "netease:1", "Local A"));
        entities.cacheTrack(track(2, "qq:2", "Local Q"));
        List<List<String>> requests = new ArrayList<>();
        var service = new TuneWeaveUniPlaylistService(gateway(requests), entities, new LocalUniPlaylistStore());
        var result = service.materializeRequestedItems(List.of("netease:1", "netease:3", "netease:4", "qq:2"), "track");
        assertEquals(List.of(List.of("netease:3", "netease:4")), requests);
        assertEquals(List.of("netease:1", "netease:3", "netease:4", "qq:2"),
                result.stream().map(item -> item.get("source_ref").getAsString()).toList());
        assertEquals("Local Q", result.get(3).getAsJsonObject("snapshot").get("title").getAsString());
        for (int i = 0; i < result.size(); i++) assertEquals(i, result.get(i).get("position").getAsInt());
        sessions.put(TuneWeavePlatform.NETEASE, session(TuneWeavePlatform.NETEASE, "b"));
        service.materializeRequestedItems(List.of("netease:1", "qq:2"), "track");
        assertEquals(List.of("netease:1"), requests.getLast());
    }

    @Test void selectingVideoPartsDoesNotReplaceTheWholeVideoForUniPlaybackOrImport() {
        var gateway = gateway(new ArrayList<>());
        var sessions = new EnumMap<TuneWeavePlatform, TuneWeaveSession>(TuneWeavePlatform.class);
        var entities = new TuneWeaveEntityMapper(sessions::get);
        var auth = new TuneWeaveAuthenticationService(gateway, sessions);
        var catalog = new TuneWeaveCatalogService(gateway, entities, new TuneWeaveAccountService(gateway, auth, entities));
        var service = new TuneWeaveUniPlaylistService(gateway, entities, new LocalUniPlaylistStore());
        String ref = "bilibili:BV123";
        var video = new TuneWeaveVideo(ref, "Whole", "", "", 90_000, "", 0, List.of(), 2);
        var whole = MusicDetail.fromTuneWeave(1, ref, "video", "Whole", 90_000, Album.NONE, List.of());
        entities.cacheTrack(whole);
        for (int page = 1; page <= 2; page++) {
            var part = new TuneWeaveVideoPart("part:" + page, page, "Part " + page, 45_000, 1280, 720);
            var selected = catalog.videoPartTrack(video, part);
            assertEquals(part.reference(), selected.getSourcePartRef());
            assertEquals(part.title(), selected.getName());
        }

        var playback = service.itemTrack(new TuneWeaveUniItem("id", 0, "video", ref, "Saved",
                List.of(), "", 80_000, ""));
        assertEquals("Whole", playback.getName());
        assertEquals(whole.getId(), playback.getId());
        assertEquals(90_000, playback.getDurationMillis());
        assertEquals("", playback.getSourcePartRef());
        assertTrue(playback.isClientHostedUni());
        assertFalse(whole.isClientHostedUni());
        var entry = service.materializeRequestedItems(List.of(ref), "video").getFirst();
        assertEquals("Whole", entry.getAsJsonObject("snapshot").get("title").getAsString());
    }

    @Test void anUnrelatedKindOrAnotherUniOccurrenceCannotReplaceTheStoredSnapshot() {
        var entities = new TuneWeaveEntityMapper(platform -> session(platform, "a"));
        var service = new TuneWeaveUniPlaylistService(gateway(new ArrayList<>()), entities, new LocalUniPlaylistStore());
        String ref = "bilibili:123";
        entities.cacheTrack(track(1, ref, "Song"));
        for (String title : List.of("First", "Second")) {
            var playback = service.itemTrack(new TuneWeaveUniItem(title, 0, "video", ref, title, List.of(), "", 30_000, ""));
            assertEquals("video", playback.getSourceKind());
            assertEquals(title, playback.getName());
            assertEquals(30_000, playback.getDurationMillis());
        }
        assertEquals("Song", entities.track(entities.accountScope(TuneWeavePlatform.BILIBILI), ref).getName());
    }

    @Test void aLatePartSelectionCannotLeakIntoAnotherReferenceOnlyImport() {
        var entities = new TuneWeaveEntityMapper(platform -> session(platform, "a"));
        var requests = new ArrayList<List<String>>();
        var service = new TuneWeaveUniPlaylistService(gateway(requests), entities, new LocalUniPlaylistStore());
        String ref = "bilibili:BV123";
        var selected = MusicDetail.fromTuneWeave(1, ref, "video", "Whole", 90_000, Album.NONE, List.of());
        entities.cacheTrack(selected);
        selected.setSourcePartRef("part:2");
        service.materializeRequestedItems(List.of(ref), "video");
        assertEquals(List.of(List.of(ref)), requests);
    }

    @Test void completeLocalItemsNeedNoTransportAndInvalidReferencesAreRejected() {
        var entities = new TuneWeaveEntityMapper(platform -> session(platform, "a"));
        entities.cacheTrack(track(1, "netease:1", "Local"));
        List<List<String>> requests = new ArrayList<>();
        var service = new TuneWeaveUniPlaylistService(gateway(requests), entities, new LocalUniPlaylistStore());
        assertEquals(2, service.materializeRequestedItems(List.of("netease:1", "netease:1"), "track").size());
        assertTrue(requests.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.materializeRequestedItems(List.of(""), "track"));
    }

    @Test void malformedMaterializationEntryDoesNotDiscardItsValidNeighbors() {
        var entities = new TuneWeaveEntityMapper(platform -> session(platform, "a"));
        var service = new TuneWeaveUniPlaylistService(gateway(new ArrayList<>(), true), entities, new LocalUniPlaylistStore());
        assertEquals(List.of("netease:1", "netease:2"),
                service.materializeRequestedItems(List.of("netease:1", "netease:2"), "track").stream()
                        .map(item -> item.get("source_ref").getAsString()).toList());
    }

    private static TuneWeaveGateway gateway(List<List<String>> requests) { return gateway(requests, false); }
    private static TuneWeaveGateway gateway(List<List<String>> requests, boolean malformedEntry) {
        ClientConfig config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(), new Class<?>[]{ClientConfig.class},
                (proxy, method, args) -> switch(method.getName()) {
                    case "getTuneWeaveBaseUrl" -> "http://127.0.0.1:7832";
                    case "getDefaultMusicPlatform" -> "netease";
                    case "getTuneWeaveCredential" -> "test";
                    default -> throw new AssertionError(method.getName());
                });
        return new TuneWeaveGateway(config, (base, method, path, query, body, credentials) -> {
            assertEquals("/v1/uni/materialize/items", path);
            List<String> refs = new ArrayList<>();
            JsonArray items = new JsonArray();
            if (malformedEntry) items.add(JsonNull.INSTANCE);
            for (JsonElement value : body.getAsJsonObject().getAsJsonArray("items")) {
                String ref = value.getAsJsonObject().get("ref").getAsString();
                refs.add(ref);
                items.add(TuneWeaveUniPlaylistService.materializeLocalTrack(track(3, ref, "Remote"), 0));
            }
            requests.add(refs);
            JsonObject data = new JsonObject(); data.add("items", items);
            return new TuneWeaveApiClient.TuneWeaveResponse(200, data, new JsonObject());
        });
    }
    private static TuneWeaveSession session(TuneWeavePlatform platform, String id) { return new TuneWeaveSession(platform, id, id, "", true); }
    private static MusicDetail track(int id, String reference, String name) {
        return MusicDetail.fromTuneWeave(id, reference, "track", name, 90_000, Album.NONE, List.of());
    }
}
