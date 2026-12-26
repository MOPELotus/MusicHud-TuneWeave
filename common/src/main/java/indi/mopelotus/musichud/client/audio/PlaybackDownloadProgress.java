package indi.mopelotus.musichud.client.audio;

import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Progress is PCM delivered to the player, not bytes discarded while catching up. */
final class PlaybackDownloadProgress {
    static final long STALL_NANOS = 30_000_000_000L;
    private final LongSupplier clock;
    private long lastEnqueue;
    private long drySince = Long.MIN_VALUE;
    private Thread reader;
    private boolean timedOut;

    PlaybackDownloadProgress() { this(System::nanoTime); }
    PlaybackDownloadProgress(LongSupplier clock) { this.clock = clock; reset(); }
    synchronized void reset() {
        lastEnqueue = clock.getAsLong();
        drySince = Long.MIN_VALUE;
    }
    void enqueued() { reset(); }
    synchronized void beforeRead(boolean dry) {
        if (dry && clock.getAsLong() - lastEnqueue >= STALL_NANOS)
            throw new IllegalStateException("Audio download made no playback progress for 30 seconds");
    }

    /** Dry-source watchdog from Ephern/MusicHud 7cd9e2fb PlaybackTask, scoped to one playback generation. */
    synchronized void observePlayback(boolean dry) {
        if (!dry) {
            drySince = Long.MIN_VALUE;
            return;
        }
        long now = clock.getAsLong();
        if (drySince == Long.MIN_VALUE) drySince = now;
        if (reader != null && !timedOut && now - drySince >= STALL_NANOS && !reader.isInterrupted()) {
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
            // Consume only our own wake-up so the existing retry delay can run.
            Thread.interrupted();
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
