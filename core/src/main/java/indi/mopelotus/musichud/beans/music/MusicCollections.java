package indi.mopelotus.musichud.beans.music;
// Ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0).

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.throwable.MusicCollectionLoadException;

public final class MusicCollections {
    private MusicCollections() {
    }

    /**
     * Distinguishes a loaded collection from the failure sentinels of the same type. Ids are tested
     * because the sentinels are serialized as fresh instances: {@link Playlist#EMPTY} (-1) and
     * {@link Album#NONE} (0) are rejected while a legitimately empty collection keeps a positive id.
     */
    public static boolean isUsable(MusicCollection collection) {
        return collection != null && collection.getId() > 0;
    }

    /** Validate TuneWeave metadata before paging into it or promoting it to a complete cache entry. */
    public static void requireUsable(long id, Class<? extends MusicCollection> type, MusicCollection collection) {
        if (!isUsable(collection)) {
            throw new MusicCollectionLoadException(id, type, MusicHud.MOD_ID
                    + (type == Album.class ? ".text.albumLoadFailed" : ".text.playlistLoadFailed"));
        }
    }
}
