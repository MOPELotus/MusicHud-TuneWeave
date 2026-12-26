package indi.mopelotus.musichud.client.ui;

import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static indi.mopelotus.musichud.client.services.music.QueueSubmissionGate.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class TrackQueueBatchTest {
    private final ArrayDeque<Runnable> ui = new ArrayDeque<>();
    private final List<CompletableFuture<QueueSubmissionGate.Result>> requests = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>();
    private boolean current = true, connected = true;
    private TrackQueueBatch.Summary summary;
    private String message = "";

    private void start() {
        new TrackQueueBatch(4, index -> {
            order.add(index);
            var result = new CompletableFuture<QueueSubmissionGate.Result>();
            requests.add(result);
            return new QueueSubmissionGate.Submission(result, () -> connected, () -> message);
        }, ui::add, () -> current, result -> summary = result).start();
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
        assertEquals(2, summary.submitted);
        assertEquals(0, summary.accepted);
        assertEquals(1, summary.failed);
        assertEquals(1, summary.unavailable);
    }

    @Test void acknowledgedBatchCountsOnlyAcceptedTracksAndKeepsOrderAcrossServerRejection() {
        start();
        requests.get(0).complete(ACCEPTED); ui.remove().run();
        requests.get(1).complete(SERVER_REJECTED); ui.remove().run();
        requests.get(2).complete(ACCEPTED); ui.remove().run();
        requests.get(3).complete(SERVER_REJECTED); ui.remove().run();
        assertEquals(List.of(0, 1, 2, 3), order);
        assertEquals(2, summary.accepted);
        assertEquals(0, summary.submitted);
        assertEquals(2, summary.rejected);
    }

    @Test void changingDateAccountOrViewSuppressesLateFeedbackAndContinuation() {
        start();
        requests.getFirst().complete(SUBMITTED);
        current = false;
        ui.remove().run();
        assertEquals(1, requests.size());
        assertNull(summary);
    }

    @Test void disconnectStopsBeforeNextRequest() {
        start();
        requests.getFirst().complete(REJECTED);
        connected = false;
        ui.remove().run();
        assertEquals(1, requests.size());
        assertEquals(1, summary.unavailable);
        assertFalse(summary.expired);
    }

    @Test void rejectionAndTimeoutAreDistinctEvenWhenNoSongWasAccepted() {
        start();
        message = "musichud_tuneweave.text.queueInvalidResource";
        requests.getFirst().complete(SERVER_REJECTED); ui.remove().run();
        message = "musichud_tuneweave.text.queueResultUnknown";
        for (int i = 1; i < 4; i++) {
            requests.get(i).complete(SERVER_REJECTED); ui.remove().run();
        }
        assertEquals(List.of(0, 1, 2, 3), order);
        assertEquals(0, summary.accepted + summary.submitted + summary.unavailable);
        assertEquals(1, summary.rejected);
        assertEquals(3, summary.unknown);
        assertEquals("musichud_tuneweave.text.queueInvalidResource", summary.rejection);
        assertTrue(summary.hasErrors());
    }

    @Test void oldAcknowledgmentSettlesButtonWithoutFeedbackOrContinuingOnNewTransport() {
        start();
        requests.getFirst().complete(ACCEPTED);
        connected = false;
        ui.remove().run();
        assertEquals(1, requests.size());
        assertTrue(summary.expired);
        assertEquals(0, summary.accepted);
    }

    @Test void expiredSubmissionStopsEvenWhenTransportLooksCurrentAgain() {
        start();
        requests.getFirst().complete(EXPIRED);
        ui.remove().run();
        assertTrue(summary.expired);
        assertEquals(1, requests.size());
    }

    @Test void scopeChangeDuringTrackMappingStopsBeforeSubmissionAndFeedback() {
        TrackQueueBatch.play(3, index -> {
            order.add(index);
            current = false;
            return null;
        }, () -> current, result -> summary = result);
        assertEquals(List.of(0), order);
        assertNull(summary);
    }

    @Test void cancelledMappingSettlesPlayAllWithoutStartingAnotherMapping() {
        new TrackQueueBatch(3, index -> {
            order.add(index);
            throw new CancellationException();
        }, ui::add, () -> current, result -> summary = result).start();
        assertTrue(summary.expired());
        assertEquals(List.of(0), order);
        assertTrue(ui.isEmpty());
    }

    @Test void invalidLocalItemIsSkippedAndTheNextTrackStillWaitsForAcknowledgement() {
        new TrackQueueBatch(3, index -> {
            order.add(index);
            if (index == 1) throw new IllegalArgumentException("no duration");
            return new QueueSubmissionGate.Submission(CompletableFuture.completedFuture(ACCEPTED), () -> connected);
        }, ui::add, () -> current, result -> summary = result).start();
        assertEquals(List.of(0), order);
        while (!ui.isEmpty()) ui.remove().run();
        assertEquals(List.of(0, 1, 2), order);
        assertEquals(2, summary.accepted);
        assertEquals(1, summary.failed);
        assertTrue(summary.hasErrors());
    }

    @Test void switchingServersWhileSkippingAnInvalidLocalItemCannotContinueTheOldBatch() {
        new TrackQueueBatch(3, index -> {
            order.add(index);
            if (index == 1) throw new IllegalArgumentException("no duration");
            return new QueueSubmissionGate.Submission(CompletableFuture.completedFuture(ACCEPTED), () -> connected);
        }, ui::add, () -> current, result -> summary = result).start();
        ui.remove().run();
        assertEquals(List.of(0, 1), order);
        connected = false;
        ui.remove().run();
        assertTrue(summary.expired());
        assertEquals(List.of(0, 1), order);
        assertTrue(ui.isEmpty());
    }
}
