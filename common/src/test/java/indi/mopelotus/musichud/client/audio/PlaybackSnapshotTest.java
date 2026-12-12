package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlaybackSnapshotTest {
    @Test
    void copiesAndProtectsLyricsList() {
        LyricLine line = LyricLine.builder()
                .startTime(Duration.ZERO)
                .text("line")
                .build();
        List<LyricLine> lyrics = new ArrayList<>(List.of(line));

        NowPlayingInfo.PlaybackSnapshot snapshot = new NowPlayingInfo.PlaybackSnapshot(
                null, null, lyrics, null, null);
        lyrics.clear();

        assertEquals(List.of(line), snapshot.lyrics());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.lyrics().add(line));
    }

    @Test
    void reopeningAfterTheLastFrameUsesTheSameBoundedTimeAsThePlayer() {
        ZonedDateTime start = ZonedDateTime.parse("2026-01-01T00:00:00Z");
        var track = new NowPlayingInfo.PlaybackSnapshot(null, null, null, Duration.ofSeconds(96), start);
        assertEquals(Duration.ZERO, track.playedAt(start.minusSeconds(1)));
        assertEquals(Duration.ofMillis(1234), track.playedAt(start.plusNanos(1_234_000_000)));
        assertEquals(Duration.ofSeconds(96), track.playedAt(start.plusSeconds(186)));
        var live = new NowPlayingInfo.PlaybackSnapshot(null, null, null, null, start);
        assertEquals(Duration.ofSeconds(186), live.playedAt(start.plusSeconds(186)));
    }
}
