package indi.mopelotus.musichud.client.ui.hud.presentation;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class HudTrackPresentationTest {
    @Test void timestampsFollowThePlaybackSnapshotWithoutWaitingForAnImage() {
        var model = new HudPresentationModel();
        model.updateTimeTexts(Duration.ofSeconds(12), Duration.ofSeconds(215));
        assertEquals("03:35", model.getTotalTime());
        assertEquals("03:23", model.getRemainingTime());
        model.updateTimeTexts(Duration.ofSeconds(12), Duration.ofSeconds(3670));
        assertEquals("01:01:10", model.getTotalTime());
        assertEquals("00:00:12", model.getPlayTime());
        assertEquals("01:00:58", model.getRemainingTime());
        model.updateTimeTexts(null, null);
        assertEquals("", model.getTotalTime());
        model.updateTimeTexts(Duration.ofSeconds(12), Duration.ofSeconds(3670));
        assertEquals("01:01:10", model.getTotalTime());
        model.updateTimeTexts(Duration.ZERO, Duration.ZERO);
        assertEquals("", model.getTotalTime());
        assertEquals("", model.getRemainingTime());
    }

    @Test void liveStationClockKeepsWholeHoursAndStillCachesWithinTheSecond() {
        var model = new HudPresentationModel();
        Duration station = Duration.ofDays(1);
        model.updateTimeTexts(Duration.ZERO, station);
        assertEquals("00:00:00", model.getPlayTime());
        assertEquals("24:00:00", model.getTotalTime());
        assertEquals("24:00:00", model.getRemainingTime());
        String initial = model.getPlayTime();
        model.updateTimeTexts(Duration.ofMillis(999), station);
        assertSame(initial, model.getPlayTime());
        model.updateTimeTexts(Duration.ofHours(1), station);
        assertEquals("01:00:00", model.getPlayTime());
        assertEquals("23:00:00", model.getRemainingTime());
        model.updateTimeTexts(station, station);
        assertEquals("24:00:00", model.getPlayTime());
        assertEquals("00:00:00", model.getRemainingTime());
    }

    @Test void missingArtworkClearsThePreviousSongAndRejectsLateSuccessAndFailure() {
        var gate = new CoverRequestGate<Object>();
        var display = new AtomicReference<String>();
        Object first = new Object(), second = new Object();
        long a = gate.begin();
        assertTrue(gate.publishIfCurrent(a, () -> true, first, true, () -> display.set("A")));
        long b = gate.begin();
        assertTrue(gate.publishIfCurrent(b, () -> true, second, false, () -> display.set(null)));
        assertFalse(gate.publishIfCurrent(a, () -> true, first, true, () -> display.set("A")));
        assertNull(display.get());
        long latest = gate.begin();
        assertTrue(gate.publishIfCurrent(latest, () -> true, first, true, () -> display.set("A2")));
        assertFalse(gate.publishIfCurrent(b, () -> true, second, false, () -> display.set(null)));
        assertFalse(gate.publishIfCurrent(latest, () -> false, second, false, () -> display.set(null)));
        assertEquals("A2", display.get());
    }

    @Test void failedResizeRetainsTheImageUntilTheTrackIsRetired() {
        var gate = new CoverRequestGate<Object>();
        Object track = new Object();
        var display = new AtomicReference<String>();
        gate.publishIfCurrent(gate.begin(), () -> true, track, true, () -> display.set("first"));
        long resize = gate.begin();
        assertFalse(gate.publishIfCurrent(resize, () -> true, track, false, () -> display.set(null)));
        assertEquals("first", display.get());
        gate.clear(() -> display.set(null));
        assertFalse(gate.publishIfCurrent(resize, () -> true, track, true, () -> display.set("late")));
        assertNull(display.get());
        assertTrue(gate.publishIfCurrent(gate.begin(), () -> true, track, false, () -> display.set(null)));
    }
}
