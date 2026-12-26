package indi.mopelotus.musichud.client.audio;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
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

    @Test void blockedReadIsInterruptedAtThirtySecondsWithoutEnqueueAndLateResultsEnterTheRetryPath() throws Exception {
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
                clock.set(PlaybackDownloadProgress.STALL_NANOS - 1);
                progress.observePlayback(true);
                assertFalse(worker.isDone());
                clock.incrementAndGet();
                progress.observePlayback(true);
                worker.get(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test void newPcmAndDecoderReplacementEachRestartTheEnqueueInterval() {
        var clock = new AtomicLong();
        var progress = new PlaybackDownloadProgress(clock::get);
        for (Runnable reset : new Runnable[]{progress::enqueued, progress::reset}) {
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

    @Test void queuedPlaybackDefersTheWatchdogWithoutRestartingTheClock() {
        var clock = new AtomicLong();
        var progress = new PlaybackDownloadProgress(clock::get);
        clock.set(2 * PlaybackDownloadProgress.STALL_NANOS);
        var timeout = assertThrows(IllegalStateException.class, () -> progress.read(() -> {
            progress.beforeRead(false);
            progress.observePlayback(false);
            assertFalse(Thread.currentThread().isInterrupted());
            assertThrows(IllegalStateException.class, () -> progress.beforeRead(true));
            progress.observePlayback(true);
            return "late";
        }));
        assertInstanceOf(TimeoutException.class, timeout.getCause());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test void partialPrefillIsWatchedOnInitialStartupAndAfterDecoderReplacement() throws Exception {
        var clock = new AtomicLong();
        var progress = new PlaybackDownloadProgress(clock::get);
        var pcm = new PcmPlaybackBuffer(4);
        for (int attempt = 0; attempt < 2; attempt++) {
            var previous = pcm.token();
            var token = pcm.reset(1);
            progress.reset();
            assertTrue(pcm.offer(token, new PcmPlaybackBuffer.Chunk(new byte[16], 0x1103, 8000, 0)));
            progress.enqueued();
            clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS);
            var timeout = assertThrows(IllegalStateException.class, () -> progress.read(() -> {
                progress.observeBuffering(pcm, previous);
                assertFalse(Thread.currentThread().isInterrupted());
                progress.observeBuffering(pcm, token);
                return "late";
            }));
            assertInstanceOf(TimeoutException.class, timeout.getCause());

            assertTrue(pcm.offer(token, new PcmPlaybackBuffer.Chunk(new byte[3200], 0x1103, 8000, 4)));
            progress.enqueued();
            clock.addAndGet(PlaybackDownloadProgress.STALL_NANOS);
            assertEquals("ready", progress.read(() -> {
                progress.observeBuffering(pcm, token);
                return "ready";
            }));
        }
    }

    @Test void ownerCancellationAfterWatchdogWakeupWinsOverTimeout() throws Exception {
        var clock = new AtomicLong();
        var download = new CompletableFuture<Void>();
        var progress = new PlaybackDownloadProgress(clock::get, download::isCancelled);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            workers.submit(() -> {
                assertThrows(CancellationException.class, () -> progress.read(() -> {
                    clock.set(PlaybackDownloadProgress.STALL_NANOS);
                    progress.observePlayback(true);
                    assertTrue(Thread.interrupted(), "Decoder received the watchdog interrupt");
                    download.cancel(true);
                    Thread.currentThread().interrupt();
                    return "late";
                }));
                assertTrue(Thread.interrupted(), "Owner cancellation must survive the decoder returning");
            }).get(5, TimeUnit.SECONDS);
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
                var cancellation = new CancellationException();
                assertSame(cancellation, assertThrows(CancellationException.class, () -> current.read(() -> {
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
