package indi.mopelotus.musichud.client.ui.components;

/** A queued detail may never enter the stack, or may be popped before its first attachment. */
final class DetailRouteLifecycle {
    private final Runnable start, stop;
    private boolean pushed, attached;

    DetailRouteLifecycle(Runnable start, Runnable stop) {
        this.start = start;
        this.stop = stop;
    }

    boolean active() { return pushed && attached; }

    void setPushed(boolean pushed) { update(pushed, attached); }
    void setAttached(boolean attached) { update(pushed, attached); }

    private void update(boolean pushed, boolean attached) {
        boolean previous = active();
        this.pushed = pushed;
        this.attached = attached;
        if (previous == active()) return;
        if (active()) start.run();
        else stop.run();
    }
}
