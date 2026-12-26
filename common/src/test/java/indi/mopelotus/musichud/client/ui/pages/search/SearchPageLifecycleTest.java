package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import indi.mopelotus.musichud.beans.api.SearchType;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.ui.AsyncToggleController;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.components.LayoutTestContext;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.ui.pages.search.SearchMusicResultView.TrackEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class SearchPageLifecycleTest {
    @Test void constructingACancellableSearchRootDoesNotPublishIt() {
        var current = SearchView.getInstance();
        new SearchView(new LayoutTestContext());
        assertSame(current, SearchView.getInstance());
    }

    @Test void overlappingPagesKeepThePendingLikeOnTheOriginalRow() {
        var delayed = new ArrayDeque<Runnable>();
        var writes = new ArrayList<String>();
        var like = new AsyncToggleController(Runnable::run, delayed::add);
        var rows = new VirtualizedListLayout<TrackEntry, View>(new LayoutTestContext(), new VirtualizedListLayout.Adapter<>() {
            public long idOf(TrackEntry entry) { return entry.id(); }
            public View createItem(ViewGroup parent) { return new View(parent.getContext()); }
            public long boundIdOf(View view) { return view.getTag() instanceof Long id ? id : -1; }
            public void clearItem(View view) {
                if (boundIdOf(view) == 0) like.unbind();
                view.setTag(null);
            }
            public void bindItem(View view, TrackEntry entry) {
                view.setTag(entry.id());
                if (entry.id() != 0) return;
                like.unbind();
                like.bind(() -> CompletableFuture.completedFuture(false), selected -> {
                    writes.add(entry.detail().getSourceRef());
                    return CompletableFuture.completedFuture(null);
                }, (selected, enabled) -> {}, failure -> fail(failure));
            }
        });
        var results = new SearchResultBuffer<MusicDetail>(MusicDetail::getSourceRef);
        var entries = new ArrayList<TrackEntry>();
        SearchMusicResultView.appendEntries(entries, results.append(List.of(track("qq:first"))));
        rows.resetItems(entries);
        var first = entries.getFirst();
        like.request(true);
        SearchMusicResultView.appendEntries(entries, results.append(List.of(track("qq:first"), track("qq:next"))));
        rows.syncItems(entries);
        assertSame(first, entries.getFirst());
        assertEquals(List.of(0L, 1L), entries.stream().map(TrackEntry::id).toList());
        delayed.removeFirst().run();
        assertEquals(List.of("qq:first"), writes);
        like.request(false);
        rows.resetItems(List.of());
        delayed.removeFirst().run();
        assertEquals(List.of("qq:first"), writes, "A replaced search must still retire its old binding");
    }

    @Test void showingACachedSearchReloadsOnlyTheNewAccountAndRejectsLateCapabilities() {
        var account = new AtomicReference<>(new Object());
        var ui = new ArrayDeque<Runnable>();
        var tasks = new ScopedViewTasks(Runnable::run, ui::add, account::get, new ScopedViewTasks.Prepare() {
            public <T> Supplier<T> capture(Supplier<T> request) { return request; }
        });
        var selected = new ArrayList<Integer>();
        tasks.attach();
        tasks.<List<SearchType>>load(ignored -> List.of(SearchType.ALBUM), ignored -> fail("Old result"), error -> fail(error));
        account.set(new Object());
        assertFalse(SearchView.needsAccountRefresh(tasks, false));
        assertTrue(SearchView.needsAccountRefresh(tasks, true));
        tasks.<List<SearchType>>load(ignored -> List.of(SearchType.MUSIC, SearchType.ALBUM),
                types -> selected.add(SearchView.restoredTab(types, SearchType.ALBUM)), error -> fail(error));
        assertFalse(SearchView.needsAccountRefresh(tasks, true));
        while (!ui.isEmpty()) ui.removeFirst().run();
        assertEquals(List.of(1), selected);
        assertEquals(0, SearchView.restoredTab(List.of(SearchType.MUSIC), SearchType.ALBUM));
        tasks.detach();
        account.set(new Object());
        assertFalse(SearchView.needsAccountRefresh(tasks, true));
    }

    private static MusicDetail track(String reference) {
        var track = new MusicDetail();
        track.setSourceRef(reference);
        return track;
    }
}
