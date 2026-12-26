package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.MusicResourceInfo;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlaybackStreamRoutingTest {
    @Test void aRefreshedStationQueueCannotSubstituteAnotherProgram() {
        var service = withResponse("""
                {"items":[
                    {"ref":"netease:difm-track:0:1:10","stream_url":"https://example.org/first"},
                    {"ref":"netease:difm-track:0:1:20","stream_url":"https://example.org/selected"},
                    {"ref":"netease:difm-track:0:1:30","stream_url":""}
                ]}
                """);
        var station = MusicDetail.fromTuneWeave(1, "netease:difm:0:1", "radio_station", "Radio",
                90_000, Album.NONE, List.of());
        assertEquals("https://example.org/first", service.resolve(station, Quality.EX_HIGH).getUrl());
        station.setSourcePartRef("netease:difm-track:0:1:20");
        assertEquals("https://example.org/selected", service.resolve(station, Quality.EX_HIGH).getUrl());
        station.setSourcePartRef("netease:difm-track:0:1:30");
        assertSame(MusicResourceInfo.NONE, service.resolve(station, Quality.EX_HIGH));
        station.setSourcePartRef("netease:difm-track:0:1:40");
        assertSame(MusicResourceInfo.NONE, service.resolve(station, Quality.EX_HIGH));
    }

    @Test void uniAndOrdinaryStreamsKeepTheSameOrderedBackupCandidates() {
        String stream = """
                {"url":"https://example.org/main","backup_urls":[null,{},[], " ",
                    "https://example.org/main","https://example.org/second",
                    " https://example.org/second ", "https://example.org/third"]}
                """;
        var detail = MusicDetail.fromTuneWeave(1, "qq:track", "track", "Song", 90_000, Album.NONE, List.of());
        for (boolean uni : new boolean[]{false, true}) {
            detail.setClientHostedUni(uni);
            var service = withResponse(uni ? "{\"stream\":" + stream + "}" : stream);
            assertEquals(List.of("https://example.org/main", "https://example.org/second", "https://example.org/third"),
                    service.resolve(detail, Quality.LOSSLESS).getCandidateUrls());
        }
    }

    @Test void malformedOrMissingBackupsDoNotInvalidateTheUniPrimaryStream() {
        var detail = MusicDetail.fromTuneWeave(1, "qq:track", "track", "Song", 90_000, Album.NONE, List.of());
        detail.setClientHostedUni(true);
        for (String backups : List.of("null", "{}", "[]")) {
            var service = withResponse("""
                    {"stream":{"url":"https://example.org/main","backup_urls":%s}}
                    """.formatted(backups));
            assertEquals(List.of("https://example.org/main"), service.resolve(detail, Quality.LOSSLESS).getCandidateUrls());
        }
    }

    private static TuneWeavePlaybackService withResponse(String json) {
        var config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getTuneWeaveBaseUrl" -> "http://127.0.0.1:7832";
                    case "getDefaultMusicPlatform" -> "netease";
                    case "getTuneWeaveCredential" -> "";
                    default -> throw new AssertionError(method.getName());
                });
        return new TuneWeavePlaybackService(new TuneWeaveGateway(config, (base, method, path, query, body, credentials) ->
                new TuneWeaveApiClient.TuneWeaveResponse(200, JsonParser.parseString(json), new JsonObject())));
    }
}
