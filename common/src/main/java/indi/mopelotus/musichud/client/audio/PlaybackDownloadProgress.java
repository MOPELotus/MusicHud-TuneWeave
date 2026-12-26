package indi.mopelotus.musichud.client.audio;

import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Progress is PCM delivered to the player, not bytes discarded while catching up. */
final class PlaybackDownloadProgress {
    static final long STALL_NANOS = 30_000_000_000L;
    private final LongSupplier clock;
    private final BooleanSupplier cancelled;
    private long lastEnqueue;
    private Thread reader;
    private boolean timedOut;

    PlaybackDownloadProgress(LongSupplier clock) { this(clock, () -> false); }
    PlaybackDownloadProgress(LongSupplier clock, BooleanSupplier cancelled) {
        this.clock = clock;
        this.cancelled = cancelled;
        reset();
    }

    synchronized void reset() { lastEnqueue = clock.getAsLong(); }
    void enqueued() { reset(); }

    // Dry output enables the check. Both workers measure from the last PCM enqueue.
    private boolean stalled(boolean dry) {
        return dry && clock.getAsLong() - lastEnqueue >= STALL_NANOS;
    }

    synchronized void beforeRead(boolean dry) {
        if (stalled(dry))
            throw new IllegalStateException("Audio download made no playback progress for 30 seconds");
    }

    // A replacement decoder can stall on a partial prefill even after the previous one played.
    void observeBuffering(PcmPlaybackBuffer pcm, PcmPlaybackBuffer.Token token) {
        observePlayback(pcm.current(token) && !pcm.finished(token) && !pcm.readyToStart(token));
    }

    /** Dry-source watchdog from Ephern/MusicHud 7cd9e2fb PlaybackTask, scoped to one playback generation. */
    synchronized void observePlayback(boolean dry) {
        if (reader != null && !timedOut && stalled(dry) && !reader.isInterrupted()) {
            timedOut = true;
            reader.interrupt();
        }
    }

    /** The player can wake a blocked read without cancelling the worker that owns retries. */
    <T> T read(Supplier<T> operation) {
        synchronized (this) {
            reader = Thread.currentThread();
            timedOut = false;
        }
        T result = null;
        RuntimeException failure = null;
        boolean expired;
        try {
            result = operation.get();
        } catch (RuntimeException error) {
            failure = error;
        } finally {
            synchronized (this) {
                reader = null;
                expired = timedOut;
            }
        }
        if (expired) {
            // A decoder may return EOF, throw or even return late PCM after interruption.
            // The owner cancels its future before interrupting the worker. Check after
            // clearing our wake-up so a concurrent stop cannot lose its interrupt.
            Thread.interrupted();
            if (cancelled.getAsBoolean()) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Playback download was cancelled");
            }
            var timeout = new TimeoutException("No playable audio for 30 seconds");
            if (failure != null) timeout.initCause(failure);
            throw new IllegalStateException(timeout);
        }
        if (failure != null) throw failure;
        return result;
    }

    static boolean truncated(long decodedFrames, int sampleRate, long durationMillis) {
        if (decodedFrames < 0 || sampleRate <= 0 || durationMillis <= 0) return false;
        long tolerance = Math.max(2000, durationMillis / 20);
        long threshold = PcmPlaybackBuffer.frameAt(Math.max(0, durationMillis - tolerance), sampleRate);
        return decodedFrames < threshold;
    }
}
