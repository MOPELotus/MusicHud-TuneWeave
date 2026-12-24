package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import indi.mopelotus.musichud.client.services.music.AccountScope;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Ephern/MusicHud ArtistTrackCache (7cd9e2fb), scoped to TuneWeave credentials and mapping epoch. */
final class ArtistPageCache {
    record Key(AccountScope account, Object credentialIdentity, Object epoch, String reference,
               boolean albums, String order, int offset) {}

    private final Cache<Key, CompletableFuture<TuneWeaveClientService.ArtistPage>> pages = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(100)
            .build();

    CompletableFuture<TuneWeaveClientService.ArtistPage> load(Key key,
            Supplier<CompletableFuture<TuneWeaveClientService.ArtistPage>> fetch) {
        var page = pages.asMap().computeIfAbsent(key, ignored -> fetch.get());
        page.whenComplete((value, error) -> {
            // A late failure must not evict a newer request made after a refresh.
            if (error != null || value == null) pages.asMap().remove(key, page);
        });
        return page;
    }

    void invalidate(String reference, boolean albums, String order) {
        pages.asMap().keySet().removeIf(key -> key.reference().equals(reference)
                && key.albums() == albums && key.order().equals(order));
    }

    void clear() { pages.invalidateAll(); }
}
