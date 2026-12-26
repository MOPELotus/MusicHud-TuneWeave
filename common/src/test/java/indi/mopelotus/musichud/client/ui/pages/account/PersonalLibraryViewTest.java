package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePersonalLibrary.Entry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PersonalLibraryViewTest {
    @Test void repeatedPurchasesKeepOccurrenceAndUnresolvedRowsNeverAcquirePlaybackIdentity() {
        var track = new MusicDetail();
        var first = PersonalLibraryView.TrackRow.purchase(new Entry(4, "kugou:item", "track", "Song", "cover", "", track));
        var next = PersonalLibraryView.TrackRow.purchase(new Entry(5, "kugou:item", "track", "Song", "cover", "", track));
        assertNotEquals(first.occurrence(), next.occurrence());
        assertSame(track, first.track());
        assertSame(track, next.track());
        var unresolved = PersonalLibraryView.TrackRow.purchase(new Entry(6, "", "unresolved", "Title", "art", "unresolved", null));
        assertEquals(6, unresolved.occurrence());
        assertEquals("Title", unresolved.name());
        assertEquals("art", unresolved.coverUrl());
        assertNull(unresolved.track());
    }
}
