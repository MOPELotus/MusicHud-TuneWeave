package indi.mopelotus.musichud.client.services.music;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicCollections;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.utils.collections.ListenerDispatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/** Shared client-side cache for materialized TuneWeave entities. */
public final class MusicEntityCache {
    public static final long DETAIL_FRESHNESS_MILLIS = 5 * 60 * 1000L;
    private static final Cache<Long, CollectionEntry<Playlist>> PLAYLISTS = cache();
    private static final Cache<Long, CollectionEntry<Album>> ALBUMS = cache();
    private static final Cache<Long, Artist> ARTISTS = cache();
    private static final Cache<ScopedKey, CollectionEntry<Playlist>> SCOPED_PLAYLISTS = cache();
    private static final Cache<ScopedReferenceKey, Playlist> SCOPED_REFERENCE_PLAYLISTS = cache();
    private static final Cache<ScopedKey, CollectionEntry<Album>> SCOPED_ALBUMS = cache();
    private static final Cache<ScopedKey, Artist> SCOPED_ARTISTS = cache();
    private static final Map<ScopedKey, PlaylistRead> PLAYLIST_READS = new HashMap<>();
    private static Object generation = new Object();

    public static synchronized Object captureGeneration() {
        return generation;
    }

    public static synchronized void publish(Object expectedGeneration, Runnable write) {
        if (expectedGeneration != generation) {
            throw new java.util.concurrent.CancellationException("Entity cache scope changed during load");
        }
        write.run();
    }

    private MusicEntityCache() {
    }

    private static <K, T> Cache<K, T> cache() {
        return CacheBuilder.newBuilder()
                .expireAfterAccess(5, TimeUnit.MINUTES)
                .maximumSize(50)
                .build();
    }

    public static Playlist getPlaylist(long id) {
        var entry = PLAYLISTS.getIfPresent(id);
        return entry == null ? null : entry.value();
    }

    public static Album getAlbum(long id) {
        var entry = ALBUMS.getIfPresent(id);
        return entry == null ? null : entry.value();
    }

    public static Playlist getCompletePlaylist(long id) {
        var entry = PLAYLISTS.getIfPresent(id);
        return entry != null && entry.complete() && isFresh(entry, DETAIL_FRESHNESS_MILLIS) ? entry.value() : null;
    }

    public static Album getCompleteAlbum(long id) {
        var entry = ALBUMS.getIfPresent(id);
        return entry != null && entry.complete() && isFresh(entry, DETAIL_FRESHNESS_MILLIS) ? entry.value() : null;
    }

    public static Artist getArtist(long id) {
        return ARTISTS.getIfPresent(id);
    }

    public static void putPlaylist(long id, Playlist playlist) {
        PLAYLISTS.put(id, new CollectionEntry<>(playlist, true, System.currentTimeMillis()));
    }

    public static Playlist getPlaylist(AccountScope scope, long id) {
        CollectionEntry<Playlist> entry = SCOPED_PLAYLISTS.getIfPresent(new ScopedKey(scope, id));
        return entry == null ? null : entry.value();
    }

    public static Playlist getCompletePlaylist(AccountScope scope, long id) {
        CollectionEntry<Playlist> entry = SCOPED_PLAYLISTS.getIfPresent(new ScopedKey(scope, id));
        return entry != null && entry.complete() && isFresh(entry, DETAIL_FRESHNESS_MILLIS)
                ? entry.value() : null;
    }

    /** The heart buttons, their listeners and an open detail page can all request the same playlist. */
    static CompletableFuture<Playlist> loadPlaylist(Object expected, AccountScope scope, long id, boolean refresh,
            Consumer<Playlist> progress, Function<Consumer<Playlist>, CompletableFuture<Playlist>> start) {
        ScopedKey key = new ScopedKey(scope, id);
        PlaylistRead read;
        CompletableFuture<Playlist> subscription;
        synchronized (MusicEntityCache.class) {
            if (generation != expected) return CompletableFuture.failedFuture(new CancellationException());
            if (refresh) refreshPlaylist(expected, scope, id);
            Playlist complete = getCompletePlaylist(scope, id);
            if (complete != null) return CompletableFuture.completedFuture(complete);
            var active = PLAYLIST_READS.get(key);
            if (active != null) return active.follow(progress);
            read = new PlaylistRead(key);
            PLAYLIST_READS.put(key, read);
            subscription = read.follow(progress);
        }
        // Account preparation and provider IO must never run under the entity cache lock.
        try {
            start.apply(read::publishPage).whenComplete(read::finish);
        } catch (RuntimeException failure) {
            read.finish(null, failure);
        }
        return subscription;
    }

