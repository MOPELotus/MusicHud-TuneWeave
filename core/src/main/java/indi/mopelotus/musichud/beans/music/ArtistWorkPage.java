package indi.mopelotus.musichud.beans.music;

import java.util.List;

/** Ephern/MusicHud Beta 1 page contract; TuneWeave owns the cursor, including unavailable entries. */
public record ArtistWorkPage<T>(List<T> items, int nextOffset, boolean more) {
    public ArtistWorkPage {
        items = List.copyOf(items);
    }

    public static <T> ArtistWorkPage<T> empty() {
        return new ArtistWorkPage<>(List.of(), 0, false);
    }
}
