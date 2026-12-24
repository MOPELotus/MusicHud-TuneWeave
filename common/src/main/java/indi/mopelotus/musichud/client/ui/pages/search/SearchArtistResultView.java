package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.client.ui.components.ArtistCard;
import indi.mopelotus.musichud.client.ui.components.FlexWrapLayout;
import icyllis.modernui.view.View;
import java.util.ArrayList;
import lombok.Getter;
import java.util.List;

/** Ephern/MusicHud Beta 1 artist results, shared by every capable TuneWeave platform. */
public class SearchArtistResultView extends FlexWrapLayout {
    @Getter private static SearchArtistResultView instance;
    private static final SearchResultBuffer<Artist> results = new SearchResultBuffer<>(Artist::getSourceRef);
    private final List<View> pendingRevealCards = new ArrayList<>();
    private int rendered;
    public SearchArtistResultView(Context context) {
        super(context);
        instance = this; refresh();
    }
    public static void setResult(List<Artist> values) {
        results.replace(values); if (instance != null) instance.refresh();
    }
    public void refresh() {
        removeAllViews();
        pendingRevealCards.clear();
        rendered = 0;
        appendCards();
    }

    private void appendCards() {
        List<Artist> snapshot = results.snapshot();
        for (; rendered < snapshot.size(); rendered++) {
            ArtistCard card = artistCard(getContext(), snapshot.get(rendered));
            addView(card);
            pendingRevealCards.add(card);
        }
        revealCardsIfShown();
    }

    private void revealCardsIfShown() {
        if (pendingRevealCards.isEmpty() || !isShown()) return;
        staggerReveal(pendingRevealCards);
        pendingRevealCards.clear();
    }
    public static void append(List<Artist> page) {
        results.append(page);
        if (instance != null) instance.appendCards();
    }
    private static ArtistCard artistCard(Context context, Artist item) {
        var card = new ArtistCard(context); card.bindData(item); return card;
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); instance = this; refresh(); }
    @Override protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE && pendingRevealCards != null) revealCardsIfShown();
    }
    @Override protected void onDetachedFromWindow() { if (instance == this) instance = null; super.onDetachedFromWindow(); }
}
