package indi.mopelotus.musichud.client.services.music;

import indi.mopelotus.musichud.beans.music.Playlist;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class SharedPlaylistReadTest {
    private final AccountScope account = new AccountScope("netease", "one");
    private final Object generation = MusicEntityCache.captureGeneration();

    @AfterEach void reset() { MusicEntityCache.clear(); }

    private static Playlist playlist(long id) {
        var value = Playlist.empty(id);
        value.setSourceRef("netease:" + id);
        return value;
    }

    private CompletableFuture<Playlist> read(AccountScope scope, long id, boolean refresh,
                                              Consumer<Playlist> progress, CompletableFuture<Playlist> result) {
        return MusicEntityCache.loadPlaylist(generation, scope, id, refresh, progress, publish -> {
            assertFalse(Thread.holdsLock(MusicEntityCache.class));
            return result;
        });
    }

    @Test void concurrentButtonsAndDetailsSharePagesAndOnlyOneProviderRequest() {
        var future = new CompletableFuture<Playlist>();
        var publisher = new AtomicReference<Consumer<Playlist>>();
        var first = new ArrayList<Playlist>();
        var main = MusicEntityCache.loadPlaylist(generation, account, 42, false, first::add, publish -> {
            publisher.set(publish);
            return future;
        });
        var preview = playlist(42);
        publisher.get().accept(preview);
        var followers = new ArrayList<CompletableFuture<Playlist>>();
        var pages = new ArrayList<Playlist>();
        for (int i = 0; i < 20; i++) {
            followers.add(MusicEntityCache.loadPlaylist(generation, account, 42, false, pages::add,
                    publish -> fail("duplicate request")));
        }
        assertEquals(20, pages.size());
        assertNull(MusicEntityCache.getCompletePlaylist(account, 42));
        followers.removeFirst().cancel(false);
        var complete = playlist(42);
        publisher.get().accept(complete);
        future.complete(complete);
        assertEquals(39, pages.size(), "cancelled follower received another page");
        assertSame(complete, main.join());
        followers.forEach(result -> assertSame(complete, result.join()));
        assertEquals(List.of(preview, complete), first);
        assertSame(complete, MusicEntityCache.getPlaylist(account, "netease:42"));
        assertSame(complete, MusicEntityCache.loadPlaylist(generation, account, 42, false,
                ignored -> fail(), publish -> fail("completed request was not cached")).join());
    }

    @Test void refreshEditAndAccountClearPreventLateResultsFromOverwritingNewerData() {
        for (String event : List.of("refresh", "edit", "logout")) {
            var previous = new CompletableFuture<Playlist>();
            var publisher = new AtomicReference<Consumer<Playlist>>();
            var stale = MusicEntityCache.loadPlaylist(generation, account, 42, true, ignored -> fail(), publish -> {
                publisher.set(publish);
                return previous;
            });
            if (event.equals("edit")) MusicEntityCache.invalidatePlaylist(account, playlist(42));
            if (event.equals("logout")) MusicEntityCache.clear();
            var fresh = playlist(42);
            var latest = new CompletableFuture<Playlist>();
            var current = MusicEntityCache.loadPlaylist(MusicEntityCache.captureGeneration(), account, 42,
                    event.equals("refresh"), ignored -> {}, publish -> latest);
            assertThrows(CancellationException.class, () -> publisher.get().accept(playlist(42)));
            previous.complete(playlist(42));
            assertTrue(stale.isCompletedExceptionally());
            assertNull(MusicEntityCache.getCompletePlaylist(account, 42));
            latest.complete(fresh);
            assertSame(fresh, current.join());
            assertSame(fresh, MusicEntityCache.getCompletePlaylist(account, 42));
        }
        assertTrue(MusicEntityCache.loadPlaylist(generation, account, 42, true,
                ignored -> fail(), publish -> fail()).isCompletedExceptionally());
    }

    @Test void failedOrRejectedLoadCanRetryWithoutInterruptingAnotherAccountOrPlaylist() {
        var slow = new CompletableFuture<Playlist>();
        var slowRead = read(account, 42, false, ignored -> {}, slow);
        var other = new AccountScope("netease", "two");
        var second = playlist(42);
        var next = playlist(43);
        assertSame(second, read(other, 42, false, ignored -> {}, CompletableFuture.completedFuture(second)).join());
        assertSame(next, read(account, 43, false, ignored -> {}, CompletableFuture.completedFuture(next)).join());
        slow.completeExceptionally(new IllegalStateException("offline"));
        assertTrue(slowRead.isCompletedExceptionally());
        assertTrue(MusicEntityCache.loadPlaylist(generation, account, 42, false, ignored -> {},
                publish -> { throw new IllegalStateException("rejected"); }).isCompletedExceptionally());
        assertTrue(read(account, 42, false, ignored -> {}, CompletableFuture.completedFuture(Playlist.EMPTY)).isCompletedExceptionally());
        var recovered = playlist(42);
        assertSame(recovered, read(account, 42, false, ignored -> {}, CompletableFuture.completedFuture(recovered)).join());
        assertSame(second, MusicEntityCache.getCompletePlaylist(other, 42));
        assertSame(next, MusicEntityCache.getCompletePlaylist(account, 43));
    }
}
