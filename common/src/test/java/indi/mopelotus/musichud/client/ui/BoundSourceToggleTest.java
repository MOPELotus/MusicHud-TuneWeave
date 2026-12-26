package indi.mopelotus.musichud.client.ui;

import indi.mopelotus.musichud.beans.state.IIdlePlaySourceCollectionState;
import indi.mopelotus.musichud.interfaces.Unregister;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BoundSourceToggleTest {
    @Test void replacedOrDetachedBindingRejectsPendingAction() {
        var toggle = new BoundSourceToggle();
        var first = new Source();
        var second = new Source();
        long old = toggle.bind(first);
        Runnable stale = toggle.request(true);
        toggle.bind(second);
        stale.run();
        assertFalse(first.contained); assertFalse(second.contained);
        assertFalse(toggle.isBound(old));
        Runnable detached = toggle.request(true);
        toggle.bind(null); detached.run();
        assertFalse(second.contained);
    }

    @Test void latestIntentWinsAndExternalStateIsRecheckedAtExecution() {
        var toggle = new BoundSourceToggle(); var source = new Source(); toggle.bind(source);
        Runnable first = toggle.request(true), last = toggle.request(false);
        first.run(); last.run(); assertEquals(0, source.mutations);
        Runnable desired = toggle.request(true); source.contained = true; desired.run();
        assertEquals(0, source.mutations);
        toggle.request(false).run(); assertEquals(1, source.mutations); assertFalse(source.contained);
    }

    @Test void failedAddAndRemovalRestoreTheActualStateOnTheUiThread() {
        var toggle = new BoundSourceToggle();
        var source = new FailingSource();
        toggle.bind(source);
        var ui = new ArrayList<Runnable>();
        var feedback = new ArrayList<Boolean>();
        toggle.request(true, ui::add, feedback::add).run();
        assertTrue(feedback.isEmpty());
        ui.removeFirst().run();
        assertEquals(List.of(false), feedback);
        source.contained = true;
        toggle.request(false, ui::add, feedback::add).run();
        ui.removeFirst().run();
        assertEquals(List.of(false, true), feedback);
        toggle.request(false, ui::add, feedback::add).run();
        source.contained = false;
        ui.removeFirst().run();
        assertEquals(List.of(false, true, false), feedback);
    }

    @Test void queuedFailureCannotOverwriteANewerClickOrAnotherBinding() {
        var toggle = new BoundSourceToggle();
        var source = new FailingSource();
        toggle.bind(source);
        var ui = new ArrayList<Runnable>();
        toggle.request(true, ui::add, ignored -> fail("Superseded click")).run();
        toggle.request(false);
        ui.removeFirst().run();
        toggle.request(true, ui::add, ignored -> fail("Recycled binding")).run();
        toggle.bind(source);
        ui.removeFirst().run();
        toggle.request(true, ui::add, ignored -> fail("Detached binding")).run();
        toggle.bind(null);
        ui.removeFirst().run();
    }

    private static class FailingSource extends Source {
        @Override public void add() { throw new IllegalStateException("Save failed"); }
        @Override public void remove() { throw new IllegalStateException("Save failed"); }
    }

    private static class Source implements IIdlePlaySourceCollectionState {
        boolean contained; int mutations;
        public long getCollectionId() { return 1; }
        public boolean isContained() { return contained; }
        public void add() { contained = true; mutations++; }
        public void remove() { contained = false; mutations++; }
        public Unregister onOthersModify(java.util.function.Consumer<Boolean> listener) { return () -> {}; }
    }
}
