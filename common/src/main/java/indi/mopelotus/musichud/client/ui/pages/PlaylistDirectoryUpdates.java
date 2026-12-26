package indi.mopelotus.musichud.client.ui.pages;

import java.util.function.BooleanSupplier;

/** A cached parent stays attached while detail edits finish. Signals belong to one attachment. */
public final class PlaylistDirectoryUpdates {
    private final BooleanSupplier current, shown;
    private final Runnable refresh;
    private boolean dirty, detached;

    public PlaylistDirectoryUpdates(BooleanSupplier current, BooleanSupplier shown, Runnable refresh) {
        this.current = current;
        this.shown = shown;
        this.refresh = refresh;
    }

    public void changed() {
        if (detached || !current.getAsBoolean()) return;
        dirty = true;
        flush();
    }

    public void flush() {
        if (dirty && !detached && current.getAsBoolean() && shown.getAsBoolean()) {
            dirty = false;
            refresh.run();
        }
    }

    public void detach() { detached = true; }
}
