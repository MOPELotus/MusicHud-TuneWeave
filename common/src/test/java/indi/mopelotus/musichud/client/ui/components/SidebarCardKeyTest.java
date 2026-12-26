package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.beans.music.MusicCollection;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.beans.user.Profile;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SidebarCardKeyTest {
    @Test void queuedReplacementRejectsTheOldPusherAfterTheSourceSetHasAlreadyChanged() {
        var old = playlist(UUID.randomUUID(), "First");
        var next = playlist(UUID.randomUUID(), "Second");
        var oldKey = SidebarView.CardKey.of(false, old);
        var nextKey = SidebarView.CardKey.of(false, next);
        Set<MusicCollection> current = Set.of(next);

        assertNotEquals(oldKey, nextKey);
        assertFalse(oldKey.isPresent(current));
        assertTrue(nextKey.isPresent(current));
        assertFalse(nextKey.isPresent(Set.of()));
    }

    @Test void remoteRenameRefreshesTheCardEvenThoughPusherEqualityUsesOnlyTheUuid() {
        UUID player = UUID.randomUUID();
        var old = playlist(player, "Before");
        var next = playlist(player, "After");

        assertEquals(old.getPusherInfo(), next.getPusherInfo());
        assertFalse(SidebarView.CardKey.of(false, old).isPresent(Set.of(next)));
        assertTrue(SidebarView.CardKey.of(false, next).isPresent(Set.of(next)));
        assertEquals(SidebarView.CardKey.of(true, old), SidebarView.CardKey.of(true, next));
        assertNotEquals(SidebarView.CardKey.of(false, next), SidebarView.CardKey.of(true, next));
    }

    private static Playlist playlist(UUID player, String name) {
        return Playlist.fromTuneWeave(1L, "fixture:playlist:1", "Same source", "", 0, 0, Profile.ANONYMOUS)
                .copyWithPusherInfo(new PusherInfo(player, name));
    }
}
