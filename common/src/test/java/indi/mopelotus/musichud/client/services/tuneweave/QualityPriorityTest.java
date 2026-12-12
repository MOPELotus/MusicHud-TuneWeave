package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.beans.music.MusicResourceInfo;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.beans.music.QualityPriority;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static indi.mopelotus.musichud.beans.music.Quality.*;
import static org.junit.jupiter.api.Assertions.*;

class QualityPriorityTest {
    @Test void legacyQualitySurvivesMalformedOrMissingSettings() {
        for (String bad : List.of("", "{", "null", "[]", "[null]", "[123]", "[\"UNKNOWN\"]", "[\"NONE\"]", "x".repeat(1025))) {
            assertSame(HIRES, QualityPriority.read(bad, "[]", HIRES).first());
        }
        for (String bad : List.of("", "{", "null", "[123]", "[null]", "[\"UNKNOWN\"]")) {
            assertSame(HIRES, QualityPriority.read("[\"STANDARD\"]", bad, HIRES).first());
        }
        assertSame(EX_HIGH, QualityPriority.orderFromLegacy(HIGHER).first());
    }

    @Test void dragOrderRoundTripsAndAliasesCannotDisableEveryTier() {
        var priority = new QualityPriority(List.of(HIGHER, EX_HIGH, DOLBY, VIVID), Quality.selectable());
        assertEquals(List.of(EX_HIGH), priority.enabledOrder());
        assertEquals(Quality.selectable().size(), priority.order().size());
        assertEquals(priority, QualityPriority.read(QualityPriority.toJson(priority.order()),
                QualityPriority.toJson(priority.disabled()), STANDARD));
        assertThrows(UnsupportedOperationException.class, () -> priority.order().clear());
    }

    @Test void serviceDowngradeOnlyProbesMorePreferredEnabledAlternatives() {
        var calls = new ArrayList<Quality>();
        var priority = new QualityPriority(List.of(HIRES, LOSSLESS, EX_HIGH, STANDARD), List.of(LOSSLESS));
        var selected = TuneWeavePlaybackService.chooseStream(priority, requested -> {
            calls.add(requested);
            return resource(requested, requested == HIRES ? STANDARD : HIGHER);
        });
        assertEquals(List.of(HIRES, EX_HIGH), calls);
        assertSame(HIGHER, selected.getActualQuality());
    }

    @Test void unavailableResourceCanFallBackButAuthenticationFailuresNeverReplay() {
        var calls = new ArrayList<Quality>();
        var priority = QualityPriority.orderFromLegacy(LOSSLESS);
        var selected = TuneWeavePlaybackService.chooseStream(priority, requested -> {
            calls.add(requested);
            return requested == LOSSLESS ? MusicResourceInfo.NONE : resource(requested, NONE);
        });
        assertEquals(List.of(LOSSLESS, EX_HIGH), calls);
        assertSame(EX_HIGH, selected.getRequestedQuality());
        calls.clear();
        assertThrows(TuneWeaveException.class, () -> TuneWeavePlaybackService.chooseStream(priority, requested -> {
            calls.add(requested);
            throw new TuneWeaveException("unauthorized", 401, "auth", false, null);
        }));
        assertEquals(List.of(LOSSLESS), calls);
    }

    @Test void failedImprovementDoesNotDiscardAnAlreadyPlayableStream() {
        var playable = resource(LOSSLESS, STANDARD);
        assertSame(playable, TuneWeavePlaybackService.chooseStream(QualityPriority.orderFromLegacy(LOSSLESS),
                requested -> {
                    if (requested == LOSSLESS) return playable;
                    throw new TuneWeaveException("unavailable", false);
                }));
    }

    private static MusicResourceInfo resource(Quality requested, Quality actual) {
        MusicResourceInfo result = new MusicResourceInfo();
        result.setUrl("https://example.org/track");
        result.setQualityMetadata(requested, actual);
        return result;
    }
}
