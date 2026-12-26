package indi.mopelotus.musichud.utils;

import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.utils.collections.ListenerDispatch;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;

/**
 * Notifies subscribers of playlist/album updates by id, so a UI holding a stale instance can
 * re-resolve the latest one. The {@code self} flag marks updates caused by the local client's own
 * optimistic operations, which subscribers may skip to avoid redundant churn.
 */
public final class CollectionUpdateNotifier {
    private static final ConcurrentHashMap<Long, CopyOnWriteArraySet<Consumer<Boolean>>> PLAYLIST_LISTENERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, CopyOnWriteArraySet<Consumer<Boolean>>> ALBUM_LISTENERS = new ConcurrentHashMap<>();

    private CollectionUpdateNotifier() {
    }

    public static Unregister registerPlaylist(long playlistId, Runnable listener) {
        return registerPlaylist(playlistId, ignored -> listener.run());
    }

    public static Unregister registerAlbum(long albumId, Runnable listener) {
        return registerAlbum(albumId, ignored -> listener.run());
    }

    public static Unregister registerPlaylist(long playlistId, Consumer<Boolean> listener) {
        return register(PLAYLIST_LISTENERS, playlistId, listener);
    }

    public static Unregister registerAlbum(long albumId, Consumer<Boolean> listener) {
        return register(ALBUM_LISTENERS, albumId, listener);
    }

    public static void notifyPlaylistUpdated(long playlistId) {
        notifyPlaylistUpdated(playlistId, false);
    }

    public static void notifyPlaylistUpdated(long playlistId, boolean self) {
        notifyListeners(PLAYLIST_LISTENERS, playlistId, self);
    }

    public static void notifyAlbumUpdated(long albumId) {
        notifyAlbumUpdated(albumId, false);
    }

    public static void notifyAlbumUpdated(long albumId, boolean self) {
        notifyListeners(ALBUM_LISTENERS, albumId, self);
    }

    private static Unregister register(ConcurrentHashMap<Long, CopyOnWriteArraySet<Consumer<Boolean>>> listenersMap, long id, Consumer<Boolean> listener) {
        listenersMap.compute(id, (key, listeners) -> {
            if (listeners == null) listeners = new CopyOnWriteArraySet<>();
            listeners.add(listener);
            return listeners;
        });
        return () -> listenersMap.computeIfPresent(id, (key, listeners) -> {
            listeners.remove(listener);
            return listeners.isEmpty() ? null : listeners;
        });
    }

    private static void notifyListeners(ConcurrentHashMap<Long, CopyOnWriteArraySet<Consumer<Boolean>>> listenersMap, long id, boolean self) {
        var list = listenersMap.get(id);
        if (list == null) return;
        ListenerDispatch.notifyEach(list, listener -> listener.accept(self));
    }
}
