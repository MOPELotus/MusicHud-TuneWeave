package indi.mopelotus.musichud.client.ui.pages;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioStation;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class RadioStationInteractionTest {
    private final ArrayDeque<Runnable> ui = new ArrayDeque<>();
    private Object account = new Object();
    private final ScopedViewTasks tasks = new ScopedViewTasks(Runnable::run, ui::add, () -> account,
            new ScopedViewTasks.Prepare() {
                public <T> Supplier<T> capture(Supplier<T> request) { return request; }
            });
    private TuneWeaveRadioStation station = styled(false);

    private static TuneWeaveRadioStation styled(boolean subscribed) {
        return new TuneWeaveRadioStation("netease:difm:1", "Station", "Description", "Cover",
                "Category", "Region", "Program", subscribed);
    }

    private void attach() {
        tasks.attach();
        tasks.load(progress -> station, ignored -> {}, error -> fail(error));
        ui.remove().run();
    }

    @Test void styledStationKeepsConfirmedSubscriptionAcrossTrackRefreshAndCanUnsubscribe() {
        attach();
        List<Boolean> writes = new ArrayList<>();
        for (boolean expected : List.of(true, false)) {
            assertTrue(RadioDetailView.toggleSubscription(tasks, station, (target, value) -> writes.add(value),
                    saved -> station = RadioDetailView.stationForRefresh(saved, ref -> fail("Unexpected station detail")),
                    error -> fail(error)));
            assertFalse(RadioDetailView.toggleSubscription(tasks, station, (target, value) -> fail("Duplicate write"),
                    saved -> fail(), error -> fail(error)));
            assertEquals(styled(!expected), station);
            ui.remove().run();
            assertEquals(styled(expected), station);
        }
        assertEquals(List.of(true, false), writes);
    }

    @Test void failedAndStaleSubscriptionsDoNotReplaceTheCurrentStation() {
        attach();
        var failure = new IllegalStateException("Offline");
        List<RuntimeException> errors = new ArrayList<>();
        assertTrue(RadioDetailView.toggleSubscription(tasks, station, (target, value) -> { throw failure; },
                saved -> station = saved, errors::add));
        ui.remove().run();
        assertEquals(List.of(failure), errors);
        assertEquals(styled(false), station);

        assertTrue(RadioDetailView.toggleSubscription(tasks, station, (target, value) -> {},
                saved -> station = saved, errors::add));
        account = new Object();
        ui.remove().run();
        assertEquals(styled(false), station);
        assertEquals(List.of(failure), errors);
    }

    @Test void broadcastsRefreshTheirDetailsFromTheService() {
        var broadcast = new TuneWeaveRadioStation("netease:radio:1", "News", "", "", "", "", "", false);
        var refreshed = new TuneWeaveRadioStation(broadcast.reference(), "News", "", "", "", "", "Live", true);
        assertSame(refreshed, RadioDetailView.stationForRefresh(broadcast, ref -> {
            assertEquals(broadcast.reference(), ref);
            return refreshed;
        }));
    }

    @Test void onlyTheUnfilteredRadioCatalogIncludesStyledStations() {
        assertTrue(PodcastRadioView.includeStyledStations("", ""));
        assertFalse(PodcastRadioView.includeStyledStations("music", ""));
        assertFalse(PodcastRadioView.includeStyledStations("", "east"));
        assertFalse(PodcastRadioView.includeStyledStations("music", "east"));
    }
}
