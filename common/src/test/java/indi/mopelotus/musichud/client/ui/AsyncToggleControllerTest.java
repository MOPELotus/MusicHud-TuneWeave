package indi.mopelotus.musichud.client.ui;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class AsyncToggleControllerTest {
    @Test void rapidLikeClicksShowTheLastChoiceAndOnlyCommitItAfterTheDelay() {
        var delayed = new ArrayDeque<Runnable>();
        var controller = new AsyncToggleController(Runnable::run, delayed::add);
        var writes = new ArrayList<Boolean>();
        var checked = new AtomicBoolean();
        var enabled = new AtomicBoolean();
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> {
            writes.add(selected);
            return CompletableFuture.completedFuture(null);
        }, (value, active) -> { checked.set(value); enabled.set(active); }, error -> fail(error));

        controller.request(true);
        assertTrue(checked.get());
        assertTrue(enabled.get());
        controller.request(false);
        assertFalse(checked.get());
        delayed.removeFirst().run();
        delayed.removeFirst().run();
        assertTrue(writes.isEmpty());

        controller.request(true);
        controller.request(false);
        controller.request(true);
        delayed.removeFirst().run();
        delayed.removeFirst().run();
        assertTrue(writes.isEmpty());
        delayed.removeFirst().run();
        assertEquals(List.of(true), writes);
    }

    @Test void rebindAndDetachRejectDelayedLikeClicksEvenWithAnotherClickPending() {
        var delayed = new ArrayDeque<Runnable>();
        var controller = new AsyncToggleController(Runnable::run, delayed::add);
        var writes = new ArrayList<String>();
        for (String track : List.of("first", "second")) {
            controller.bind(() -> CompletableFuture.completedFuture(false), selected -> {
                writes.add(track);
                return CompletableFuture.completedFuture(null);
            }, (value, active) -> {}, error -> fail(error));
            controller.request(true);
        }
        delayed.removeFirst().run();
        controller.unbind();
        delayed.removeFirst().run();
        assertTrue(writes.isEmpty());
    }

    @Test void externalFavoriteChangesUpdateTheBaselineWithoutReplacingPendingIntent() {
        var delayed = new ArrayDeque<Runnable>();
        var controller = new AsyncToggleController(Runnable::run, delayed::add);
        var checked = new AtomicBoolean();
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> fail("Already up to date"),
                (value, active) -> checked.set(value), error -> fail(error));
        controller.request(true);
        controller.external(controller.binding(), false);
        assertTrue(checked.get());
        controller.external(controller.binding(), true);
        delayed.removeFirst().run();
        assertTrue(checked.get());
    }

    @Test void lateWriteCompletionCannotBypassTheNextDelayAndFailureRollsBack() {
        var delayed = new ArrayDeque<Runnable>();
        var controller = new AsyncToggleController(Runnable::run, delayed::add);
        var writes = new ArrayList<Boolean>();
        var results = new ArrayDeque<CompletableFuture<Void>>();
        var checked = new AtomicBoolean();
        var errors = new AtomicInteger();
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> {
            writes.add(selected);
            results.add(new CompletableFuture<>());
            return results.getLast();
        }, (value, active) -> checked.set(value), error -> errors.incrementAndGet());
        controller.request(true);
        delayed.removeFirst().run();
        controller.request(false);
        results.removeFirst().complete(null);
        assertEquals(List.of(true), writes);
        assertFalse(checked.get());
        delayed.removeFirst().run();
        assertEquals(List.of(true, false), writes);
        results.removeFirst().completeExceptionally(new IllegalStateException("offline"));
        assertTrue(checked.get());
        assertEquals(1, errors.get());
    }

    @Test void newerLikeChoiceSurvivesAnOlderFailureAndWaitsForTheFirstWrite() {
        var delayed = new ArrayDeque<Runnable>();
        var controller = new AsyncToggleController(Runnable::run, delayed::add);
        var writes = new ArrayList<Boolean>();
        var first = new CompletableFuture<Void>();
        var checked = new AtomicBoolean();
        var errors = new AtomicInteger();
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> {
            writes.add(selected);
            return writes.size() == 1 ? first : CompletableFuture.completedFuture(null);
        }, (value, active) -> checked.set(value), error -> errors.incrementAndGet());
        controller.request(true);
        delayed.removeFirst().run();
        controller.request(false);
        controller.request(true);
        delayed.removeFirst().run();
        delayed.removeFirst().run();
        assertEquals(List.of(true), writes);
        first.completeExceptionally(new IllegalStateException("offline"));
        assertEquals(1, errors.get());
        assertEquals(List.of(true, true), writes);
        assertTrue(checked.get());
    }

    @Test void serializesWritesAndFailureRollsBackToConfirmedState() {
        var controller = new AsyncToggleController(Runnable::run);
        var writes = new ArrayList<Boolean>(); var results = new ArrayList<CompletableFuture<Void>>();
        var checked = new AtomicBoolean(); var errors = new AtomicInteger();
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> {
            writes.add(selected); var future = new CompletableFuture<Void>(); results.add(future); return future;
        }, (value, enabled) -> checked.set(value), error -> errors.incrementAndGet());
        controller.request(true); controller.request(false);
        assertEquals(List.of(true), writes);
        results.getFirst().complete(null); assertEquals(List.of(true, false), writes);
        results.getLast().completeExceptionally(new IllegalStateException("offline"));
        assertTrue(checked.get()); assertEquals(1, errors.get());
    }

    @Test void rebindAndDetachIgnoreLateReadAndWriteCallbacks() {
        var queue = new ArrayDeque<Runnable>(); var checked = new AtomicBoolean();
        var controller = new AsyncToggleController(queue::add);
        var old = new CompletableFuture<Boolean>();
        controller.bind(() -> old, value -> CompletableFuture.completedFuture(null), (value, enabled) -> checked.set(value), error -> fail());
        old.complete(true);
        controller.bind(() -> CompletableFuture.completedFuture(false), value -> CompletableFuture.completedFuture(null),
                (value, enabled) -> checked.set(value), error -> fail());
        while (!queue.isEmpty()) queue.removeFirst().run(); assertFalse(checked.get());
        controller.request(true); controller.unbind(); checked.set(false);
        while (!queue.isEmpty()) queue.removeFirst().run(); assertFalse(checked.get());
    }

    @Test void initialReadFailureCanBeRetriedWithoutIssuingMutation() {
        var controller = new AsyncToggleController(Runnable::run); var reads = new AtomicInteger(); var writes = new AtomicInteger();
        controller.bind(() -> reads.incrementAndGet() == 1 ? CompletableFuture.failedFuture(new IllegalStateException())
                        : CompletableFuture.completedFuture(true), value -> { writes.incrementAndGet(); return CompletableFuture.completedFuture(null); },
                (value, enabled) -> {}, error -> {});
        controller.request(true); assertEquals(2, reads.get()); assertEquals(0, writes.get()); assertTrue(controller.initialized());
    }

    @Test void reentrantInvalidationDuringRenderingCannotStartOldReadOrWrite() {
        var controller = new AsyncToggleController(Runnable::run); var calls = new AtomicInteger();
        controller.bind(() -> { calls.incrementAndGet(); return CompletableFuture.completedFuture(false); },
                selected -> { calls.incrementAndGet(); return CompletableFuture.completedFuture(null); },
                (selected, enabled) -> controller.unbind(), error -> fail());
        assertEquals(0, calls.get());
        controller.bind(() -> CompletableFuture.completedFuture(false), selected -> { calls.incrementAndGet(); return CompletableFuture.completedFuture(null); },
                (selected, enabled) -> { if (selected) controller.unbind(); }, error -> fail());
        controller.request(true); assertEquals(0, calls.get());
    }
}
