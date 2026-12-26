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

    public synchronized Runnable request(boolean target, Executor ui, Consumer<Boolean> onFailure) {
        IIdlePlaySourceCollectionState captured = source;
        long expectedBinding = binding, expectedRequest = ++request;
        return () -> {
            synchronized (BoundSourceToggle.this) {
                if (captured == null || source != captured || binding != expectedBinding || request != expectedRequest) return;
                if (captured.isContained() == target) return;
                try {
                    if (target) captured.add(); else captured.remove();
                } catch (RuntimeException failure) {
                    if (onFailure == null) throw failure;
                    ui.execute(() -> {
                        synchronized (BoundSourceToggle.this) {
                            // A later click or a recycled button owns its own visual state.
                            if (binding == expectedBinding && request == expectedRequest)
                                onFailure.accept(captured.isContained());
                        }
                    });
                }
            }
        };
    }
}
