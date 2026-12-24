package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionCard;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.ui.components.WaterfallLayout;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
import icyllis.modernui.view.View;
import java.util.ArrayList;
import lombok.Getter;
import java.util.List;

/** Ephern/MusicHud Beta 1 search page; TuneWeave owns the result snapshot. */
public class SearchPlaylistResultView extends WaterfallLayout {
    @Getter private static SearchPlaylistResultView instance;
    private static final SearchResultBuffer<Playlist> results = new SearchResultBuffer<>(Playlist::getSourceRef);
    private final StaggeredRevealQueue revealQueue = new StaggeredRevealQueue();
    private int rendered;
    public SearchPlaylistResultView(Context context) {
        super(context);
        setRowMinWidth(dp(214));
        instance = this; refresh();
    }
    public static void setResult(List<Playlist> values) {
        results.replace(values); if (instance != null) instance.refresh();
    }
    public void refresh() {
        removeAllViews();
        revealQueue.clear();
        rendered = 0;
        appendCards();
    }

    private void appendCards() {
        List<Playlist> snapshot = results.snapshot();
        List<View> cards = new ArrayList<>();
        for (; rendered < snapshot.size(); rendered++) {
            MusicCollectionCard card = new MusicCollectionCard(getContext(), snapshot.get(rendered), PusherInfo.EMPTY, dp(200));
            addView(card);
            cards.add(card);
        }
        revealQueue.queue(cards);
        revealQueue.flushIfShown(this);
    }
    public static void append(List<Playlist> page) {
        results.append(page);
        if (instance != null) instance.appendCards();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); instance = this; refresh(); }
    @Override protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE && revealQueue != null) revealQueue.flushIfShown(this);
    }
    @Override protected void onDetachedFromWindow() {
        revealQueue.clear();
        if (instance == this) instance = null;
        super.onDetachedFromWindow();
    }
}
