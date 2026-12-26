package indi.mopelotus.musichud.client.ui.hud.presentation;

import java.util.function.BooleanSupplier;

/** Serializes cover request replacement with publication and delayed retry admission. */
final class CoverRequestGate<T> {
    private T displayedTrack;
    private long generation;

    synchronized long begin() {
        return ++generation;
    }

    synchronized boolean runIfCurrent(long token, BooleanSupplier currentTrack, Runnable action) {
        if (token != generation || !currentTrack.getAsBoolean()) return false;
        action.run();
        return true;
    }

    /** A failed resize must not discard an already displayed cover for the same track. */
    synchronized boolean publishIfCurrent(long token, BooleanSupplier currentTrack, T track,
                                          boolean hasCover, Runnable publish) {
        if (token != generation || !currentTrack.getAsBoolean()) return false;
        if (!hasCover && displayedTrack == track) return false;
        publish.run();
        displayedTrack = hasCover ? track : null;
        return true;
    }

    synchronized void clear(Runnable clear) {
        generation++;
        displayedTrack = null;
        clear.run();
    }
}
