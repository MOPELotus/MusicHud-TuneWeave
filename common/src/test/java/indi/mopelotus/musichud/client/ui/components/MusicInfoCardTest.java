package indi.mopelotus.musichud.client.ui.components;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MusicInfoCardTest {
    @Test void elapsedTimeUsesTheTracksPrecisionFromTheFirstFrame() {
        assertEquals("00:00", MusicInfoCard.formatTime(0, 3_599_999));
        assertEquals("59:59", MusicInfoCard.formatTime(3_599_999, 3_599_999));
        assertEquals("00:00:00", MusicInfoCard.formatTime(0, 3_600_000));
        assertEquals("00:59:59", MusicInfoCard.formatTime(3_599_999, 3_600_000));
        assertEquals("01:00:00", MusicInfoCard.formatTime(3_600_000, 3_600_000));
    }

    @Test void recordingsLongerThanADayDoNotWrapToMidnight() {
        assertEquals("00:01:02", MusicInfoCard.formatTime(62_000, 86_402_000));
        assertEquals("24:00:02", MusicInfoCard.formatTime(86_402_000, 86_402_000));
    }
}
