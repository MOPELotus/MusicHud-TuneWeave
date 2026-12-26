package indi.mopelotus.musichud.client.audio;

import java.time.ZonedDateTime;
import java.util.concurrent.*;
import java.util.function.*;

/** Current/pending/retiring ownership with one bounded crossfade. No OpenAL dependency. */
final class PlaybackHandoff<L extends PlaybackHandoff.Lane> {
    interface Lane { void gain(float gain); void abortRefresh(); void discard(); }
    private static final class Preparation {
        final CompletableFuture<ZonedDateTime> result = new CompletableFuture<>();
        boolean refreshing;
    }
    private final Executor startExecutor;
    private final Consumer<Runnable> scheduleFrame;
    private final LongSupplier nanoTime;
    private final long timeoutNanos;
    private long generation;
    private volatile L current;
    private volatile L pending;
    private L retiring;
    private volatile Preparation preparation;

    PlaybackHandoff(Executor startExecutor, Consumer<Runnable> scheduleFrame, LongSupplier nanoTime) {
        this(startExecutor, scheduleFrame, nanoTime, TimeUnit.SECONDS.toNanos(30));
    }

    PlaybackHandoff(Executor startExecutor, Consumer<Runnable> scheduleFrame, LongSupplier nanoTime, long timeoutNanos) {
        this.timeoutNanos = timeoutNanos;
        this.startExecutor = startExecutor; this.scheduleFrame = scheduleFrame; this.nanoTime = nanoTime;
    }

    L current() { return current; }
    L pending() { return pending; }
    boolean preparing() { return pending != null; }

    CompletableFuture<ZonedDateTime> begin(L candidate, Function<L, CompletableFuture<ZonedDateTime>> start) {
        var request = new Preparation();
        var result = request.result;
        long ticket;
        synchronized (this) {
            ticket = ++generation;
            cancelPending();
            if (retiring != null) { retiring.discard(); retiring = null; }
            if (current != null) current.gain(1);
            pending = candidate; preparation = request;
            // Even a reused lane must stay silent until this request wins the timeout race.
            candidate.gain(0);
        }
        CompletableFuture.supplyAsync(() -> {
            // Serialize startup with abortRefresh without holding the handoff during an engine call.
            synchronized (request) {
                if (preparation != request || pending != candidate) throw new CancellationException("Playback preparation was superseded");
                var startup = start.apply(candidate);
                request.refreshing = candidate == current && !startup.isCompletedExceptionally();
                return startup;
            }
        }, startExecutor).thenCompose(Function.identity()).orTimeout(timeoutNanos, TimeUnit.NANOSECONDS).whenCompleteAsync((started, error) -> {
            long transitionStart = 0;
            boolean fade = false;
            synchronized (this) {
                if (generation != ticket || pending != candidate) return;
                pending = null;
                if (error != null) {
                    if (candidate != current) candidate.discard();
                    else {
                        if (error instanceof TimeoutException) abortRefresh(candidate, request);
                        candidate.gain(1);
                    }
                } else {
                    L old = current;
                    current = candidate;
                    retiring = old == candidate ? null : old;
                    fade = old != candidate;
                    transitionStart = nanoTime.getAsLong();
                    if (!fade) candidate.gain(1);
                }
            }
            if (error != null) result.completeExceptionally(error);
            else {
                if (fade) fade(ticket, transitionStart);
                result.complete(started);
            }
            synchronized (this) {
                if (preparation == request && pending == null) preparation = null;
            }
        }, startExecutor);
        return result;
    }

    private void fade(long ticket, long started) {
        synchronized (this) {
            if (generation != ticket || current == null) return;
            double progress = Math.clamp((nanoTime.getAsLong() - started) / 1_000_000_000.0, 0, 1);
            float fraction = (float) ((1 - Math.cos(progress * Math.PI)) / 2);
            current.gain(fraction);
            if (retiring != null) retiring.gain(1 - fraction);
            if (fraction >= 1) {
                if (retiring != null) retiring.discard();
                retiring = null;
                return;
            }
        }
        scheduleFrame.accept(() -> fade(ticket, started));
    }

    synchronized void stop() {
        generation++;
        cancelPending();
        if (current != null) current.discard();
        if (retiring != null && retiring != current) retiring.discard();
        current = null; retiring = null;
    }

    private void cancelPending() {
        L previous = pending;
        var request = preparation;
        pending = null; preparation = null;
        if (previous != null) {
            if (previous != current) previous.discard();
            else abortRefresh(previous, request);
        }
        if (request != null) request.result.completeExceptionally(new CancellationException("Playback preparation was superseded"));
    }

    private void abortRefresh(L lane, Preparation request) {
        synchronized (request) {
            if (request.refreshing) lane.abortRefresh();
        }
    }
}
