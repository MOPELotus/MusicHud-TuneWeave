package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.*;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.*;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletionException;
import static org.junit.jupiter.api.Assertions.*;

class FavoriteWriteRoutingTest {
    @Test void realFavoriteIdUsesSingleWriteWhileOrdinaryPlaylistKeepsBatchEndpoint() {
        var platform = TuneWeavePlatform.NETEASE;
        List<String> writes = new ArrayList<>();
        ClientConfig config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getTuneWeaveBaseUrl" -> "http://127.0.0.1:7832";
                    case "getDefaultMusicPlatform" -> "netease";
                    case "getTuneWeaveCredential" -> "test";
                    default -> throw new AssertionError(method.getName());
                });
        var gateway = new TuneWeaveGateway(config, (base, method, path, query, body, credentials) -> {
            if (path.equals("/v1/account/favorites/playlist")) return response("{\"ref\":\"netease:42\"}");
            if (path.equals("/v1/account/playlists")) return ResumableOffsetCollectionTest.page(false, 0);
            writes.add(method + " " + path);
            if (writes.size() >= 4) throw failure("{\"write_outcome\":\"unconfirmed\"}");
            return response("{\"extensions\":{\"verified\":true}}");
        });
        var sessions = new EnumMap<TuneWeavePlatform, TuneWeaveSession>(TuneWeavePlatform.class);
        sessions.put(platform, new TuneWeaveSession(platform, "1", "User", "", true));
        var mapper = new TuneWeaveEntityMapper(sessions::get);
        var account = new TuneWeaveAccountService(gateway, new TuneWeaveAuthenticationService(gateway, sessions), mapper);
        var service = new TuneWeavePlaylistService(gateway, mapper, new TuneWeaveCatalogService(gateway, mapper, account));
        var liked = account.loadPlaylists(platform).getLikeList();
        var normal = mapper.toPlaylist(platform, JsonParser.parseString("{\"ref\":\"netease:43\"}").getAsJsonObject());
        var track = mapper.toTrack(platform, JsonParser.parseString("{\"ref\":\"netease:12\",\"duration_ms\":1000}").getAsJsonObject());
        service.modifyTracks(liked, track, true);
        service.modifyTracks(liked, track, false);
        service.modifyTracks(normal, track, true);
        var scope = mapper.accountScope(platform);
        MusicEntityCache.putPlaylist(scope, liked.getId(), liked);
        MusicEntityCache.putPlaylist(scope, liked.getSourceRef(), liked);
        var failure = assertThrows(UnconfirmedFavoriteWrite.class,
                () -> service.modifyTracks(liked, track, true));
        assertTrue(UnconfirmedFavoriteWrite.matches(new CompletionException(failure)));
        assertFalse(UnconfirmedFavoriteWrite.matches(failure.getCause()));
        assertNull(MusicEntityCache.getCompletePlaylist(scope, liked.getId()));
        assertNull(MusicEntityCache.getPlaylist(scope, liked.getSourceRef()));
        String endpoint = "/v1/account/favorites/tracks/" + TuneWeaveApiClient.encodePathSegment("netease:12");
        assertEquals(List.of("PUT " + endpoint, "DELETE " + endpoint,
                "POST /v1/playlists/" + TuneWeaveApiClient.encodePathSegment("netease:43") + "/tracks",
                "PUT " + endpoint), writes);
    }

    @Test void editingFavoritesDoesNotCancelAnUnrelatedAlbumOrDropOtherPlaylists() {
        var platform = TuneWeavePlatform.NETEASE;
        var config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getTuneWeaveBaseUrl" -> "http://127.0.0.1:7832";
                    case "getDefaultMusicPlatform" -> "netease";
                    case "getTuneWeaveCredential" -> "test";
                    default -> throw new AssertionError(method.getName());
                });
        var gateway = new TuneWeaveGateway(config, (base, method, path, query, body, credentials) -> {
            if (path.equals("/v1/account/favorites/playlist")) return response("{\"ref\":\"netease:42\"}");
            if (path.equals("/v1/account/playlists")) return ResumableOffsetCollectionTest.page(false, 0);
            if (method.equals("PUT")) throw failure("{\"write_outcome\":\"unconfirmed\"}");
            if (method.equals("DELETE")) return response("{}");
            if (path.endsWith("/items") || path.endsWith("/tracks")) {
                var page = ResumableOffsetCollectionTest.page(false, 1, "netease:12");
                page.data().getAsJsonArray().get(0).getAsJsonObject().addProperty("duration_ms", 90000);
                return page;
            }
            if (path.startsWith("/v1/albums/")) return response("{\"ref\":\"netease:44\"}");
            return response("{\"ref\":\"netease:43\"}");
        });
        var sessions = Map.of(platform, new TuneWeaveSession(platform, "1", "User", "", true));
        var mapper = new TuneWeaveEntityMapper(sessions::get);
        var account = new TuneWeaveAccountService(gateway, new TuneWeaveAuthenticationService(gateway, sessions), mapper);
        var catalog = new TuneWeaveCatalogService(gateway, mapper, account);
        var writes = new TuneWeavePlaylistService(gateway, mapper, catalog);
        var favorites = account.loadPlaylists(platform).getLikeList();
        var current = catalog.loadPlaylistDetail(favorites.getSourceRef());
        var normal = catalog.loadPlaylistDetail("netease:43");
        var track = current.getMusicDetails().getFirst();
        var album = catalog.loadAlbumDetail("netease:44", false, page -> {
            assertThrows(UnconfirmedFavoriteWrite.class, () -> writes.modifyTracks(favorites, track, true));
            assertNull(catalog.loadKnownPlaylistForImport(favorites.getSourceRef()));
        });
        assertEquals(1, album.getMusicDetails().size());
        assertNotNull(catalog.loadKnownPlaylistForImport(normal.getSourceRef()));
        assertNotNull(catalog.loadKnownAlbumForImport("netease:44"));
        writes.modifyTracks(normal, track, false);
        assertNull(catalog.loadKnownPlaylistForImport(normal.getSourceRef()));
        assertNotNull(catalog.loadKnownAlbumForImport("netease:44"));
    }

    @Test void malformedDetailsAndUnrelatedErrorsNeverTriggerReconciliation() {
        for (String value : List.of("null", "[]", "{}", "{\"write_outcome\":[\"unconfirmed\"]}",
                "{\"write_outcome\":false}", "{\"write_outcome\":\"confirmed\"}"))
            assertFalse(UnconfirmedFavoriteWrite.reportedBy(failure(value)));
        assertFalse(UnconfirmedFavoriteWrite.matches(new IllegalStateException("unconfirmed")));
    }

    private static TuneWeaveApiClient.TuneWeaveException failure(String details) {
        return new TuneWeaveApiClient.TuneWeaveException("fixture", 502, "upstream_error", false, JsonParser.parseString(details));
    }

    private static TuneWeaveApiClient.TuneWeaveResponse response(String json) {
        return new TuneWeaveApiClient.TuneWeaveResponse(200, JsonParser.parseString(json), new JsonObject());
    }
}
