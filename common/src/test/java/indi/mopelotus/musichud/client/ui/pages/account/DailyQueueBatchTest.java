package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static indi.mopelotus.musichud.client.services.music.QueueSubmissionGate.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class DailyQueueBatchTest {
    private final ArrayDeque<Runnable> ui = new ArrayDeque<>();
    private final List<CompletableFuture<QueueSubmissionGate.Result>> requests = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>();
    private boolean current = true, connected = true;
    private int sent = -1;

    private void start() {
        new DailyQueueBatch(4, index -> {
            order.add(index);
            var result = new CompletableFuture<QueueSubmissionGate.Result>();
            requests.add(result);
            return new QueueSubmissionGate.Submission(result, () -> connected);
        }, ui::add, () -> current, count -> sent = count).start();
    }

    @Test void oneAtATimePreservesOrderAndSkipsFailedItems() {
        start();
        assertEquals(1, requests.size());
        requests.getFirst().complete(SUBMITTED);
        assertEquals(1, requests.size());
        ui.remove().run();
        requests.get(1).completeExceptionally(new IllegalArgumentException());
        ui.remove().run();
        requests.get(2).complete(REJECTED);
        ui.remove().run();
        requests.get(3).complete(SUBMITTED);
        ui.remove().run();
        assertEquals(List.of(0, 1, 2, 3), order);
        assertEquals(2, sent);
    }

    @Test void acknowledgedBatchCountsOnlyAcceptedTracksAndKeepsOrderAcrossServerRejection() {
        start();
        requests.get(0).complete(ACCEPTED); ui.remove().run();
        requests.get(1).complete(SERVER_REJECTED); ui.remove().run();
        requests.get(2).complete(ACCEPTED); ui.remove().run();
        requests.get(3).complete(SERVER_REJECTED); ui.remove().run();
        assertEquals(List.of(0, 1, 2, 3), order);
        assertEquals(2, sent);
    }

    @Test void changingDateAccountOrViewSuppressesLateFeedbackAndContinuation() {
        start();
        requests.getFirst().complete(SUBMITTED);
        current = false;
        ui.remove().run();
        assertEquals(1, requests.size());
        assertEquals(-1, sent);
    }

    @Test void disconnectStopsBeforeNextRequest() {
        start();
        requests.getFirst().complete(REJECTED);
        connected = false;
        ui.remove().run();
        assertEquals(1, requests.size());
        assertEquals(0, sent);
    }
}
