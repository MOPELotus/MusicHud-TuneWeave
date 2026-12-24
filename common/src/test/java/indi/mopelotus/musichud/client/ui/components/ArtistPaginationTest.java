package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.beans.music.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ArtistPaginationTest {
    private static MusicDetail track(long id) {
        return MusicDetail.fromTuneWeave(id, "qq:track:" + id, "track", "Track", 1, Album.NONE, List.of());
    }

    @Test void resetRejectsOutstandingCompletionAndRestartsTheCursor() {
        var cursor = new ArtistPagination<MusicDetail>();
        int oldRequest = cursor.start(0);
        cursor.reset();
        int request = cursor.start(1);
        assertFalse(cursor.current(oldRequest));
        assertTrue(cursor.current(request));
        assertEquals(0, cursor.offset());
        cursor.fail();
        assertTrue(cursor.failed());
        assertEquals(-1, cursor.delay(200));
        cursor.start(200);
        assertFalse(cursor.failed());
    }

    @Test void deduplicationDoesNotReplaceTheServerCursorAndNonadvancingPagesStop() {
        var cursor = new ArtistPagination<MusicDetail>();
        cursor.start(0);
        assertEquals(List.of(1L), cursor.finish(new ArtistWorkPage<>(List.of(track(1), track(1)), 53, true))
                .stream().map(MusicDetail::getId).toList());
        assertEquals(53, cursor.offset());
        assertEquals(99, cursor.delay(1));
        cursor.start(100);
        assertEquals(List.of(2L), cursor.finish(new ArtistWorkPage<>(List.of(track(1), track(2)), 53, true))
                .stream().map(MusicDetail::getId).toList());
        assertFalse(cursor.more());
    }

    @Test void anExposedPageCannotChangeWhenTheSourceListChanges() {
        var source = new ArrayList<>(List.of(track(1)));
        var page = new ArtistWorkPage<>(source, 1, false);
        source.clear();
        assertEquals(1, page.items().getFirst().getId());
        assertThrows(UnsupportedOperationException.class, () -> page.items().clear());
    }
}
