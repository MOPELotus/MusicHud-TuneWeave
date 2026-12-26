package indi.mopelotus.musichud.beans.state;

import indi.mopelotus.musichud.interfaces.Unregister;

import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

public interface IIdlePlaySourceCollectionState {
    long getCollectionId();

    boolean isContained();

    void add();

    void remove();

    Unregister onOthersModify(Consumer<Boolean> listener);

    /** Capture the current account before queuing an edit. False means the account was retired. */
    default BooleanSupplier prepareChange(Runnable change) {
        return () -> { change.run(); return true; };
    }

    default void toggle() {
        if (isContained()) {
            remove();
        } else {
            add();
        }
    }
}
