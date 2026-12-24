package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.client.services.music.AccountScope;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ArtistPageCacheTest {
    private static ArtistPageCache.Key key(AccountScope account, Object credential, Object epoch,
            String reference, boolean albums, String order, int offset) {
        return new ArtistPageCache.Key(account, credential, epoch, reference, albums, order, offset);
    }

    @Test void anInflightPageIsSharedButEveryResourceAndAccountDimensionIsIsolated() {
        var cache = new ArtistPageCache();
        Object credential = new Object(), epoch = new Object();
        var account = new AccountScope("qq", "one");
        var original = key(account, credential, epoch, "qq:artist:1", false, "hot", 0);
        var future = new CompletableFuture<TuneWeaveClientService.ArtistPage>();
        var calls = new AtomicInteger();
        assertSame(future, cache.load(original, () -> { calls.incrementAndGet(); return future; }));
        assertSame(future, cache.load(original, () -> { throw new AssertionError("duplicate request"); }));
        for (var different : List.of(
                key(new AccountScope("qq", "two"), credential, epoch, "qq:artist:1", false, "hot", 0),
                key(account, new Object(), epoch, "qq:artist:1", false, "hot", 0),
                key(account, credential, new Object(), "qq:artist:1", false, "hot", 0),
                key(account, credential, epoch, "netease:artist:1", false, "hot", 0),
                key(account, credential, epoch, "qq:artist:1", true, "", 0),
                key(account, credential, epoch, "qq:artist:1", false, "time", 0),
                key(account, credential, epoch, "qq:artist:1", false, "hot", 53))) {
            var other = cache.load(different, () -> {
                calls.incrementAndGet();
                return new CompletableFuture<>();
            });
            assertNotSame(future, other);
        }
        assertEquals(8, calls.get());
    }

    @Test void failureCanRetryAndAnOldFailureCannotEvictARefreshedPage() {
        var cache = new ArtistPageCache();
        var key = key(AccountScope.ANONYMOUS, new Object(), new Object(), "qq:artist:1", false, "time", 0);
        var old = new CompletableFuture<TuneWeaveClientService.ArtistPage>();
        cache.load(key, () -> old);
        cache.invalidate("qq:artist:1", false, "time");
        var fresh = new CompletableFuture<TuneWeaveClientService.ArtistPage>();
        cache.load(key, () -> fresh);
        old.completeExceptionally(new IllegalStateException("offline"));
        assertSame(fresh, cache.load(key, () -> { throw new AssertionError("evicted fresh page"); }));
        fresh.completeExceptionally(new IllegalStateException("offline"));
        var recovered = CompletableFuture.completedFuture(new TuneWeaveClientService.ArtistPage(List.of(), List.of(), 0, true));
        assertSame(recovered, cache.load(key, () -> recovered));
        assertTrue(cache.load(key, () -> { throw new AssertionError("lost successful page"); }).join().complete());
    }
}
