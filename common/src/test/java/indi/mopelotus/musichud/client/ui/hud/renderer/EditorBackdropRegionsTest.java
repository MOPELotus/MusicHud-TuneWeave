package indi.mopelotus.musichud.client.ui.hud.renderer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorBackdropRegionsTest {
    @Test
    void movingOrHidingPanelsDoesNotLeaveOldBlurBehind() {
        var key = new Object();
        try {
            var first = new EditorBackdropRegions.Panel(800, 600, -5, 10, 100, 150, 12, 20, 1f);
            EditorBackdropRegions.show(key, first);
            var frame = EditorBackdropRegions.snapshot(800, 600);
            assertEquals(List.of(first), frame);
            assertTrue(EditorBackdropRegions.snapshot(1024, 768).isEmpty());

            var moved = new EditorBackdropRegions.Panel(800, 600, 600, 10, 780, 150, 12, 20, 1f);
            EditorBackdropRegions.show(key, moved);
            assertEquals(List.of(moved), EditorBackdropRegions.snapshot(800, 600));
            assertEquals(List.of(first), frame);
            EditorBackdropRegions.hide(key);
            assertTrue(EditorBackdropRegions.snapshot(800, 600).isEmpty());
        } finally {
            EditorBackdropRegions.hide(key);
        }
    }

    @Test
    void invisibleOrOffscreenPanelsDoNotRequestCapture() {
        assertFalse(new EditorBackdropRegions.Panel(800, 600, 800, 10, 900, 80, 5, 20, 1f).visible(800, 600));
        assertFalse(new EditorBackdropRegions.Panel(800, 600, 10, 10, 90, 80, 5, 0, 1f).visible(800, 600));
        assertFalse(new EditorBackdropRegions.Panel(800, 600, 10, 10, 90, 80, 5, 20, 0f).visible(800, 600));
    }
}
