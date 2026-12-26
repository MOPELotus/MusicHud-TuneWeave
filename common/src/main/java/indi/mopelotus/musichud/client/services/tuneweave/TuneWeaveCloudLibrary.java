package indi.mopelotus.musichud.client.services.tuneweave;

import java.util.List;

public record TuneWeaveCloudLibrary(List<TuneWeaveCloudTrack> tracks, long total,
                                    long storageSize, long storageMaxSize) {
    public static final int MAX_PAGES = OffsetPagination.MAX_PAGES;
    public static final int MAX_ITEMS = OffsetPagination.MAX_ITEMS;

    /** The service offset can advance even when a page contains duplicate or invalid entries. */
    public record Page(TuneWeaveCloudLibrary library, int nextOffset, boolean complete) {}

    public TuneWeaveCloudLibrary {
        tracks = tracks == null ? List.of() : List.copyOf(tracks);
    }
}
