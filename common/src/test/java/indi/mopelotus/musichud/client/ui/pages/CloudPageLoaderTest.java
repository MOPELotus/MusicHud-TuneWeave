package indi.mopelotus.musichud.client.ui.pages;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudLibrary;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudTrack;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class CloudPageLoaderTest {
    private Object account = new Object();
    private final ArrayDeque<Runnable> workers = new ArrayDeque<>(), ui = new ArrayDeque<>();
    private final List<Integer> offsets = new ArrayList<>();
    private final List<TuneWeaveCloudLibrary> results = new ArrayList<>();
    private final ScopedViewTasks view = scope();
    private final CloudPageLoader loader = new CloudPageLoader(view, scope(), offset -> {
        offsets.add(offset);
        if (offset == 99) return page(199, true, "b", "d");
        return offset == 0 ? page(100, false, "a", "b") : page(200, true, "b", "c");
    }, results::add, error -> fail(error));

    @Test void onlyLoadsWithinThresholdAndRetainsAccountActionsAndServerOffset() {
        view.attach();
        loader.refresh();
        deliver();
        var row = view.capture();
        loader.maybeLoadMore(435, 500, 0, 1000, 64);
        loader.maybeLoadMore(436, 500, 20, 1000, 64);
        assertTrue(workers.isEmpty());
        nearBottom();
        nearBottom();
        assertEquals(1, workers.size());
        deliver();
        assertEquals(List.of(0, 100), offsets);
        assertEquals(List.of("a", "b", "c"), results.getLast().tracks().stream().map(TuneWeaveCloudTrack::reference).toList());
        assertEquals(123, results.getLast().storageMaxSize());
        assertTrue(view.isCurrent(row));
        nearBottom();
        assertTrue(workers.isEmpty());
    }

    @Test void refreshAccountSwitchAndDetachRejectLatePages() {
        view.attach();
        loader.refresh();
        deliver();
        nearBottom();
        workers.remove().run();
        loader.refresh();
        ui.remove().run();
        assertEquals(1, results.size());
        deliver();
        nearBottom();
        workers.remove().run();
        account = new Object();
        ui.remove().run();
        assertEquals(2, results.size());
        loader.refresh();
        deliver();
        nearBottom();
        loader.detach();
        view.detach();
        workers.remove().run();
        while (!ui.isEmpty()) ui.remove().run();
        assertEquals(3, results.size());
        assertEquals(List.of(0, 100, 0, 100, 0), offsets);
    }

    @Test void deleteKeepsLoadedRowsAndReissuesRacingPageAtShiftedServerOffset() {
        view.attach();
        loader.refresh();
        deliver();
        var row = view.capture();
        nearBottom();
        workers.remove().run(); // The old page is waiting for UI delivery.
        var calls = new ArrayList<String>();
        loader.delete(row, "a", () -> calls.add("delete"), () -> calls.add("saved"), error -> fail(error));
        assertTrue(loader.isDeleting());
        loader.delete(row, "b", () -> fail(), () -> fail(), error -> fail(error));
        nearBottom();
        workers.remove().run();
        ui.removeLast().run(); // Accept the delete before the stale page.
        assertFalse(loader.isDeleting());
        assertTrue(view.isCurrent(row));
        assertEquals(List.of("delete", "saved"), calls);
        assertEquals(List.of("b"), references());
        ui.remove().run();
        assertEquals(2, results.size());
        assertEquals(1, workers.size());
        deliver();
        assertEquals(List.of(0, 100, 99), offsets);
        assertEquals(List.of("b", "d"), references());

        loader.delete(row, "a", () -> fail(), () -> fail(), error -> fail(error));
        loader.delete(row, "b", () -> {}, () -> calls.add("saved"), error -> fail(error));
        deliver();
        nearBottom();
        assertTrue(workers.isEmpty());
        assertEquals(List.of("d"), references());
    }

    @Test void failedDeletePreservesRowsAndResumesDeferredScrollingAtUnchangedOffset() {
        view.attach();
        loader.refresh();
        deliver();
        var problems = new ArrayList<RuntimeException>();
        var failure = new IllegalStateException("rejected");
        loader.delete(view.capture(), "a", () -> { throw failure; }, () -> fail(), problems::add);
        nearBottom();
        nearBottom();
        assertEquals(1, workers.size());
        deliver();
        assertEquals(List.of(failure), problems);
        assertEquals(List.of("a", "b"), references());
        assertFalse(loader.isDeleting());
        assertEquals(1, workers.size());
        deliver();
        assertEquals(List.of(0, 100), offsets);
        assertEquals(List.of("a", "b", "c"), references());
    }

    @Test void deletingOnlyVisibleRowContinuesWithoutNeedingAnotherScrollEvent() {
        var source = new ArrayList<>(List.of("a", "b"));
        var singleRowPages = new CloudPageLoader(view, scope(), offset -> {
            offsets.add(offset);
            var item = page(offset + 1, offset + 1 == source.size(), source.get(offset));
            var library = new TuneWeaveCloudLibrary(item.library().tracks(), source.size(), 42, 123);
            return new TuneWeaveCloudLibrary.Page(library, item.nextOffset(), item.complete());
        }, results::add, error -> fail(error));
        view.attach();
        singleRowPages.refresh();
        deliver();
        singleRowPages.delete(view.capture(), "a", source::removeFirst, () -> {}, error -> fail(error));
        deliver();
        assertEquals(1, results.getLast().total());
        assertTrue(references().isEmpty());
        deliver();
        assertEquals(List.of(0, 0), offsets);
        assertEquals(List.of("b"), references());
        assertTrue(workers.isEmpty());
    }

    @Test void staleDeleteCannotAffectAnotherAccountOrReattachedView() {
        view.attach();
        loader.refresh();
        deliver();
        var oldDialog = view.capture();
        loader.delete(oldDialog, "a", () -> {}, () -> fail(), error -> fail(error));
        nearBottom();
        workers.remove().run();
        account = new Object();
        ui.remove().run();
        assertFalse(loader.isDeleting());
        assertTrue(workers.isEmpty());
        loader.refresh();
        deliver();
        loader.delete(oldDialog, "a", () -> fail(), () -> fail(), error -> fail(error));
        loader.delete(view.capture(), "a", () -> fail(), () -> fail(), error -> fail(error));
        loader.detach();
        view.detach();
        view.attach();
        loader.refresh();
        deliver();
        deliver();
        assertEquals(3, results.size());
        assertEquals(List.of("a", "b"), references());
        assertTrue(workers.isEmpty());
    }

    private List<String> references() {
        return results.getLast().tracks().stream().map(TuneWeaveCloudTrack::reference).toList();
    }

    private void nearBottom() { loader.maybeLoadMore(456, 500, 20, 1000, 64); }
    private void deliver() { workers.remove().run(); ui.remove().run(); }

    private ScopedViewTasks scope() {
        return new ScopedViewTasks(workers::add, ui::add, () -> account, new ScopedViewTasks.Prepare() {
            public <T> Supplier<T> capture(Supplier<T> request) { return request; }
        });
    }

    private static TuneWeaveCloudLibrary.Page page(int next, boolean complete, String... references) {
        var tracks = Arrays.stream(references)
                .map(ref -> new TuneWeaveCloudTrack(ref, null, "", 0, "", 0, "", "", "")).toList();
        return new TuneWeaveCloudLibrary.Page(
                new TuneWeaveCloudLibrary(tracks, -1, 42, complete ? -1 : 123), next, complete);
    }
}
