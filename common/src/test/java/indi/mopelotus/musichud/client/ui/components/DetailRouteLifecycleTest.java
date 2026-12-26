package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DetailRouteLifecycleTest {
    @Test void cancelledBeforeEntryDoesNotStartRequestsEvenIfALateAttachmentArrives() {
        var detail = new DetailRouteLifecycle(() -> fail("Unexpected load"), () -> fail("Never loaded"));
        detail.setPushed(true);
        detail.setPushed(false);
        detail.setAttached(true);
        detail.setAttached(false);
        assertFalse(detail.active());
    }

    @Test void reattachmentResubscribesOnceAndPopRejectsUpdatesBeforeLateDetach() {
        var tracks = new ObservableSequencedSet<String>();
        var ui = new ArrayDeque<Runnable>();
        var updates = new ArrayList<String>();
        class Detail {
            final CallbackGeneration callbacks = new CallbackGeneration();
            Unregister subscription;
            void start() {
                assertNull(subscription);
                long generation = callbacks.next();
                subscription = tracks.registerOnChange(() -> {
                    String last = tracks.getLast();
                    callbacks.post(ui::add, generation, () -> updates.add(last));
                });
            }
            void stop() {
                callbacks.next();
                subscription.unregister();
                subscription = null;
            }
        }
        var detail = new Detail();
        var route = new DetailRouteLifecycle(detail::start, detail::stop);
        route.setPushed(true);
        tracks.add("queued");
        assertTrue(ui.isEmpty());
        route.setAttached(true);
        tracks.add("old");
        route.setAttached(false);
        tracks.add("detached");
        assertEquals(1, ui.size());
        route.setAttached(true);
        route.setPushed(true);
        tracks.add("current");
        while (!ui.isEmpty()) ui.removeFirst().run();
        assertEquals(List.of("current"), updates);
        tracks.add("late");
        route.setPushed(false);
        tracks.add("popped");
        route.setAttached(false);
        assertNull(detail.subscription);
        ui.removeFirst().run();
        assertTrue(ui.isEmpty());
        assertEquals(List.of("current"), updates);
    }
}
