package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.ui.pages.VideoDetailView;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import lombok.Getter;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud Beta 1 track result page. Queue and video actions remain client-owned. */
public class SearchMusicResultView extends LinearLayout {
    @Getter private static SearchMusicResultView instance;
    private static final SearchResultBuffer<MusicDetail> results = new SearchResultBuffer<>(MusicDetail::getSourceRef);
    private final InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
            .cornerRadius(dp(7)).inset(dp(1))
            .padding(new InsetBackgroundFactory.Padding(dp(4), dp(4), dp(4), dp(4))).build();
    private final TrackAdapter trackAdapter = new TrackAdapter();
    private final List<TrackEntry> entries = new ArrayList<>();
    private final VirtualizedListLayout<TrackEntry, MusicListItem> list;

    public SearchMusicResultView(Context context) {
        super(context);
        instance = this;
        setOrientation(VERTICAL);
        setPadding(dp(64), 0, dp(64), 0);
        list = new VirtualizedListLayout<>(context, trackAdapter);
        list.setDefaultItemHeight(dp(MusicListItem.imageSize));
        list.setAutoUpdateWindow(true);
        list.setStaggerNewViews(true);
        addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        refresh();
    }

    public static void setResult(List<MusicDetail> values) {
        results.replace(values);
        if (instance != null) instance.refresh();
    }

    public void refresh() {
        entries.clear();
        appendEntries(entries, results.snapshot());
        trackAdapter.boundIds.clear();
        list.resetItems(entries);
        list.updateWindowFromViewport();
    }

    public static void append(List<MusicDetail> page) {
        List<MusicDetail> added = results.append(page);
        if (instance != null && !added.isEmpty()) {
            // syncItems rebinds changed references, which cancels pending likes on existing rows.
            appendEntries(instance.entries, added);
            instance.list.syncItems(instance.entries);
            instance.list.updateWindowFromViewport();
        }
    }

    static void appendEntries(List<TrackEntry> entries, List<MusicDetail> added) {
        for (MusicDetail track : added) entries.add(new TrackEntry(entries.size(), track));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        instance = this;
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        if (instance == this) instance = null;
        super.onDetachedFromWindow();
        trackAdapter.boundIds.clear();
    }

    record TrackEntry(long id, MusicDetail detail) {}

    private final class TrackAdapter implements VirtualizedListLayout.Adapter<TrackEntry, MusicListItem> {
        private final Map<MusicListItem, Long> boundIds = new IdentityHashMap<>();
        public long idOf(TrackEntry item) { return item.id(); }
        public MusicListItem createItem(ViewGroup parent) {
            MusicListItem item = new MusicListItem(parent.getContext());
            backgroundFactory.applyBackgroundTo(item);
            item.setClickable(true);
            return item;
        }
        public void clearItem(MusicListItem view) {
            boundIds.remove(view);
            view.setOnClickListener(null);
            view.clearData();
        }
        public void bindItem(MusicListItem view, TrackEntry item) {
            boundIds.put(view, item.id());
            view.bindData(item.detail());
            Object account = MusicEntityCache.captureGeneration();
            view.setOnClickListener(v -> {
                if (account != MusicEntityCache.captureGeneration()) return;
                MusicDetail track = item.detail();
                if ("video".equals(track.getSourceKind())) {
                    var router = RouterContainer.getInstance();
                    if (router != null) router.pushNavigate(new VideoDetailView(getContext(), track));
                } else QueueSubmissionFeedback.submit(v, track);
            });
        }
        public long boundIdOf(MusicListItem view) { return boundIds.getOrDefault(view, -1L); }
    }
}
