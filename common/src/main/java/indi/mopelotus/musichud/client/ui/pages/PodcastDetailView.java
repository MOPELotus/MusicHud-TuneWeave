package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcast;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcastEpisode;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.layouts.ViewportListLayout;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;

import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Consumer-facing podcast details. Episode publishing and editing are deliberately absent. */
public final class PodcastDetailView extends LinearLayout implements RouterContainer.RouteAware {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final TuneWeavePodcast source;
    private final PodcastMediaHeader header;

    @Override public void onRoutePushed() { header.setRouteActive(true); }
    @Override public void onRoutePopped() { header.setRouteActive(false); }

    private final TextView status;
    private final VirtualizedListLayout<TuneWeavePodcastEpisode, EpisodeRow> episodes;
    private final Map<String, Long> rowIds = new HashMap<>();
    private long nextRowId = 1;
    private final Button subscriptionButton;
    private TuneWeavePodcast podcast;
    private List<TuneWeavePodcastEpisode> episodeList = List.of();

    public PodcastDetailView(Context context, TuneWeavePodcast source) {
        super(context);
        this.source = source;
        this.podcast = source;
        setOrientation(VERTICAL);
        subscriptionButton = PodcastMediaHeader.action(context,
                source.subscribed() ? ".button.unsubscribe" : ".button.subscribe", v -> toggleSubscription());
        header = new PodcastMediaHeader(context, ".text.programs.podcasts", PlatformIconUtils.fromReference(source.reference()),
                false, subscriptionButton, this::refresh);
        header.bind(source.name(), source.coverUrl(), metaText(source), source.description());
        addView(header, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        status = PodcastMediaHeader.status(context);
        header.content.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        episodes = new ViewportListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
            public long idOf(TuneWeavePodcastEpisode value) { return rowIds.computeIfAbsent(value.reference(), ignored -> nextRowId++); }
            public EpisodeRow createItem(ViewGroup parent) { return new EpisodeRow(); }
            public void clearItem(EpisodeRow row) { row.episode = null; row.binding = null; row.clearData(); }
            public long boundIdOf(EpisodeRow row) { return row.episode == null ? -1 : idOf(row.episode); }
            public void bindItem(EpisodeRow row, TuneWeavePodcastEpisode value) {
                row.episode = value;
                row.binding = tasks.capture();
                row.bindData(preview(value, idOf(value)));
                row.publication.setText((value.serialNumber() > 0 ? value.serialNumber() + " · " : "") + value.publishedAt());
                Tooltip.attach(row, value.description());
            }
        });
        episodes.setDefaultItemHeight(dp(64));
        header.content.addView(episodes, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    private record Content(TuneWeavePodcast podcast, List<TuneWeavePodcastEpisode> episodes) {}
    private void refresh() {
        boolean refresh = !tasks.failed();
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.loading"));
        tasks.<Content>load(progress -> {
            var loaded = tuneWeave.loadPodcastDetail(source.reference());
            var episodes = tuneWeave.loadPodcastEpisodes(loaded, refresh, values -> progress.accept(new Content(loaded, values)));
            return new Content(loaded, episodes);
        }, content -> render(content.podcast(), content.episodes()), error -> showStatus(message(error)));
    }

    private void render(TuneWeavePodcast loaded,
                        List<TuneWeavePodcastEpisode> loadedEpisodes) {
        podcast = loaded;
        episodeList = List.copyOf(loadedEpisodes);
        subscriptionButton.setText(I18n.get(MusicHud.MOD_ID
                + (loaded.subscribed() ? ".button.unsubscribe" : ".button.subscribe")));
        header.bind(loaded.name(), loaded.coverUrl(), metaText(loaded), loaded.description());
        showStatus(episodeList.isEmpty() ? I18n.get(MusicHud.MOD_ID + ".text.programs.emptyEpisodes") : "");
        episodes.updateItems(episodeList);
    }

    private MusicDetail preview(TuneWeavePodcastEpisode episode, long id) {
        String cover = episode.coverUrl().isBlank() ? podcast.coverUrl() : episode.coverUrl();
        var album = new Album(0, podcast.name(), cover, "", "", 0,
                new ObservableSequencedSet<>(), new LinkedHashSet<>(), PusherInfo.EMPTY, "");
        String creator = episode.creatorName().isBlank() ? podcast.creatorName() : episode.creatorName();
        List<Artist> artists = creator.isBlank() ? List.of() : List.of(new Artist(0, creator, "", 0, 0, "", List.of(), 0, ""));
        return MusicDetail.fromTuneWeave(id, episode.reference(), "podcast_episode", episode.name(), Math.max(0, episode.durationMillis()), album, artists);
    }

    private final class EpisodeRow extends MusicListItem {
        TuneWeavePodcastEpisode episode;
        ScopedViewTasks.Token binding;
        final TextView publication;
        EpisodeRow() {
            super(PodcastDetailView.this.getContext());
            setShowPusherInfo(false);
            setPlatformActionsEnabled(false);
            InsetBackgroundFactory.builder().cornerRadius(dp(6)).inset(dp(1))
                    .padding(new InsetBackgroundFactory.Padding(dp(4), dp(4), dp(4), dp(4)))
                    .build().applyBackgroundTo(this);
            setOnClickListener(v -> { if (current()) play(episode); });
            addActionButton("/assets/musichud_tuneweave/textures/gui/icons/ellipsis.png",
                    I18n.get(MusicHud.MOD_ID + ".button.details"),
                    v -> { if (current()) loadEpisodeDetails(episode); });
            publication = new TextView(getContext());
            publication.setTextSize(Theme.TEXT_SIZE_NORMAL);
            publication.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            publication.setSingleLine(true);
            getInfoRow().addView(publication);
        }
        private boolean current() { return episode != null && tasks.isCurrent(binding); }
    }

    private record EpisodeContent(TuneWeavePodcastEpisode episode, indi.mopelotus.musichud.beans.music.LyricInfo lyrics) {}
    private void loadEpisodeDetails(TuneWeavePodcastEpisode episode) {
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.loadingEpisode"));
        var parent = podcast;
        tasks.<EpisodeContent>read(() -> {
            var detail = tuneWeave.loadPodcastEpisodeDetail(episode.reference());
            var track = tuneWeave.podcastEpisodeTrack(parent, detail);
            return new EpisodeContent(detail, detail.hasLyrics() ? tuneWeave.loadLyrics(track) : null);
        }, result -> showEpisodeDetails(result.episode(), result.lyrics()), error -> showStatus(message(error)));
    }

    private void showEpisodeDetails(TuneWeavePodcastEpisode episode,
                                    indi.mopelotus.musichud.beans.music.LyricInfo lyrics) {
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(VERTICAL);
        TextView body = new TextView(getContext());
        body.setText(episode.description().isBlank() ? I18n.get(MusicHud.MOD_ID + ".text.programs.noDescription") : episode.description());
        body.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        body.setTextSize(Theme.TEXT_SIZE_NORMAL);
        content.addView(body, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (lyrics != null) {
            String advanced = lyrics.getWordByWordLyric().getLyric();
            String lyric = !advanced.isBlank() && !advanced.stripLeading().startsWith("{")
                    ? advanced : lyrics.getLyric().getLyric();
            if (!lyric.isBlank()) {
                TextView lyricView = new TextView(getContext());
                lyricView.setText("\n" + lyric);
                lyricView.setTextColor(Theme.NORMAL_TEXT_COLOR);
                lyricView.setTextSize(Theme.TEXT_SIZE_SMALL);
                content.addView(lyricView, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            }
        }
        var binding = tasks.capture();
        ScrollView details = new ScrollView(getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int limit = Math.max(dp(80), PodcastDetailView.this.getHeight() / 2);
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        details.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        new Modal(getContext(),
                title(episode.name()), details,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.close"), (b, modal) -> modal.dismiss()),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.play"), (b, modal) -> {
                    if (tasks.isCurrent(binding)) play(episode);
                    modal.dismiss();
                })).show();
        showStatus("");
    }

    private void play(TuneWeavePodcastEpisode episode) {
        var binding = tasks.capture();
        if (!tasks.isCurrent(binding)) return;
        try {
            MusicDetail track = tuneWeave.podcastEpisodeTrack(podcast, episode);
            if (tasks.isCurrent(binding)) QueueSubmissionFeedback.submit(this, track);
        } catch (java.util.concurrent.CancellationException changedScope) {
            // The account or its mapping cache changed while preparing this episode.
        } catch (RuntimeException error) {
            if (tasks.isCurrent(binding)) showStatus(message(error));
        }
    }

    private void toggleSubscription() {
        var target = podcast;
        if (target == null) return;
        if (tasks.mutate(tasks.capture(), () -> tuneWeave.setPodcastSubscribed(target, !target.subscribed()),
                this::refresh, error -> showStatus(message(error))))
            showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.saving"));
    }

    private TextView title(String text) {
        TextView title = new TextView(getContext());
        title.setText(text);
        return title;
    }

    private static String metaText(TuneWeavePodcast value) {
        List<String> parts = new java.util.ArrayList<>();
        if (!value.creatorName().isBlank()) parts.add(value.creatorName());
        if (!value.category().isBlank()) parts.add(value.category());
        parts.add(I18n.get(MusicHud.MOD_ID + ".text.programs.episodes")
                .replace("{}", Long.toString(value.episodeCount())));
        return String.join("  ·  ", parts);
    }

    private void showStatus(String value) { PodcastMediaHeader.status(status, value); }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }
}