    private static final class PlaylistRead {
        final ScopedKey key;
        final CompletableFuture<Playlist> result = new CompletableFuture<>();
        final List<Consumer<Playlist>> listeners = new ArrayList<>();
        Playlist partial;

        PlaylistRead(ScopedKey key) { this.key = key; }

        CompletableFuture<Playlist> follow(Consumer<Playlist> listener) {
            // Closing one view must not cancel the request used by other consumers.
            var subscription = result.copy();
            listeners.add(page -> {
                if (!subscription.isDone()) listener.accept(page);
            });
            if (partial != null) ListenerDispatch.notifyEach(List.of(listener), next -> next.accept(partial));
            return subscription;
        }

        void publishPage(Playlist page) {
            synchronized (MusicEntityCache.class) {
                if (PLAYLIST_READS.get(key) != this) throw new CancellationException("Playlist read superseded");
                partial = page;
                ListenerDispatch.notifyEach(List.copyOf(listeners), next -> {
                    if (PLAYLIST_READS.get(key) == this) next.accept(page);
                });
            }
        }

        void finish(Playlist playlist, Throwable error) {
            synchronized (MusicEntityCache.class) {
                if (!PLAYLIST_READS.remove(key, this)) {
                    error = new CancellationException("Playlist read superseded");
                } else if (error == null) {
                    try {
                        MusicCollections.requireUsable(key.entityId(), Playlist.class, playlist);
                        putPlaylist(key.scope(), playlist.getSourceRef(), playlist);
                        putPlaylist(key.scope(), key.entityId(), playlist);
                        putPlaylist(key.entityId(), playlist);
                    } catch (RuntimeException invalid) {
                        error = invalid;
                    }
                }
                listeners.clear();
                partial = null;
            }
            if (error == null) result.complete(playlist);
            else result.completeExceptionally(error);
        }
    }

    /** A retry may resume an incomplete page, but must not hit the previous completed detail. */
    static synchronized void refreshPlaylist(Object expected, AccountScope scope, long id) {
        if (generation != expected) return;
        var key = new ScopedKey(scope, id);
        PLAYLIST_READS.remove(key);
        var old = SCOPED_PLAYLISTS.asMap().remove(key);
        if (old != null && !old.value().getSourceRef().isBlank()) {
            SCOPED_REFERENCE_PLAYLISTS.invalidate(new ScopedReferenceKey(scope, old.value().getSourceRef()));
        }
    }

    static synchronized void refreshAlbum(Object expected, AccountScope scope, long id) {
        if (generation == expected) SCOPED_ALBUMS.invalidate(new ScopedKey(scope, id));
    }

    public static synchronized void invalidatePlaylist(AccountScope scope, Playlist playlist) {
        var key = new ScopedKey(scope, playlist.getId());
        PLAYLIST_READS.remove(key);
        SCOPED_PLAYLISTS.invalidate(key);
        SCOPED_REFERENCE_PLAYLISTS.invalidate(new ScopedReferenceKey(scope, playlist.getSourceRef()));
    }

    public static void putPlaylist(AccountScope scope, long id, Playlist playlist) {
        SCOPED_PLAYLISTS.put(new ScopedKey(scope, id),
                new CollectionEntry<>(playlist, true, System.currentTimeMillis()));
    }

    public static Playlist getPlaylist(AccountScope scope, String reference) {
        return SCOPED_REFERENCE_PLAYLISTS.getIfPresent(new ScopedReferenceKey(scope, reference));
    }

    public static void putPlaylist(AccountScope scope, String reference, Playlist playlist) {
        SCOPED_REFERENCE_PLAYLISTS.put(new ScopedReferenceKey(scope, reference), playlist);
    }

    public static void putAlbum(long id, Album album) {
        ALBUMS.put(id, new CollectionEntry<>(album, true, System.currentTimeMillis()));
    }

