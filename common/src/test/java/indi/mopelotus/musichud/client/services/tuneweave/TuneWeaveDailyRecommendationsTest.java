package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.*;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveResponse;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;

class TuneWeaveDailyRecommendationsTest {
    private static final String TRACKS = "/v1/recommendations/tracks";
    private static final LocalDate DATE = LocalDate.of(2024, 2, 29);

    @Test void todayUsesOnlyNetEaseCredentialAndKeepsOrderAcrossPagesAndInvalidRows() {
        var f = new Fixture();
        f.read = (path, query) -> {
            assertEquals(TRACKS, path);
            int offset = Integer.parseInt(query.get("offset"));
            assertEquals(Map.of("platform", "netease", "source", "daily", "limit", "100",
                    "offset", Integer.toString(offset)), query);
            return switch (offset) {
                case 0 -> page(0, true, track(7), JsonNull.INSTANCE, track(8));
                case 3 -> page(3, false, track(7), JsonParser.parseString("{}"));
                default -> fail("wrong offset");
            };
        };
        var result = f.service.today();
        assertEquals(List.of("netease:7", "netease:8", "netease:7"),
                result.stream().map(MusicDetail::getSourceRef).toList());
        assertThrows(UnsupportedOperationException.class, result::clear);
    }

    @Test void datesAreStrictOrderedAndDistinctAndTracksStayBoundToTheRequestedDate() {
        var f = new Fixture();
        f.read = (path, query) -> {
            if (path.equals(TRACKS + "/history/dates")) {
                assertEquals(Map.of("platform", "netease"), query);
                return response("""
                        {"dates":["2024-02-29",null,"2023-02-29","0000-01-01",{},5,"2024-03-03","2024-02-29"]}
                        """);
            }
            assertEquals(TRACKS + "/history", path);
            assertEquals(Map.of("platform", "netease", "limit", "100", "offset", "0",
                    "date", "2024-02-29"), query);
            var wrong = track(3);
            wrong.addProperty("platform", "qq");
            var spoof = track(1);
            spoof.addProperty("kind", "video");
            spoof.add("snapshot", track(88));
            var data = page(0, false, spoof, wrong, track(1));
            data.meta().getAsJsonObject("pagination").add("extensions", JsonParser.parseString("""
                    {"date":"2024-02-29"}
                    """));
            return data;
        };
        assertEquals(List.of(DATE, DATE.plusDays(3)), f.service.dates());
        var result = f.service.history(DATE);
        assertEquals(List.of("netease:1", "netease:1"), result.stream().map(MusicDetail::getSourceRef).toList());
        assertThrows(IllegalArgumentException.class, () -> f.service.history(null));
        assertThrows(IllegalArgumentException.class, () -> f.service.history(LocalDate.MAX));
    }

    @Test void rejectsMalformedEnvelopeAndMismatchedPageBeforePublishing() {
        var f = new Fixture();
        f.read = (path, query) -> response("{\"dates\":{}}");
        assertThrows(TuneWeaveException.class, f.service::dates);
        f.read = (path, query) -> page(1, false, track(1));
        assertThrows(TuneWeaveException.class, f.service::today);
        f.read = (path, query) -> {
            var response = page(0, true, track(3));
            response.meta().getAsJsonObject("pagination").addProperty("next_offset", 2);
            return response;
        };
        assertThrows(TuneWeaveException.class, f.service::today);
        f.read = (path, query) -> {
            var response = page(0, false);
            response.meta().getAsJsonObject("pagination").add("extensions", JsonParser.parseString("""
                    {"date":"2024-03-01"}
                    """));
            return response;
        };
        assertThrows(TuneWeaveException.class, () -> f.service.history(DATE));
        f.read = (path, query) -> page(0, false);
        assertTrue(f.service.today().isEmpty());
    }

    @Test void noCredentialNoPrivateReadsAndHistoryIsIndependentOfToday() {
        var f = new Fixture();
        f.credential = "";
        assertEquals("authentication_required", assertThrows(TuneWeaveException.class, f.service::today).getCode());
        assertEquals("authentication_required", assertThrows(TuneWeaveException.class, f.service::dates).getCode());
        assertTrue(f.paths.isEmpty());
        f.credential = "account-a";
        f.capabilities.remove("recommendation_history");
        assertEquals("capability_not_supported", assertThrows(TuneWeaveException.class, f.service::dates).getCode());
        assertEquals("capability_not_supported", assertThrows(TuneWeaveException.class,
                () -> f.service.history(DATE)).getCode());
        f.read = (path, query) -> page(0, false, track(1));
        assertEquals(1, f.service.today().size());
    }

