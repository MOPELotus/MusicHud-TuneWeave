package indi.mopelotus.musichud.client.ui.pages;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UniPlaylistDirectoryTest {
    private boolean shown, current = true;
    private int loads;
    private UniPlaylistView.DirectoryUpdates attach() {
        return new UniPlaylistView.DirectoryUpdates(() -> current, () -> shown, () -> loads++);
    }

    @Test void detailEditsCoalesceWhileHiddenAndLateWritesReloadAfterReturn() {
        var updates = attach();
        updates.changed();
        updates.changed();
        assertEquals(0, loads);
        shown = true;
        updates.flush();
        updates.flush();
        assertEquals(1, loads);
        updates.changed();
        assertEquals(2, loads);
        shown = false;
        updates.flush();
        shown = true;
        updates.flush();
        assertEquals(2, loads);
    }

    @Test void accountChangeAndDetachedListenersCannotReloadAReplacement() {
        var old = attach();
        old.changed();
        current = false;
        shown = true;
        old.flush();
        old.changed();
        old.detach();
        current = true;
        var replacement = attach();
        old.changed();
        old.flush();
        replacement.flush();
        assertEquals(0, loads);
        replacement.changed();
        assertEquals(1, loads);
    }
}
