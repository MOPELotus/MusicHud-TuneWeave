package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.client.audio.AudioPlaybackInfo;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AudioInfoTrackerTest {
    @Test void oldPollCannotRestoreDetailsAfterSwitchDetachOrClear() {
        List<Runnable> queued = new ArrayList<>();
        List<Long> published = new ArrayList<>();
        AudioInfoTracker tracker = new AudioInfoTracker(() -> true, (job, delay) -> queued.add(job),
                ignored -> {}, id -> new AudioPlaybackInfo(id, Quality.HIRES, Quality.LOSSLESS,
                Quality.LOSSLESS, Quality.LOSSLESS, false, "qq", FormatType.FLAC, 0, 0, 0, "FLAC", null, null),
                info -> published.add(info == null ? -1L : info.musicId()));
        tracker.bind(4);
        tracker.bind(8);
        queued.removeFirst().run();
        assertEquals(List.of(4L, 8L), published);
        tracker.onViewDetachedFromWindow(null);
        queued.removeFirst().run();
        assertEquals(List.of(4L, 8L, -1L), published);
        tracker.onViewAttachedToWindow(null);
        tracker.clear();
        queued.removeFirst().run();
        tracker.onViewAttachedToWindow(null);
        assertEquals(List.of(4L, 8L, -1L, 8L), published);
        assertTrue(queued.isEmpty());
    }
}