    @Test void rejectedSessionAndDeniedHistoryNeverFallBackToPublicTracks() {
        var expired = new Fixture();
        expired.authenticated = false;
        assertEquals("authentication_required", assertThrows(TuneWeaveException.class, expired.service::today).getCode());
        assertEquals(List.of("/v1/auth/session"), expired.paths);

        var denied = new Fixture();
        denied.read = (path, query) -> {
            assertEquals(TRACKS + "/history", path);
            throw new TuneWeaveException("Denied", 403, "permission_denied", false, JsonNull.INSTANCE);
        };
        assertEquals("permission_denied", assertThrows(TuneWeaveException.class,
                () -> denied.service.history(DATE)).getCode());
        assertEquals(List.of("/v1/auth/session", "/v1/capabilities", TRACKS + "/history"), denied.paths);
    }

    @Test void accountSwitchOrScopeResetDiscardsLatePages() {
        var f = new Fixture();
        f.read = (path, query) -> {
            f.credential = "account-b";
            return page(0, true, track(1));
        };
        assertThrows(CancellationException.class, f.service::today);
        assertEquals(1, Collections.frequency(f.paths, TRACKS));
        var other = new Fixture();
        other.read = (path, query) -> {
            other.entities.clear();
            return response("{\"dates\":[\"2024-02-29\"]}");
        };
        assertThrows(CancellationException.class, other.service::dates);
    }

    private static JsonObject track(int id) {
        return JsonParser.parseString("""
                {"ref":"netease:%1$d","id":"%1$d","platform":"netease","name":"Test","duration_ms":12345}
                """.formatted(id)).getAsJsonObject();
    }

    private static TuneWeaveResponse response(String data) {
        return new TuneWeaveResponse(200, JsonParser.parseString(data), new JsonObject());
    }

    private static TuneWeaveResponse page(int offset, boolean more, JsonElement... elements) {
        JsonArray data = new JsonArray();
        for (var value : elements) data.add(value);
        var meta = JsonParser.parseString("""
                {"pagination":{"limit":100,"offset":%d,"has_more":%s,"next_offset":%s}}
                """.formatted(offset, more, more ? offset + elements.length : "null"));
        return new TuneWeaveResponse(200, data, meta.getAsJsonObject());
    }

    private static final class Fixture {
        final List<String> paths = new ArrayList<>();
        final List<String> capabilities = new ArrayList<>(List.of("recommendations", "recommendation_history"));
        String credential = "account-a";
        boolean authenticated = true;
        BiFunction<String, Map<String, String>, TuneWeaveResponse> read = (path, query) -> fail(path);
        final TuneWeaveDailyRecommendations service;
        final TuneWeaveEntityMapper entities;

        Fixture() {
            var config = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                    new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getTuneWeaveBaseUrl" -> "http://127.0.0.1:7832";
                        case "getDefaultMusicPlatform" -> "qq";
                        case "getTuneWeaveCredential" -> "netease".equals(args[0]) ? credential : "other-account";
                        case "getSavedAccounts" -> List.of();
                        case "storeAccountProfile", "save" -> null;
                        default -> throw new AssertionError(method.getName());
                    });
            var gateway = new TuneWeaveGateway(config, (base, method, path, query, body, headers) -> {
                paths.add(path);
                assertEquals("GET", method);
                assertNull(body);
                assertFalse(query.containsKey("account"));
                if (path.equals("/v1/capabilities")) {
                    assertTrue(headers.isEmpty());
                    return response("""
                            [{"platform":"netease","registered":true,"capabilities":%s}]
                            """.formatted(new Gson().toJson(capabilities)));
                }
                assertEquals(List.of(credential), headers);
                if (path.equals("/v1/auth/session")) return response("""
                        {"platform":"netease","authenticated":%s,"user_id":"1","nickname":"Test","avatar_url":"https://example.org/avatar"}
                        """.formatted(authenticated));
                return read.apply(path, query);
            });
            var sessions = new EnumMap<TuneWeavePlatform, TuneWeaveSession>(TuneWeavePlatform.class);
            entities = new TuneWeaveEntityMapper(sessions::get);
            var accounts = new TuneWeaveAccountRequests(gateway, entities,
                    new TuneWeaveAuthenticationService(gateway, sessions));
            service = new TuneWeaveDailyRecommendations(gateway, entities, accounts);
        }
    }
}
