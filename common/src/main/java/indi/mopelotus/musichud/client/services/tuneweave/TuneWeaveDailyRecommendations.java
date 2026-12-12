package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.MalformedDataException;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import indi.mopelotus.musichud.utils.collections.ItemMapping;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import static indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform.NETEASE;

/** Account-specific daily tracks. Dates and track order always come from the selected account. */
final class TuneWeaveDailyRecommendations {
    private static final String TRACKS = "/v1/recommendations/tracks";
    private static final String HISTORY = TRACKS + "/history";
    private static final Map<String, String> PLATFORM = Map.of("platform", NETEASE.apiName());
    private static final int LIMIT = 100;
    private final TuneWeaveGateway gateway;
    private final TuneWeaveEntityMapper entities;
    private final TuneWeaveAccountRequests accounts;

    TuneWeaveDailyRecommendations(TuneWeaveGateway gateway, TuneWeaveEntityMapper entities,
                                 TuneWeaveAccountRequests accounts) {
        this.gateway = gateway;
        this.entities = entities;
        this.accounts = accounts;
    }

    List<MusicDetail> today() {
        return load("recommendations", () -> tracks(null));
    }

    List<MusicDetail> history(LocalDate date) {
        if (!validDate(date)) throw new IllegalArgumentException("Invalid historical recommendation date");
        return load("recommendation_history", () -> tracks(date));
    }

    List<LocalDate> dates() {
        return load("recommendation_history", () -> {
            JsonObject data = TuneWeaveJson.object(gateway.requestForPlatform(
                    NETEASE, "GET", HISTORY + "/dates", PLATFORM, null).data());
            JsonElement dates = data.get("dates");
            if (dates == null || !dates.isJsonArray() || dates.getAsJsonArray().size() > OffsetPagination.MAX_ITEMS)
                throw new MalformedDataException("Invalid recommendation dates");
            return ItemMapping.map("recommendation dates", dates.getAsJsonArray(),
                    TuneWeaveDailyRecommendations::parseDate).stream().distinct().toList();
        });
    }

    private <T> T load(String capability, Supplier<T> read) {
        return accounts.prepare(NETEASE, () -> {
            var capabilities = gateway.requestWithoutCredential("GET", "/v1/capabilities", PLATFORM, null);
            if (!TuneWeaveCapabilities.supports(capabilities.data(), NETEASE.apiName(), capability)) {
                throw new TuneWeaveException("Recommendation feature is unavailable", 422,
                        "capability_not_supported", false, JsonNull.INSTANCE);
            }
            return read.get();
        }).get();
    }

    private static boolean validDate(LocalDate date) {
        return date != null && date.getYear() > 0 && date.getYear() <= 9999;
    }

    private static LocalDate parseDate(JsonElement value) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().length() == 10) {
            try {
                LocalDate date = LocalDate.parse(value.getAsString());
                if (validDate(date)) return date;
            } catch (DateTimeParseException ignored) {
                // ItemMapping skips this date without discarding the other choices.
            }
        }
        throw new IllegalArgumentException("Invalid recommendation date");
    }

    private List<MusicDetail> tracks(LocalDate date) {
        List<MusicDetail> result = new ArrayList<>();
        int offset = 0;
        for (int count = 0; count < OffsetPagination.MAX_PAGES; count++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            var query = Map.of("platform", NETEASE.apiName(), "limit", Integer.toString(LIMIT),
                    "offset", Integer.toString(offset), date == null ? "source" : "date",
                    date == null ? "daily" : date.toString());
            var response = gateway.requestForPlatform(NETEASE, "GET", date == null ? TRACKS : HISTORY, query, null);
            // readPage preserves repeated tracks. Advance by the raw page size even if a track was malformed.
            var page = OffsetPagination.readPage(response, offset);
            JsonObject metadata = TuneWeaveJson.object(response.meta().get("pagination"));
            if (!response.data().isJsonArray() || page.items().size() > LIMIT
                    || !integerEquals(metadata.get("limit"), LIMIT) || !integerEquals(metadata.get("offset"), offset)
                    || page.nextOffset() != offset + page.items().size() || page.nextOffset() > OffsetPagination.MAX_ITEMS) {
                throw new MalformedDataException("Invalid daily recommendation page");
            }
            if (date != null && metadata.has("extensions")) {
                JsonElement returned = TuneWeaveJson.object(metadata.get("extensions")).get("date");
                if (returned != null && !new JsonPrimitive(date.toString()).equals(returned))
                    throw new MalformedDataException("Wrong historical recommendation date");
            }
            result.addAll(ItemMapping.map("daily recommendations", page.items(), value ->
                    entities.toTrack(NETEASE, TuneWeaveRecentHistoryService.validatedResource(
                            NETEASE, TuneWeaveRecentHistory.Kind.TRACKS, value))));
            if (page.complete()) return List.copyOf(result);
            offset = page.nextOffset();
        }
        throw new MalformedDataException("Too many recommendation pages");
    }

    private static boolean integerEquals(JsonElement value, int expected) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Integer.toString(expected).equals(value.getAsString());
    }
}
