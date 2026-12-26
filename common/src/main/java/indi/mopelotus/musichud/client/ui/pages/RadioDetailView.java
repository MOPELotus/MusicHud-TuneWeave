package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioStation;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;

import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Consumer-facing radio station details and its current playback queue. */
public final class RadioDetailView extends LinearLayout implements RouterContainer.RouteAware {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final PodcastMediaHeader header;

    @Override public void onRoutePushed() { header.setRouteActive(true); }
    @Override public void onRoutePopped() { header.setRouteActive(false); }

    private final TextView status;
    private final LinearLayout tracks;
    private final Button subscriptionButton;
    private TuneWeaveRadioStation station;

    public RadioDetailView(Context context, TuneWeaveRadioStation source) {
        super(context);
        this.station = source;
        setOrientation(VERTICAL);
        subscriptionButton = PodcastMediaHeader.action(context,
                source.subscribed() ? ".button.unsubscribe" : ".button.subscribe", v -> toggleSubscription());
        header = new PodcastMediaHeader(context, ".text.programs.radio", PlatformIconUtils.fromReference(source.reference()),
                false, subscriptionButton, this::refresh);
        header.bind(source.name(), source.coverUrl(), metaText(source), source.description());
        addView(header, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        status = PodcastMediaHeader.status(context);
        header.content.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        tracks = new LinearLayout(context);
        tracks.setOrientation(VERTICAL);
        header.content.addView(tracks, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    private record Content(TuneWeaveRadioStation station, List<MusicDetail> queue) {}
    private void refresh() {
        var current = station;
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.loading"));
        tasks.<Content>load(progress -> {
            var loaded = stationForRefresh(current, tuneWeave::loadRadioStationDetail);
            return new Content(loaded, tuneWeave.loadRadioPlaybackQueue(loaded));
        }, content -> render(content.station(), content.queue()), error -> showStatus(message(error)));
    }

    static TuneWeaveRadioStation stationForRefresh(TuneWeaveRadioStation current,
                                                   Function<String, TuneWeaveRadioStation> loadDetails) {
        // Styled stations have a track list but no separate station detail response.
        return current.reference().contains(":difm:") ? current : loadDetails.apply(current.reference());
    }

    private void bindStation(TuneWeaveRadioStation loaded) {
        station = loaded;
        subscriptionButton.setText(I18n.get(MusicHud.MOD_ID
                + (loaded.subscribed() ? ".button.unsubscribe" : ".button.subscribe")));
    }

    private void render(TuneWeaveRadioStation loaded, List<MusicDetail> queue) {
        bindStation(loaded);
        header.bind(loaded.name(), loaded.coverUrl(), metaText(loaded), loaded.description());
        showStatus("");
        tracks.removeAllViews();
        if (queue.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText(I18n.get(MusicHud.MOD_ID + ".text.programs.emptyTracks"));
            empty.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            tracks.addView(empty, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            return;
        }
        var binding = tasks.capture();
        for (MusicDetail track : queue) {
            var row = MusicListFactory.createItem(tracks, view -> !tasks.isCurrent(binding));
            row.bindData(track);
            tracks.addView(row, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
    }

    private void toggleSubscription() {
        if (toggleSubscription(tasks, station, tuneWeave::setRadioStationSubscribed, saved -> {
            bindStation(saved);
            refresh();
        }, error -> showStatus(message(error))))
            showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.saving"));
    }

    static boolean toggleSubscription(ScopedViewTasks tasks, TuneWeaveRadioStation target,
                                      BiConsumer<TuneWeaveRadioStation, Boolean> save,
                                      Consumer<TuneWeaveRadioStation> saved, Consumer<RuntimeException> error) {
        boolean subscribed = !target.subscribed();
        return tasks.mutate(tasks.capture(), () -> save.accept(target, subscribed),
                () -> saved.accept(new TuneWeaveRadioStation(target.reference(), target.name(), target.description(),
                        target.coverUrl(), target.category(), target.region(), target.currentProgram(), subscribed)), error);
    }

    private static String metaText(TuneWeaveRadioStation value) {
        StringBuilder text = new StringBuilder();
        if (!value.category().isBlank()) text.append(value.category());
        if (!value.region().isBlank()) {
            if (!text.isEmpty()) text.append("  ·  ");
            text.append(value.region());
        }
        if (!value.currentProgram().isBlank()) {
            if (!text.isEmpty()) text.append("  ·  ");
            text.append(value.currentProgram());
        }
        return text.toString();
    }

    private void showStatus(String value) { PodcastMediaHeader.status(status, value); }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }
}
