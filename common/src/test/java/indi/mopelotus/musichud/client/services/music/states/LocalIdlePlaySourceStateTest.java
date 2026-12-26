package indi.mopelotus.musichud.client.services.music.states;

import indi.mopelotus.musichud.beans.api.IdlePlaySource;
import indi.mopelotus.musichud.beans.api.IdlePlayMode;
import indi.mopelotus.musichud.client.ui.BoundSourceToggle;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.user.Profile;
import indi.mopelotus.musichud.network.payloads.C2SPayload;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.AddToIdlePlaySourceMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.RemoveFromIdlePlaySourceMessage;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class LocalIdlePlaySourceStateTest {
    @Test void delayedStarsCannotAddToAnotherStoreOrRemoveItsMatchingSource() {
        for (boolean adding : new boolean[]{true, false}) {
            var source = new IdlePlaySource(42, Playlist.class);
            Set<IdlePlaySource> first = new HashSet<>(), second = new HashSet<>();
            if (!adding) { first.add(source); second.add(source); }
            var config = new AtomicReference<>(first);
            var packets = new ArrayList<C2SPayload>();
            var saves = new java.util.concurrent.atomic.AtomicInteger();
            var state = new LocalIdlePlaySourceState(config::get, saves::incrementAndGet,
                    (type, id) -> CompletableFuture.completedFuture(playlist()), packets::add, Runnable::run);
            state.loadFromConfig();
            var star = new BoundSourceToggle();
            star.bind(state.collection(playlist()));
            var ui = new ArrayList<Runnable>();
            var checked = new ArrayList<Boolean>();
            var delayed = star.request(adding, ui::add, checked::add, () -> fail("An earlier account was retired"));
            config.set(second);
            state.clearForAccountSwitch();
            state.loadFromConfig();
            packets.clear();
            delayed.run();
            ui.forEach(Runnable::run);
            assertEquals(first, second);
            assertEquals(0, saves.get());
            assertTrue(packets.isEmpty());
            assertEquals(List.of(!adding), checked);
            star.request(adding).run();
            assertEquals(1, saves.get());
            assertEquals(adding, second.contains(source));
        }
    }

    @Test void roundTripRetiresQueuedModeEditsEvenWithTheSameCollectionAndConfig() {
        var previous = new IdlePlaySource(42, Playlist.class);
        Set<IdlePlaySource> config = new HashSet<>(Set.of(previous));
        var packets = new ArrayList<C2SPayload>();
        var saves = new java.util.concurrent.atomic.AtomicInteger();
        var state = new LocalIdlePlaySourceState(() -> config, saves::incrementAndGet,
                (type, id) -> CompletableFuture.completedFuture(playlist()), packets::add, Runnable::run);
        var bound = state.collection(playlist());
        Runnable edit = () -> state.setPlayMode(playlist(), IdlePlayMode.SEQUENTIAL);
        var stale = bound.prepareChange(edit);
        state.clearForAccountSwitch();
        state.clearForAccountSwitch();
        assertFalse(stale.getAsBoolean());
        assertSame(previous, config.iterator().next());
        assertTrue(packets.isEmpty());
        assertEquals(0, saves.get());
        assertTrue(bound.prepareChange(edit).getAsBoolean());
        assertEquals(1, saves.get());
        assertEquals(IdlePlayMode.SEQUENTIAL, state.getPlayMode(playlist()));
    }

    @Test void failedSaveCannotPublishAnAddAndRetryStillPersistsBeforeNotification() {
        Set<IdlePlaySource> config = new HashSet<>();
        var events = new ArrayList<String>();
        var stale = new java.util.concurrent.atomic.AtomicBoolean(true);
        var state = new LocalIdlePlaySourceState(() -> config, () -> {
            assertEquals(1, config.size());
            if (stale.get()) throw new IllegalStateException("Shared store changed");
            events.add("saved");
        }, (type, id) -> fail("Already loaded"), payload -> events.add("sent"), Runnable::run);
        state.onAdd(value -> events.add("added"));
        state.onChange(value -> events.add("changed"));
        assertThrows(IllegalStateException.class, () -> state.add(playlist()));
        assertTrue(events.isEmpty());
        assertTrue(config.isEmpty());
        assertTrue(state.getSources().isEmpty());
        stale.set(false);
        state.add(playlist());
        assertEquals(List.of("saved", "added", "changed", "sent"), events);
    }

    @Test void failedRemovalAndModeChangesPreserveTheOriginalEntryAndPublishedSource() {
        var source = new IdlePlaySource(42, Playlist.class, IdlePlayMode.SEQUENTIAL)
                .withReference("netease:playlist:42");
        Set<IdlePlaySource> config = new HashSet<>(Set.of(source));
        var events = new ArrayList<String>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> { throw new IllegalStateException("Stale"); },
                (type, id) -> CompletableFuture.completedFuture(playlist()), packet -> events.add("sent"), Runnable::run);
        state.loadFromConfig();
        var published = state.getSources().iterator().next();
        events.clear();
        state.onRemove(value -> events.add("removed"));
        state.onChange(value -> events.add("changed"));
        assertThrows(IllegalStateException.class, () -> state.setPlayMode(playlist(), IdlePlayMode.RANDOM));
        assertSame(source, config.iterator().next());
        assertEquals(IdlePlayMode.SEQUENTIAL, state.getPlayMode(playlist()));
        assertThrows(IllegalStateException.class, () -> state.remove(playlist()));
        assertSame(published, state.getSources().iterator().next());
        assertSame(source, config.iterator().next());
        assertEquals("netease:playlist:42", config.iterator().next().getSourceReference());
        assertTrue(events.isEmpty());
    }

    @Test void failedRemovalLeavesRecoveryAndItsErrorIntact() {
        var source = new IdlePlaySource(42, Playlist.class);
        Set<IdlePlaySource> config = new HashSet<>(Set.of(source));
        var sent = new ArrayList<C2SPayload>();
        var pending = new CompletableFuture<Playlist>();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var state = new LocalIdlePlaySourceState(() -> config, () -> { throw new IllegalStateException("Stale"); },
                (type, id) -> calls.getAndIncrement() == 0
                        ? CompletableFuture.failedFuture(new IllegalStateException("Offline")) : pending, sent::add, Runnable::run);
        state.loadFromConfig();
        var recovery = state.recover(Playlist.class, 42);
        assertThrows(IllegalStateException.class, () -> state.remove(playlist()));
        assertFalse(recovery.isDone());
        assertTrue(state.isInLoadError(Playlist.class, 42));
        assertSame(source, config.iterator().next());
        assertTrue(sent.isEmpty());
        pending.complete(playlist());
        assertTrue(recovery.join());
        assertEquals(1, sent.size());
    }

    @Test void failedPartialAddRevertsTheOptimisticStarWithoutPublishing() {
        var partial = playlist();
        partial.setMusicTrackCount(2);
        var pending = new CompletableFuture<Playlist>();
        Set<IdlePlaySource> config = new HashSet<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> { throw new IllegalStateException("Stale"); },
                (type, id) -> pending, message -> fail("Uncommitted packet"), Runnable::run);
        var bound = state.collection(partial);
        var checked = new ArrayList<Boolean>();
        bound.onOthersModify(checked::add);
        bound.add();
        assertTrue(bound.isContained());
        assertTrue(state.getSources().isEmpty());
        pending.complete(playlist());
        assertFalse(bound.isContained());
        assertEquals(List.of(false), checked);
        assertTrue(state.isInLoadError(Playlist.class, 42));
        assertTrue(config.isEmpty());
        assertTrue(state.getSources().isEmpty());
    }

    @Test void reconnectCompletesSupersededRecoveryAndRejectsItsLateDetails() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var sent = new ArrayList<C2SPayload>();
        var requests = new ArrayList<CompletableFuture<Playlist>>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> fail("Unexpected save"), (type, id) -> {
            var request = new CompletableFuture<Playlist>();
            requests.add(request);
            return request;
        }, sent::add, Runnable::run);
        state.loadFromConfig();
        requests.getFirst().completeExceptionally(new IllegalStateException("Offline"));
        var recovery = state.recover(Playlist.class, 42);
        state.loadFromConfig();
        assertTrue(recovery.isDone());
        assertFalse(recovery.join());
        requests.get(1).complete(playlist());
        assertTrue(sent.isEmpty());
        requests.get(2).complete(playlist());
        assertEquals(1, sent.size());
        assertFalse(state.isInLoadError(Playlist.class, 42));
    }

    @Test void persistedReferenceRestoresWithoutWarmNumericMapper() {
        var source = new IdlePlaySource(42, Playlist.class, indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL)
                .withReference("netease:playlist:42");
        Set<IdlePlaySource> config = new HashSet<>(Set.of(source));
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {},
                (type, id) -> { throw new AssertionError("Cold restore must use stable source reference"); },
                sent::add, Runnable::run, (type, reference) -> {
                    assertEquals("netease:playlist:42", reference);
                    return CompletableFuture.completedFuture(playlist());
                });
        state.loadFromConfig();
        assertEquals(1, state.getSources().size());
        assertEquals(1, sent.size());
        assertEquals(indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL, state.getPlayMode(playlist()));
    }

    @Test void removedPartialSourceCannotReturnWhenItsDetailsArrive() {
        var partial = playlist(); partial.setMusicTrackCount(2);
        Set<IdlePlaySource> config = new HashSet<>();
        List<C2SPayload> sent = new ArrayList<>();
        var pending = new CompletableFuture<Playlist>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> pending, sent::add, Runnable::run);
        var toggle = new BoundSourceToggle();
        toggle.bind(state.collection(partial));
        toggle.request(true).run();
        assertTrue(sent.isEmpty());
        toggle.request(false).run();
        pending.complete(playlist());
        assertEquals(1, sent.size());
        assertTrue(state.getSources().isEmpty());
    }

    @Test void selectedModeIsPersistedAndIncludedInClientSnapshot() {
        Set<IdlePlaySource> config = new HashSet<>();
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {},
                (type, id) -> CompletableFuture.completedFuture(playlist()), sent::add, Runnable::run);
        state.setPlayMode(playlist(), indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL);
        assertEquals(indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL, config.iterator().next().getMode());
        var message = (indi.mopelotus.musichud.network.payloads.pushMessages.c2s.AddToIdlePlaySourceMessage) sent.getLast();
        assertEquals(indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL, message.idlePlaySource().getMode());
    }

    @Test
    void userRemovalWhileRestoreIsPendingCannotBeUndoneByLateDetails() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var pending = new CompletableFuture<Playlist>();
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {},
                (type, id) -> pending, sent::add, Runnable::run);
        state.loadFromConfig();
        state.remove(playlist());
        pending.complete(playlist());
        assertTrue(config.isEmpty());
        assertTrue(state.getSources().isEmpty());
        assertEquals(1, sent.size());
        assertInstanceOf(indi.mopelotus.musichud.network.payloads.pushMessages.c2s.RemoveFromIdlePlaySourceMessage.class,
                sent.getFirst());
    }

    @Test
    void failedSiblingDoesNotDiscardSuccessfulSourceAndRetryCanRecover() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(
                new IdlePlaySource(42, Playlist.class), new IdlePlaySource(43, Playlist.class)));
        Map<Long, CompletableFuture<Playlist>> requests = new HashMap<>();
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> {
            var future = new CompletableFuture<Playlist>();
            requests.put(id, future);
            return future;
        }, sent::add, Runnable::run);
        state.loadFromConfig();
        requests.get(43L).completeExceptionally(new IllegalStateException("offline"));
        requests.get(42L).complete(playlist());
        assertFalse(state.isLoaded());
        assertEquals(1, state.getSources().size());
        assertEquals(42, state.getSources().iterator().next().getId());
        assertEquals(1, sent.size());
        state.loadFromConfig();
        requests.get(42L).complete(playlist());
        requests.get(43L).complete(Playlist.fromTuneWeave(43, "netease:playlist:43", "Recovered", "",
                0, 0, Profile.ANONYMOUS));
        assertEquals(2, state.getSources().size());
        assertTrue(state.isLoaded());
    }

    @Test
    void resetRejectsQueuedCompletionThenReconnectPublishesOnce() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        List<Runnable> tasks = new ArrayList<>();
        List<CompletableFuture<Playlist>> requests = new ArrayList<>();
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> {
            var future = new CompletableFuture<Playlist>();
            requests.add(future);
            return future;
        }, sent::add, tasks::add);
        state.loadFromConfig();
        state.loadFromConfig();
        assertEquals(1, tasks.size());
        tasks.removeFirst().run();
        requests.getFirst().complete(playlist());
        state.reset();
        tasks.removeFirst().run();
        assertTrue(state.getSources().isEmpty());
        assertTrue(sent.isEmpty());
        state.loadFromConfig();
        tasks.removeFirst().run();
        requests.get(1).complete(playlist());
        tasks.removeFirst().run();
        assertEquals(1, sent.size());
        assertEquals(1, state.getSources().size());
        assertEquals(1, config.size());
    }

    @Test
    void failedDetailsDoNotPublishAndUnsupportedTypeNeverCallsLoader() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> fail("unexpected save"),
                (type, id) -> CompletableFuture.failedFuture(new IllegalStateException("offline")),
                sent::add, Runnable::run);
        state.loadFromConfig();
        assertTrue(sent.isEmpty());
        assertTrue(state.getSources().isEmpty());
        assertFalse(state.isLoaded(), "failed batch must remain retryable");
        state.loadFromConfig();
        assertThrows(java.util.concurrent.CompletionException.class, () -> state.load(String.class, 1).join());
    }

    @Test
    void synchronousLoaderFailureLeavesBatchRetryable() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        List<C2SPayload> sent = new ArrayList<>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> {
            throw new IllegalStateException("setup failure");
        }, sent::add, Runnable::run);
        state.loadFromConfig();
        assertFalse(state.isLoaded());
        assertTrue(sent.isEmpty());
    }

    @Test void recoveryIsSharedAcrossWidgetsAndRemovalRejectsLateResult() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var requests = new ArrayList<CompletableFuture<Playlist>>();
        var sent = new ArrayList<C2SPayload>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> {
            var request = new CompletableFuture<Playlist>(); requests.add(request); return request;
        }, sent::add, Runnable::run);
        state.loadFromConfig();
        requests.getFirst().completeExceptionally(new IllegalStateException("offline"));
        assertTrue(state.isInLoadError(Playlist.class, 42));
        var recovery = state.recover(Playlist.class, 42);
        assertSame(recovery, state.recover(Playlist.class, 42));
        assertEquals(2, requests.size());
        state.remove(playlist());
        assertFalse(recovery.join());
        requests.getLast().complete(playlist());
        assertFalse(state.isInLoadError(Playlist.class, 42));
        assertTrue(state.getSources().isEmpty());
        assertTrue(config.isEmpty());
        assertEquals(1, sent.size());
    }

    @Test void recoveryRetainsModeAndClearsWarningOnlyAfterPublishing() {
        var source = new IdlePlaySource(42, Playlist.class, indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL)
                .withReference("netease:playlist:42");
        Set<IdlePlaySource> config = new HashSet<>(Set.of(source));
        var pending = new CompletableFuture<Playlist>();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var sent = new ArrayList<C2SPayload>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type, id) -> fail("Must retain reference"),
                sent::add, Runnable::run, (type, ref) -> calls.getAndIncrement() == 0
                    ? CompletableFuture.failedFuture(new IllegalStateException("offline")) : pending);
        var changes = new ArrayList<IdlePlaySource>();
        state.onLoadErrorChanged(changes::add);
        state.loadFromConfig();
        var result = state.recover(Playlist.class, 42);
        assertTrue(state.isInLoadError(Playlist.class, 42));
        pending.complete(playlist());
        assertTrue(result.join());
        assertFalse(state.isInLoadError(Playlist.class, 42));
        assertEquals(2, changes.size());
        assertEquals(source.getMode(), ((indi.mopelotus.musichud.network.payloads.pushMessages.c2s.AddToIdlePlaySourceMessage)sent.getLast()).idlePlaySource().getMode());
    }

    @Test void resetCompletesRecoveryAndRejectsPreviousAccountResult() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var pending = new CompletableFuture<Playlist>();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var sent = new ArrayList<C2SPayload>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type,id) -> calls.getAndIncrement() == 0
                ? CompletableFuture.failedFuture(new IllegalStateException("offline")) : pending, sent::add, Runnable::run);
        state.loadFromConfig();
        var result = state.recover(Playlist.class, 42);
        state.reset();
        pending.complete(playlist());
        assertFalse(result.join());
        assertTrue(sent.isEmpty());
        assertTrue(state.getSources().isEmpty());
    }

    @Test void switchingWithdrawsPublishedSourcesAndReloadsTheSameIdWithoutSavingEitherStore() {
        var source = new IdlePlaySource(42, Playlist.class);
        Set<IdlePlaySource> local = new HashSet<>(Set.of(source));
        Set<IdlePlaySource> shared = new HashSet<>(Set.of(source));
        var config = new AtomicReference<>(local);
        var sent = new ArrayList<C2SPayload>();
        var state = new LocalIdlePlaySourceState(config::get, () -> fail("Unexpected save during restoration"),
                (type, id) -> CompletableFuture.completedFuture(playlist()), sent::add, Runnable::run);
        state.loadFromConfig();
        var previous = state.getSources().iterator().next();
        var changes = new ArrayList<Long>();
        state.onRemove(collection -> changes.add(collection.getId()));
        state.onChange(collection -> changes.add(collection.getId()));
        config.set(shared);
        state.clearForAccountSwitch();
        assertFalse(state.isLoaded());
        assertTrue(state.getSources().isEmpty());
        assertEquals(List.of(42L, 42L), changes);
        assertEquals(source, assertInstanceOf(RemoveFromIdlePlaySourceMessage.class, sent.get(1)).idlePlaySource());
        state.loadFromConfig();
        assertEquals(3, sent.size());
        assertInstanceOf(AddToIdlePlaySourceMessage.class, sent.getLast());
        assertNotSame(previous, state.getSources().iterator().next());
        assertEquals(Set.of(source), local);
        assertEquals(Set.of(source), shared);
    }

    @Test void queuedRestorationCannotStartWithCredentialsFromTheNextAccount() {
        var tasks = new ArrayList<Runnable>();
        var state = new LocalIdlePlaySourceState(() -> Set.of(new IdlePlaySource(42, Playlist.class)),
                () -> fail("Unexpected save"), (type, id) -> fail("Old request started in new account"),
                payload -> fail("Unexpected publication"), tasks::add);
        state.loadFromConfig();
        state.clearForAccountSwitch();
        tasks.removeFirst().run();
        assertTrue(tasks.isEmpty());
    }

    @Test void switchingRejectsLateAddRecoveryAndRestorationEvenWithAnIdenticalSource() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var requests = new ArrayList<CompletableFuture<Playlist>>();
        var sent = new ArrayList<C2SPayload>();
        var state = new LocalIdlePlaySourceState(() -> config, () -> fail("Unexpected save"), (type, id) -> {
            var request = new CompletableFuture<Playlist>();
            requests.add(request);
            return request;
        }, sent::add, Runnable::run);
        state.loadFromConfig();
        requests.getFirst().completeExceptionally(new IllegalStateException("offline"));
        var recovery = state.recover(Playlist.class, 42);
        var partial = playlist();
        partial.setMusicTrackCount(2);
        state.add(partial);
        state.loadFromConfig();
        state.clearForAccountSwitch();
        assertTrue(recovery.isDone());
        assertFalse(recovery.join());
        assertFalse(state.isInLoadError(Playlist.class, 42));
        state.loadFromConfig();
        assertEquals(5, requests.size());
        for (var stale : requests.subList(1, 4)) stale.complete(playlist());
        assertTrue(sent.isEmpty());
        assertTrue(state.getSources().isEmpty());
        requests.getLast().complete(playlist());
        assertEquals(1, sent.size());
        assertInstanceOf(AddToIdlePlaySourceMessage.class, sent.getFirst());
    }

    @Test void rejectedExecutorLeavesSourceRetryable() {
        Set<IdlePlaySource> config = new HashSet<>(Set.of(new IdlePlaySource(42, Playlist.class)));
        var state = new LocalIdlePlaySourceState(() -> config, () -> {}, (type,id) -> fail("Rejected"),
                payload -> fail("No publication"), task -> {throw new java.util.concurrent.RejectedExecutionException();});
        state.loadFromConfig();
        assertFalse(state.isLoaded());
        assertTrue(state.isInLoadError(Playlist.class, 42));
        assertFalse(state.recover(Playlist.class, 42).join());
    }

    private static Playlist playlist() {
        return Playlist.fromTuneWeave(42, "netease:playlist:42", "Test", "", 0, 0, Profile.ANONYMOUS);
    }
}
