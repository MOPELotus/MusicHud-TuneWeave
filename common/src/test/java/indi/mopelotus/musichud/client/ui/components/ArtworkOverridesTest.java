package indi.mopelotus.musichud.client.ui.components;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArtworkOverridesTest {
    @Test void lateRefreshOrDetachOfUnderlyingPageDoesNotReplaceVisibleArtwork() {
        var stack = new ArtworkOverrides();
        Object artist = new String("route"), album = new String("route");
        assertTrue(stack.set(artist, "artist"));
        assertTrue(stack.set(album, "album"));
        assertFalse(stack.set(artist, "artist-2"));
        assertFalse(stack.set(artist, null));
        assertEquals("album", stack.currentOr("playing"));
        assertTrue(stack.set(album, null));
        assertEquals("playing", stack.currentOr("playing"));
    }

    @Test void backRestoresLatestUnderlyingCoverAndClosingWindowDropsAllOverrides() {
        var stack = new ArtworkOverrides();
        var first = new Object();
        var second = new Object();
        stack.set(first, "first");
        stack.set(second, "second");
        stack.set(first, "updated");
        assertTrue(stack.set(second, " "));
        assertEquals("updated", stack.currentOr(null));
        stack.clear();
        assertFalse(stack.set(first, null));
        assertEquals("new track", stack.currentOr("new track"));
    }
}
