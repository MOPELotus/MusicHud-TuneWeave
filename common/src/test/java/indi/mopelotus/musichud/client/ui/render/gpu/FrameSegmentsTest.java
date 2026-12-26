package indi.mopelotus.musichud.client.ui.render.gpu;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FrameSegmentsTest {
    private final FrameSegments<String> frames = new FrameSegments<>();

    @Test void nextBackgroundCannotOverwriteThePreviousPageBeforeSubmission() {
        frames.append("A background");
        frames.append("A page");
        assertTrue(frames.swap(true).isEmpty());
        assertTrue(frames.discardUnclaimed().isEmpty());
        // The UI starts B while the renderer is saving OpenGL state for A.
        frames.append("B background");
        assertTrue(frames.swap(false).isEmpty());
        assertEquals(List.of("A background", "A page"), frames.take());
        assertTrue(frames.take().isEmpty());
        frames.append("B page");
        frames.swap(true);
        assertEquals(List.of("B background", "B page"), frames.take());
    }

    @Test void pollWithoutMainRecordingCannotStealAHalfDrawnFrame() {
        frames.append("first");
        frames.swap(false);
        assertTrue(frames.take().isEmpty());
        frames.append("second");
        frames.swap(true);
        assertEquals(List.of("first", "second"), frames.take());
    }

    @Test void cancelledDrawDoesNotLeakIntoNextFrameOrDestroyTheLastClaimedFrame() {
        frames.append("claimed");
        frames.swap(true);
        frames.append("cancelled");
        assertEquals(List.of("cancelled"), frames.discardUnclaimed());
        assertTrue(frames.discardUnclaimed().isEmpty());
        assertEquals(List.of("claimed"), frames.take());
        frames.swap(true);
        assertTrue(frames.take().isEmpty());
    }

    @Test void missedSubmissionIsReturnedForReleaseAndNeverReplayed() {
        frames.append("skipped");
        frames.swap(true);
        frames.append("current");
        assertEquals(List.of("skipped"), frames.swap(true));
        assertEquals(List.of("current"), frames.take());
    }
}
