package indi.mopelotus.musichud.client.audio;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class PlaybackDownloadProgressTest {
    @Test void catchupReadsCannotKeepAnEmptyPlayerAliveForeverButQueuedAudioIsNotAStall() {
        var clock = new AtomicLong(); var progress = new PlaybackDownloadProgress(clock::get);
        clock.set(PlaybackDownloadProgress.STALL_NANOS - 1); progress.beforeRead(true);
        clock.incrementAndGet(); progress.beforeRead(false);
        assertThrows(IllegalStateException.class, () -> progress.beforeRead(true));
        progress.enqueued(); progress.beforeRead(true);
    }

    @Test void blockedReadIsInterruptedAtThirtyDrySecondsAndLateResultsEnterTheRetryPath() throws Exception {
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String outcome : new String[]{"eof", "pcm", "error"}) {
                var clock = new AtomicLong();
                var progress = new PlaybackDownloadProgress(clock::get);
                var reading = new CountDownLatch(1);
                var worker = workers.submit(() -> {
                    var failure = assertThrows(IllegalStateException.class, () -> progress.read(() -> {
                        reading.countDown();
                        try {
                            new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                            throw new AssertionError("Player did not interrupt the blocked read");
                        } catch (InterruptedException wakeup) {
                            Thread.currentThread().interrupt();
                            if ("error".equals(outcome)) throw new IllegalStateException(wakeup);
                            return "eof".equals(outcome) ? null : new byte[4];
                        }
                    }));
                    assertInstanceOf(TimeoutException.class, failure.getCause());
                    assertFalse(Thread.currentThread().isInterrupted(), "Retry backoff must be able to run");
                    progress.reset();
                    progress.beforeRead(true);
                    assertEquals("retry", progress.read(() -> "retry"));
                });
                assertTrue(reading.await(5, TimeUnit.SECONDS));
                clock.set(2 * PlaybackDownloadProgress.STALL_NANOS);
                progress.observePlayback(false);
                progress.observePlayback(true);
                clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS - 1);
                progress.observePlayback(true);
                assertFalse(worker.isDone());
                clock.incrementAndGet();
                progress.observePlayback(true);
                worker.get(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test void resumedPlaybackNewPcmAndDecoderReplacementEachRestartTheDryInterval() {
        var clock = new AtomicLong();
        var progress = new PlaybackDownloadProgress(clock::get);
        for (Runnable reset : new Runnable[]{() -> progress.observePlayback(false), progress::enqueued, progress::reset}) {
            progress.observePlayback(true);
            clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS);
            reset.run();
            assertEquals("fresh", progress.read(() -> {
                progress.observePlayback(true);
                clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS - 1);
                progress.observePlayback(true);
                return "fresh";
            }));
        }
    }

    @Test void oldGenerationCannotInterruptANewReadOrSwallowExternalCancellation() throws Exception {
        var clock = new AtomicLong();
        var old = new PlaybackDownloadProgress(clock::get);
        var current = new PlaybackDownloadProgress(clock::get);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            workers.submit(() -> {
                old.read(() -> "complete");
                old.observePlayback(true);
                clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS);
                var cancellation = new java.util.concurrent.CancellationException();
                assertSame(cancellation, assertThrows(java.util.concurrent.CancellationException.class, () -> current.read(() -> {
                    old.observePlayback(true);
                    assertFalse(Thread.currentThread().isInterrupted());
                    Thread.currentThread().interrupt();
                    throw cancellation;
                })));
                assertTrue(Thread.interrupted());
            }).get(5, TimeUnit.SECONDS);
        }
    }

    @Test void eofToleranceCoversMetadataRoundingAndUnknownDuration() {
        assertFalse(PlaybackDownloadProgress.truncated(0, 48000, 0));
        assertFalse(PlaybackDownloadProgress.truncated(48000L * 171, 48000, 180000));
        assertTrue(PlaybackDownloadProgress.truncated(48000L * 170, 48000, 180000));
        assertFalse(PlaybackDownloadProgress.truncated(48000L * 8, 48000, 10000));
        assertTrue(PlaybackDownloadProgress.truncated(48000L * 7, 48000, 10000));
    }
    @Test void publicRefreshesAreBoundedAcrossRevisionsAndRejectRetiredSessions() {
        var budget = new EarlyEofRecovery(); var first = UUID.randomUUID(); var next = UUID.randomUUID();
        budget.activate(first);
        assertTrue(budget.claim(first, 0)); assertFalse(budget.claim(first, 0));
        budget.activate(first); assertTrue(budget.claim(first, 1)); assertTrue(budget.claim(first, 2));
        assertFalse(budget.claim(first, 3));
        budget.activate(next); assertFalse(budget.claim(first, 4)); assertTrue(budget.claim(next, 0));
    }
}
