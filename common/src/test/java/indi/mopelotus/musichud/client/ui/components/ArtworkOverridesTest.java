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
        assertFalse(stack.remove(artist));
        assertEquals("album", stack.currentOr("playing"));
        assertTrue(stack.remove(album));
        assertEquals("playing", stack.currentOr("playing"));
    }

    @Test void lateFirstCoverOfUnderlyingPageKeepsItsOriginalPosition() {
        var stack = new ArtworkOverrides();
        var parent = new Object();
        var child = new Object();
        assertFalse(stack.set(parent, null));
        assertEquals("playing", stack.currentOr("playing"));
        assertTrue(stack.set(child, "child"));
        assertFalse(stack.set(parent, "late-parent"));
        assertEquals("child", stack.currentOr(null));
        assertTrue(stack.remove(child));
        assertEquals("late-parent", stack.currentOr(null));
        assertFalse(stack.remove(child));
    }

    @Test void temporarilyEmptyArtworkDoesNotPromoteAnUnderlyingRoute() {
        var stack = new ArtworkOverrides();
        var parent = new Object();
        var child = new Object();
        stack.set(parent, "first");
        stack.set(child, "child");
        assertFalse(stack.set(parent, " "));
        assertFalse(stack.set(parent, "second"));
        assertEquals("child", stack.currentOr(null));
        assertTrue(stack.set(child, null));
        assertEquals("second", stack.currentOr(null));
        assertFalse(stack.remove(child));
        assertTrue(stack.remove(parent));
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
        assertFalse(stack.remove(first));
        assertEquals("new track", stack.currentOr("new track"));
    }
}
