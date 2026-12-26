package indi.mopelotus.musichud.client.ui.render.gpu;

import java.util.ArrayList;
import java.util.List;

/** The UI producer may start the next frame as soon as the renderer swaps the main recording. */
final class FrameSegments<T> {
    private List<T> pending = new ArrayList<>();
    private List<T> ready = List.of();

    synchronized void append(T segment) {
        pending.add(segment);
    }

    /** Called while the producer is blocked by the host. An empty poll must leave its work alone. */
    synchronized List<T> swap(boolean hasRecording) {
        if (!hasRecording) return List.of();
        List<T> missed = ready;
        ready = drainPending();
        return missed;
    }

    synchronized List<T> take() {
        List<T> result = ready;
        ready = List.of();
        return result;
    }

    synchronized List<T> discardUnclaimed() {
        return drainPending();
    }

    private List<T> drainPending() {
        if (pending.isEmpty()) return List.of();
        List<T> result = pending;
        pending = new ArrayList<>();
        return result;
    }
}
