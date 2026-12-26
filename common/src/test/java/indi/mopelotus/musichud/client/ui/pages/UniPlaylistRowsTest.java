package indi.mopelotus.musichud.client.ui.pages;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UniPlaylistRowsTest {
    private static TuneWeaveUniItem track(String id, String reference, String title) {
        return new TuneWeaveUniItem(id, 0, "track", reference, title, List.of("Aria", "James"), "Album", 90000, "");
    }

    @Test void duplicatesKeepDistinctRowsAndSearchEditsTheOriginalOccurrence() {
        var rows = new UniPlaylistRows();
        var first = track("item_a", "qq:track:1", "Opening");
        var middle = track("item_b", "netease:track:1", "Middle");
        var last = track("item_c", first.sourceRef(), first.title());
        var full = rows.replace(List.of(first, middle, last));
        var matches = full.stream().filter(row -> row.getName().equals("Opening")).toList();
        assertEquals(2, matches.size());
        assertNotEquals(matches.getFirst().getId(), matches.getLast().getId());
        assertEquals(0, rows.position(matches.getFirst()));
        assertEquals(2, rows.position(matches.getLast()));
        assertEquals(first.sourceRef(), matches.getLast().getSourceRef());
        assertEquals(middle.sourceRef(), full.get(1).getSourceRef());
        assertTrue(matches.getLast().isClientHostedUni());
        assertEquals("Album", matches.getLast().getAlbum().getName());
        assertEquals("James", matches.getLast().getArtists().getLast().getName());
    }

    @Test void reorderingPreservesListIdsAndRejectsStaleOrRemovedClickTargets() {
        var rows = new UniPlaylistRows();
        var first = track("item_a", "qq:track:1", "A");
        var second = track("item_b", "netease:track:1", "B");
        var before = rows.replace(List.of(first, second));
        var after = rows.replace(List.of(second, first));
        assertEquals(before.getFirst().getId(), after.getLast().getId());
        assertEquals(1, rows.position(after.getLast()));
        assertEquals(-1, rows.position(before.getFirst()));
        rows.replace(List.of(first));
        assertEquals(-1, rows.position(after.getFirst()));
        assertEquals(-1, rows.position(null));
    }

    @Test void localVideoSnapshotsStaySearchableWithoutResolvingPlaybackOnLoad() {
        var rows = new UniPlaylistRows();
        var video = new TuneWeaveUniItem("item_d", 0, "video", "bilibili:BV1", "Episode", List.of(), "", 0, "");
        var row = rows.replace(List.of(video)).getFirst();
        assertEquals("video", row.getSourceKind());
        assertEquals(video.sourceRef(), row.getSourceRef());
        assertEquals(video.title(), row.getName());
        assertEquals(0, row.getDurationMillis());
        assertTrue(row.isClientHostedUni());
    }
}