    public static Album getCompleteAlbum(AccountScope scope, long id) {
        CollectionEntry<Album> entry = SCOPED_ALBUMS.getIfPresent(new ScopedKey(scope, id));
        return entry != null && entry.complete() && isFresh(entry, DETAIL_FRESHNESS_MILLIS) ? entry.value() : null;
    }

    public static void putAlbum(AccountScope scope, long id, Album album) {
        SCOPED_ALBUMS.put(new ScopedKey(scope, id), new CollectionEntry<>(album, true, System.currentTimeMillis()));
    }

    public static Artist getArtist(AccountScope scope, long id) {
        return SCOPED_ARTISTS.getIfPresent(new ScopedKey(scope, id));
    }

    public static void putArtist(AccountScope scope, long id, Artist artist) {
        SCOPED_ARTISTS.put(new ScopedKey(scope, id), artist);
    }

    public static void putArtist(long id, Artist artist) {
        ARTISTS.put(id, artist);
    }

    public static boolean putPlaylistIfAbsent(long id, Playlist playlist) {
        return PLAYLISTS.asMap().putIfAbsent(id, new CollectionEntry<>(playlist, false, System.currentTimeMillis())) == null;
    }

    public static boolean putAlbumIfAbsent(long id, Album album) {
        return ALBUMS.asMap().putIfAbsent(id, new CollectionEntry<>(album, false, System.currentTimeMillis())) == null;
    }

    public static boolean putArtistIfAbsent(long id, Artist artist) {
        return ARTISTS.asMap().putIfAbsent(id, artist) == null;
    }

    static synchronized boolean putPlaylistIfAbsent(Object expected, long id, Playlist value) {
        return expected == generation && putPlaylistIfAbsent(id, value);
    }

    static synchronized boolean putAlbumIfAbsent(Object expected, long id, Album value) {
        return expected == generation && putAlbumIfAbsent(id, value);
    }

    static synchronized boolean putArtistIfAbsent(Object expected, long id, Artist value) {
        return expected == generation && putArtistIfAbsent(id, value);
    }

    /** Drops materialized entities when the TuneWeave account scope changes. */
    public static synchronized void clear() {
        generation = new Object();
        PLAYLIST_READS.clear();
        PLAYLISTS.invalidateAll();
        SCOPED_PLAYLISTS.invalidateAll();
        SCOPED_REFERENCE_PLAYLISTS.invalidateAll();
        SCOPED_ALBUMS.invalidateAll();
        SCOPED_ARTISTS.invalidateAll();
        ALBUMS.invalidateAll();
        ARTISTS.invalidateAll();
    }

    // Summary/partial entries remain available for display, but only a successful
    // detail load may promote an entry to complete. Track count is not evidence.
    public static boolean isPlaylistFresh(long id, long maxAgeMillis) {
        var entry = PLAYLISTS.getIfPresent(id);
        return entry != null && isFresh(entry, maxAgeMillis);
    }

    public static boolean isAlbumFresh(long id, long maxAgeMillis) {
        var entry = ALBUMS.getIfPresent(id);
        return entry != null && isFresh(entry, maxAgeMillis);
    }

    private static boolean isFresh(CollectionEntry<?> entry, long maxAgeMillis) {
        return isFreshAt(entry.cachedAtMillis(), System.currentTimeMillis(), maxAgeMillis);
    }

    static boolean isFreshAt(long cachedAtMillis, long nowMillis, long maxAgeMillis) {
        if (maxAgeMillis < 0 || nowMillis < cachedAtMillis) return false;
        long age = nowMillis - cachedAtMillis;
        return age >= 0 && age <= maxAgeMillis;
    }

    private record CollectionEntry<T>(T value, boolean complete, long cachedAtMillis) {
        private CollectionEntry {
            java.util.Objects.requireNonNull(value);
        }
    }

    private record ScopedKey(AccountScope scope, long entityId) {
        private ScopedKey {
            java.util.Objects.requireNonNull(scope);
        }
    }

    private record ScopedReferenceKey(AccountScope scope, String reference) {
        private ScopedReferenceKey {
            java.util.Objects.requireNonNull(scope);
            if (reference == null || reference.isBlank()) throw new IllegalArgumentException("reference");
        }
    }
}
