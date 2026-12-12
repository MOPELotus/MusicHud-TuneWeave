package indi.mopelotus.musichud.client.utils.ui;

import indi.mopelotus.musichud.MusicHud;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** A lazy crossfade. Querying after the HUD has been hidden advances directly to the current frame. */
public class Transitionable<T extends Mixable<T>> {
    private final int durationMs;
    private final LongSupplier clock;
    private final Object lock = new Object();
    public volatile float progress;
    private boolean transitioning;
    private long transitionStartTime;
    private T current;
    private T next;
    private Consumer<T> onCompleteCallback;

    public Transitionable(T current, int durationMs) {
        this(current, durationMs, MusicHud::getRunningMillis);
    }

    Transitionable(T current, int durationMs, LongSupplier clock) {
        this.current = current;
        this.durationMs = durationMs;
        this.clock = clock;
    }

    public void setOnCompleteCallback(Consumer<T> callback) {
        synchronized (lock) {
            onCompleteCallback = callback;
        }
    }

    public void startTransition(T next) {
        if (next == null) return;
        updateTransition();
        synchronized (lock) {
            if (current == null) {
                current = next;
                return;
            }
            if (Objects.equals(transitioning ? this.next : current, next)) return;
            if (transitioning) current = current.mix(this.next, progress);
            this.next = next;
            transitionStartTime = clock.getAsLong();
            progress = 0.0f;
            transitioning = true;
        }
    }

    public void updateTransition() {
        Consumer<T> callback;
        T completed;
        synchronized (lock) {
            if (!transitioning) return;
            long elapsed = clock.getAsLong() - transitionStartTime;
            if (durationMs > 0 && elapsed < durationMs) {
                progress = Math.max(0f, (float) elapsed / durationMs);
                return;
            }
            progress = 0f;
            transitioning = false;
            current = next;
            completed = current;
            callback = onCompleteCallback;
        }
        // Completion may start another transition. Never hold the render lock across client code.
        if (callback != null) callback.accept(completed);
    }

    public T getMixed() {
        updateTransition();
        synchronized (lock) {
            return transitioning ? current.mix(next, progress) : current;
        }
    }

    public float getProgress() {
        updateTransition();
        return progress;
    }

    public T getCurrent() {
        updateTransition();
        synchronized (lock) {
            return current;
        }
    }

    public T getNext() {
        synchronized (lock) {
            return next;
        }
    }

    public boolean isTransitioning() {
        updateTransition();
        synchronized (lock) {
            return transitioning;
        }
    }

    public long getTransitionStartMillis() {
        synchronized (lock) {
            return transitionStartTime;
        }
    }
}
