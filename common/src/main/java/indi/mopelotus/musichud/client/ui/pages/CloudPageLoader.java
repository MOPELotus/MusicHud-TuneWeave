package indi.mopelotus.musichud.client.ui.pages;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudLibrary;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudTrack;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/** Ephern/MusicHud 7cd9e2fb CloudDriveView pagination, scoped to the current TuneWeave account. */
final class CloudPageLoader {
    private final ScopedViewTasks view;
    // Appending a page must not invalidate existing row actions or the active lyrics popup.
    private final ScopedViewTasks more;
    private final IntFunction<TuneWeaveCloudLibrary.Page> request;
    private final Consumer<TuneWeaveCloudLibrary> render;
    private final Consumer<RuntimeException> error;
    private final LinkedHashMap<String, TuneWeaveCloudTrack> tracks = new LinkedHashMap<>();
    private boolean loading, endReached;
    private boolean deleting, resumeMore;
    private int nextOffset, loadedPages;
    private long total, used, capacity;

    CloudPageLoader(ScopedViewTasks view, ScopedViewTasks more, IntFunction<TuneWeaveCloudLibrary.Page> request,
                    Consumer<TuneWeaveCloudLibrary> render, Consumer<RuntimeException> error) {
        this.view = view;
        this.more = more;
        this.request = request;
        this.render = render;
        this.error = error;
    }

    void refresh() {
        more.attach();
        tracks.clear();
        nextOffset = loadedPages = 0;
        total = used = capacity = -1;
        loading = endReached = deleting = resumeMore = false;
        loadNext(view);
    }

    void detach() {
        more.detach();
        tracks.clear();
        deleting = resumeMore = false;
        endReached = true;
    }

    void maybeLoadMore(int scrollY, int viewportHeight, int paddingTop, int height, int threshold) {
        if (loading || endReached || !view.isCurrent() || height <= 0 || viewportHeight <= 0) return;
        if (scrollY + viewportHeight < paddingTop + height - threshold) return;
        if (deleting) resumeMore = true;
        else loadNext(more);
    }

    boolean isDeleting() {
        return deleting && view.isCurrent();
    }

    void delete(ScopedViewTasks.Token token, String reference, Runnable operation, Runnable success,
                Consumer<RuntimeException> failure) {
        if (!view.isCurrent(token) || !view.canMutate() || !tracks.containsKey(reference)) return;
        // A page requested at the old offset could arrive on either side of the server's deletion.
        // Discard it and resume from the adjusted offset once the write has settled.
        deleting = true;
        resumeMore = loading;
        if (loading) {
            more.attach();
            loading = false;
        }
        if (!view.mutate(token, operation, () -> {
            tracks.remove(reference);
            if (nextOffset > 0) nextOffset--;
            if (total > 0) total--;
            publish();
            finishDelete();
            success.run();
        }, problem -> {
            finishDelete();
            failure.accept(problem);
        })) deleting = false;
    }

    private void finishDelete() {
        deleting = false;
        if (!endReached && (resumeMore || tracks.isEmpty())) loadNext(more);
        resumeMore = false;
    }

    private void publish() {
        render.accept(new TuneWeaveCloudLibrary(List.copyOf(tracks.values()), total, used, capacity));
    }

    private void loadNext(ScopedViewTasks scope) {
        loading = true;
        int offset = nextOffset;
        scope.<TuneWeaveCloudLibrary.Page>load(ignored -> request.apply(offset), page -> {
            if (!view.isCurrent()) return;
            loading = false;
            var library = page.library();
            if (library.tracks().size() > TuneWeaveCloudLibrary.MAX_ITEMS - tracks.size()) {
                endReached = true;
                error.accept(new IllegalArgumentException("Too many cloud tracks"));
                return;
            }
            if (library.total() >= 0) total = library.total();
            if (library.storageSize() >= 0) used = library.storageSize();
            if (library.storageMaxSize() >= 0) capacity = library.storageMaxSize();
            int before = tracks.size();
            for (var track : library.tracks()) tracks.putIfAbsent(track.reference(), track);
            nextOffset = page.nextOffset();
            loadedPages++;
            endReached = page.complete() || tracks.size() == before || (total > 0 && tracks.size() >= total)
                    || loadedPages >= TuneWeaveCloudLibrary.MAX_PAGES;
            publish();
        }, failure -> {
            loading = false;
            error.accept(failure);
        });
    }
}
