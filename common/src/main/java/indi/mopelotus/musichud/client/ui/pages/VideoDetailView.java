package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveVideo;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveVideoCreator;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveVideoPart;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;

import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** TuneWeave video detail with explicit multi-part audio playback. */
public final class VideoDetailView extends LinearLayout implements RouterContainer.RouteAware {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final MusicDetail source;
    private final LinearLayout partsLayout;
    private final Button playAllButton;
    private final PodcastMediaHeader header;

    @Override public void onRoutePushed() { header.setRouteActive(true); }
    @Override public void onRoutePopped() { header.setRouteActive(false); }

    private final TextView status;
    private TuneWeaveVideo video;
    private List<TuneWeaveVideoPart> parts = List.of();

    public VideoDetailView(Context context, MusicDetail source) {
        super(context);
        this.source = source;
        setOrientation(VERTICAL);
        playAllButton = PodcastMediaHeader.action(context, ".button.playAll", v -> {
            if (tasks.isCurrent()) playAll();
        });
        playAllButton.setEnabled(false);
        header = new PodcastMediaHeader(context, ".uniPlaylist.item.video", PlatformIconUtils.platform(source),
                true, playAllButton, this::refresh);
        header.bind(source.getName(), source.getAlbum().getThumbnailPicUrl(dp(160)), "", "");
        addView(header, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        status = PodcastMediaHeader.status(context);
        header.content.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        partsLayout = new LinearLayout(context);
        partsLayout.setOrientation(VERTICAL);
        header.content.addView(partsLayout, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    private record Content(TuneWeaveVideo video, List<TuneWeaveVideoPart> parts) {}
    private void refresh() {
        playAllButton.setEnabled(false);
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.video.loading"));
        boolean refresh = !tasks.failed();
        tasks.<Content>load(progress -> {
            var loaded = tuneWeave.loadVideoDetail(source);
            var parts = tuneWeave.loadVideoParts(source.getSourceRef(), refresh, values -> progress.accept(new Content(loaded, values)));
            return new Content(loaded, parts);
        }, content -> render(content.video(), content.parts()), error -> showStatus(message(error)));
    }

    private void render(TuneWeaveVideo loadedVideo,
                        List<TuneWeaveVideoPart> loadedParts) {
        video = loadedVideo;
        parts = loadedParts;
        String creators = loadedVideo.creators().stream()
                .map(TuneWeaveVideoCreator::name)
                .reduce((left, right) -> left + " / " + right).orElse("");
        String count = I18n.get(MusicHud.MOD_ID + ".text.video.parts").replace("{}", Integer.toString(loadedParts.size()));
        String metadata = creators.isBlank() ? count : creators + "  ·  " + count;
        String cover = loadedVideo.coverUrl().isBlank() ? source.getAlbum().getThumbnailPicUrl(dp(160)) : loadedVideo.coverUrl();
        header.bind(loadedVideo.title().isBlank() ? source.getName() : loadedVideo.title(), cover,
                metadata, loadedVideo.description());
        playAllButton.setEnabled(!parts.isEmpty());
        showStatus(parts.isEmpty() ? I18n.get(MusicHud.MOD_ID + ".text.programs.empty") : "");
        var binding = tasks.capture();
        partsLayout.removeAllViews();
        for (TuneWeaveVideoPart part : loadedParts) {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            InsetBackgroundFactory.builder().cornerRadius(dp(12)).inset(dp(1))
                    .padding(new InsetBackgroundFactory.Padding(dp(10), dp(6), dp(6), dp(6)))
                    .build().applyBackgroundTo(row);
            TextView number = new TextView(getContext());
            number.setText(Integer.toString(part.page()));
            number.setTextColor(Theme.PRIMARY_COLOR);
            row.addView(number, new LayoutParams(dp(40), WRAP_CONTENT));
            TextView partTitle = new TextView(getContext());
            partTitle.setText(part.title());
            partTitle.setTextSize(Theme.TEXT_SIZE_LARGE);
            Tooltip.attach(partTitle, part.title());
            partTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            partTitle.setMaxLines(2);
            row.addView(partTitle, new LayoutParams(0, WRAP_CONTENT, 1));
            TextView duration = new TextView(getContext());
            duration.setText(formatDuration(part.durationMillis()));
            duration.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            row.addView(duration, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            View.OnClickListener choose = v -> {
                if (tasks.isCurrent(binding)) play(part);
            };
            row.setOnClickListener(choose);
            row.addView(PodcastMediaHeader.icon(getContext(), ".button.play", "skip_forward_filled", choose),
                    new LayoutParams(dp(40), dp(40)));
            LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(0, 0, 0, dp(6));
            partsLayout.addView(row, params);
        }
    }

    private void playAll() {
        if (video == null) return;
        var binding = tasks.capture();
        for (TuneWeaveVideoPart part : parts) {
            if (!tasks.isCurrent(binding) || !play(part)) return;
        }
    }

    private boolean play(TuneWeaveVideoPart part) {
        var binding = tasks.capture();
        if (video == null || !tasks.isCurrent(binding)) return false;
        try {
            MusicDetail track = tuneWeave.videoPartTrack(video, part);
            if (!tasks.isCurrent(binding)) return false;
            QueueSubmissionFeedback.submit(this, track);
            return true;
        } catch (java.util.concurrent.CancellationException changedScope) {
            // A concurrent account/cache change rejected this click before submission.
        } catch (RuntimeException error) {
            if (tasks.isCurrent(binding)) showStatus(message(error));
        }
        return false;
    }

    private void showStatus(String value) { PodcastMediaHeader.status(status, value); }

    private static String formatDuration(int millis) {
        int seconds = Math.max(0, millis / 1000);
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }
}
