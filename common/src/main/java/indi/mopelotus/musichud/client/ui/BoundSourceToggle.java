package indi.mopelotus.musichud.client.ui;

import indi.mopelotus.musichud.beans.state.IIdlePlaySourceCollectionState;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Binds delayed mutations to both a source identity and the latest user intent. */
public final class BoundSourceToggle {
    private IIdlePlaySourceCollectionState source;
    private long binding;
    private long request;

    public synchronized long bind(IIdlePlaySourceCollectionState source) {
        this.source = source;
        request++;
        return ++binding;
    }

    public synchronized boolean isBound(long expected) { return binding == expected; }

    public Runnable request(boolean target) {
        return request(target, Runnable::run, null);
    }

    public Runnable request(boolean target, Executor ui, Consumer<Boolean> restore) {
        return request(target, ui, restore, () -> {});
    }

    public synchronized Runnable request(boolean target, Executor ui, Consumer<Boolean> restore, Runnable onFailure) {
        IIdlePlaySourceCollectionState captured = source;
        long expectedBinding = binding, expectedRequest = ++request;
        if (captured == null) return () -> {};
        var apply = captured.prepareChange(() -> {
            if (captured.isContained() == target) return;
            if (target) captured.add(); else captured.remove();
        });
        return () -> {
            synchronized (BoundSourceToggle.this) {
                if (source != captured || binding != expectedBinding || request != expectedRequest) return;
                boolean failed = false;
                try {
                    if (apply.getAsBoolean()) return;
                } catch (RuntimeException failure) {
                    if (restore == null) throw failure;
                    failed = true;
                }
                if (restore == null) return;
                boolean showFailure = failed;
                ui.execute(() -> {
                    synchronized (BoundSourceToggle.this) {
                        // A later click or a recycled button owns its own visual state.
                        if (binding != expectedBinding || request != expectedRequest) return;
                        restore.accept(captured.isContained());
                        if (showFailure) onFailure.run();
                    }
                });
            }
        };
    }
}
