package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionCard;
import indi.mopelotus.musichud.client.ui.components.CollectionPreviewCard;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.pages.account.PersonalLibraryView;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePersonalLibrary;
import indi.mopelotus.musichud.client.ui.components.WaterfallLayout;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
import icyllis.modernui.view.View;
import java.util.ArrayList;
import lombok.Getter;
import java.util.List;

/** Ephern/MusicHud Beta 1 album results, with TuneWeave digital-album navigation. */
public class SearchAlbumResultView extends WaterfallLayout {
    @Getter private static SearchAlbumResultView instance;
    private static final SearchResultBuffer<Object> results = new SearchResultBuffer<>(item -> item instanceof Album album
            ? "album:" + album.getSourceRef() : "digital_album:" + ((TuneWeavePersonalLibrary.Entry) item).reference());
    private final StaggeredRevealQueue revealQueue = new StaggeredRevealQueue();
    private int rendered;
    public SearchAlbumResultView(Context context) {
        super(context);
        setRowMinWidth(dp(214));
        instance = this;
        refresh();
    }

    private View addItem(Object item) {
                    Context context = getContext();
                    if (item instanceof Album album) return new MusicCollectionCard(context, album, PusherInfo.EMPTY, dp(200));
                    var entry = (TuneWeavePersonalLibrary.Entry) item;
                    var card = new CollectionPreviewCard(context, entry.coverUrl(), entry.name(), "", net.minecraft.client.resources.language.I18n.get(indi.mopelotus.musichud.MusicHud.MOD_ID + ".library.digital_albums"));
                    card.setOnClickListener(view -> {
                        if (!view.isAttachedToWindow()) return;
                        var router = RouterContainer.getInstance();
                        if (router != null) router.pushNavigate(new PersonalLibraryView(context,
                                entry.platform(), TuneWeavePersonalLibrary.Kind.DIGITAL_ALBUMS, entry));
                    });
                    return card;
    }

    private void appendCards() {
        List<Object> snapshot = results.snapshot();
        List<View> cards = new ArrayList<>();
        for (; rendered < snapshot.size(); rendered++) {
            View card = addItem(snapshot.get(rendered));
            addView(card);
            cards.add(card);
        }
        revealQueue.queue(cards);
        revealQueue.flushIfShown(this);
    }

    public static void setResult(List<?> values) {
        results.replace(values == null ? null : new java.util.ArrayList<>(values)); if (instance != null) instance.refresh();
    }
    public void refresh() {
        removeAllViews();
        revealQueue.clear();
        rendered = 0;
        appendCards();
    }
    public static void append(List<?> page) {
        results.append(new java.util.ArrayList<>(page));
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
