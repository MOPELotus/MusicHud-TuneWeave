package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcast;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.pages.PodcastProgramCard;

import lombok.Getter;

import java.util.List;

/** Search result list for podcast catalogs returned by the RADIO search type. */
public final class SearchPodcastResultView extends indi.mopelotus.musichud.client.ui.layouts.VirtualizedCardGrid<TuneWeavePodcast> {
    @Getter
    private static SearchPodcastResultView instance;
    private static final SearchResultBuffer<TuneWeavePodcast> results = new SearchResultBuffer<>(TuneWeavePodcast::reference);

    public SearchPodcastResultView(Context context) {
        super(context, PodcastProgramCard.WIDTH_DP, PodcastProgramCard.HEIGHT_DP, podcast -> createCard(context, podcast));
        instance = this;
        refresh();
    }

    public static void setResult(List<TuneWeavePodcast> value) {
        results.replace(value);
        if (instance != null) instance.refresh();
    }

    public void refresh() {
        setItems(results.snapshot());
    }

    public static void append(List<TuneWeavePodcast> page) {
        results.append(page);
        if (instance != null) instance.syncItems(results.snapshot());
    }

    private static PodcastProgramCard createCard(Context context, TuneWeavePodcast podcast) {
        Object account = indi.mopelotus.musichud.client.services.music.MusicEntityCache.captureGeneration();
        PodcastProgramCard card = new PodcastProgramCard(context, podcast, null);
        card.setOnClickListener(v -> {
            if (account != indi.mopelotus.musichud.client.services.music.MusicEntityCache.captureGeneration()) return;
            RouterContainer router = RouterContainer.getInstance();
            if (router != null) router.pushNavigate(new indi.mopelotus.musichud.client.ui.pages.PodcastDetailView(context, podcast));
        });
        return card;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        instance = this;
        refresh();
    }
    @Override protected void onDetachedFromWindow() {
        if (instance == this) instance = null;
        super.onDetachedFromWindow();
    }
}
