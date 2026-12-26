package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.text.SpannableStringBuilder;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.method.LinkMovementMethod;
import icyllis.modernui.text.style.ClickableSpan;
import icyllis.modernui.text.style.ForegroundColorSpan;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import lombok.Getter;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.NotNull;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Player header that morphs between the expanded layout (cover above the text) and the compact
 * one (cover beside three lines). Three independent fractions drive the cover size, the text x
 * and the text y, so the caller can give each axis its own spring and keep the path a single
 * continuous curve.
 */
@Getter
public class MusicInfoCard extends ViewGroup {
    private static final DateTimeFormatter TIME_WITH_HOUR = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter TIME_WITHOUT_HOUR = DateTimeFormatter.ofPattern("mm:ss");
    private MusicDetail boundMusic;
    private final icyllis.modernui.widget.ImageView platformIcon;
    private static final int COMPACT_COVER_DP = 58;
    private static final int COMPACT_GAP_DP = 8;
    private static final int PROGRESS_TOP_GAP_DP = 4;
    private static final int PROGRESS_HEIGHT_DP = 4;
    private static final int TIMES_TOP_GAP_DP = 6;
    private static final int TIMES_HEIGHT_DP = 24;
    private final UrlImageView albumImage;
    private final LinearLayout musicInfo;
    private final MarqueeTextView titleText;
    private final MarqueeTextView artistsText;
    private final MarqueeTextView albumText;
    private final LinearProgressBar progressBar;
    private final LinearLayout progressTexts;
    private final TextView playedTimeText;
    private final TextView totalTimeText;
    private final LayoutTransition layoutTransition;
    private final AudioQualityWidget audioQualityWidget;
    private float coverFraction;
    private float xFraction;
    private float yFraction;
    private boolean contentTransitionsEnabled = true;

    // Geometry resolved by onMeasure and reused by onLayout.
    private int laidOutCoverSize;
    private int laidOutInfoX;
    private int laidOutInfoY;
    private int laidOutInfoWidth;
    private int laidOutInfoHeight;
    private int laidOutProgressTop;
    private int laidOutTimesTop;

    public MusicInfoCard(Context context) {
        super(context);

        musicInfo = new LinearLayout(context);
        musicInfo.setOrientation(LinearLayout.VERTICAL);

        titleText = new MarqueeTextView(context);
        titleText.setTextSize(Theme.TEXT_SIZE_LARGE);
        titleText.setTextColor(Theme.NORMAL_TEXT_COLOR);
        titleText.setTextStyle(TextPaint.BOLD);
        titleText.setText(I18n.get(MusicHud.MOD_ID + ".text.idle"));
        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        platformIcon = new icyllis.modernui.widget.ImageView(context);
        platformIcon.setVisibility(GONE);
        var iconParams = new LinearLayout.LayoutParams(dp(16), dp(16));
        iconParams.setMargins(0, 0, dp(6), 0);
        titleRow.addView(platformIcon, iconParams);
        titleRow.addView(titleText, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        musicInfo.addView(titleRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        artistsText = new MarqueeTextView(context);
        artistsText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        artistsText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        artistsText.setGravity(Gravity.CENTER_VERTICAL);
        artistsText.setMinimumHeight(artistsText.dp(16));
        artistsText.setMovementMethod(LinkMovementMethod.getInstance());
        musicInfo.addView(artistsText);

        albumText = new MarqueeTextView(context);
        albumText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        albumText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        albumText.setMovementMethod(LinkMovementMethod.getInstance());
        albumText.setVisibility(View.GONE);
        musicInfo.addView(albumText);

        progressBar = new LinearProgressBar(context, Theme.mediaProgressStyle());
        progressBar.setProgressFraction(0f);
        progressBar.setVisibility(View.GONE);

        progressTexts = new LinearLayout(context);
        progressTexts.setOrientation(LinearLayout.HORIZONTAL);
        progressTexts.setGravity(Gravity.CENTER_VERTICAL);
        progressTexts.setLayoutTransition(StagedLayoutTransition.standard());

        playedTimeText = new TextView(context);
        playedTimeText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        playedTimeText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        progressTexts.addView(playedTimeText, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0));

        progressTexts.addView(new View(context), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));

        audioQualityWidget = new AudioQualityWidget(context);
        LinearLayout.LayoutParams qualityParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        qualityParams.gravity = Gravity.CENTER_VERTICAL;
        progressTexts.addView(audioQualityWidget, qualityParams);

        progressTexts.addView(new View(context), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));

        totalTimeText = new TextView(context);
        totalTimeText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        totalTimeText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        progressTexts.addView(totalTimeText, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0));

        albumImage = new UrlImageView(context);
        albumImage.loadUrl(ImageUtils.coverPlaceholder());
        albumImage.setCornerRadius(dp(4));

        // The cover is added last so it is drawn above the text while the two overlap during the
        // morph; the text then appears to slide out from under the shrinking artwork.
        addView(musicInfo);
        addView(progressBar);
        addView(progressTexts);
        addView(albumImage);

        layoutTransition = StagedLayoutTransition.standard();
        musicInfo.setLayoutTransition(layoutTransition);
    }

    /**
     * @param coverFraction 0 expanded cover, 1 compact cover
     * @param xFraction     0 text at the left edge, 1 shifted beside the compact cover
     * @param yFraction     0 text below the cover, 1 text aligned with the compact cover
     */
    public void setMorph(float coverFraction, float xFraction, float yFraction) {
        float cover = Math.clamp(coverFraction, 0f, 1f);
        float x = Math.clamp(xFraction, 0f, 1f);
        float y = Math.clamp(yFraction, 0f, 1f);
        if (Math.abs(this.coverFraction - cover) < 1e-5f
                && Math.abs(this.xFraction - x) < 1e-5f
                && Math.abs(this.yFraction - y) < 1e-5f) {
            return;
        }
        this.coverFraction = cover;
        this.xFraction = x;
        this.yFraction = y;
        requestLayout();
    }

    /** Per-frame morphs must not fight the child layout transitions. */
    public void setContentTransitionsEnabled(boolean enabled) {
        if (contentTransitionsEnabled == enabled) {
            return;
        }
        contentTransitionsEnabled = enabled;
        musicInfo.setLayoutTransition(enabled ? layoutTransition : null);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int width = widthMode == MeasureSpec.UNSPECIFIED
                ? Math.max(getSuggestedMinimumWidth(), getWidth())
                : MeasureSpec.getSize(widthMeasureSpec);
        int contentWidth = Math.max(0, width - getPaddingLeft() - getPaddingRight());

        int gap = dp(COMPACT_GAP_DP);
        int compactCover = Math.min(dp(COMPACT_COVER_DP), contentWidth);

        int coverSize = Math.round(contentWidth + (compactCover - contentWidth) * coverFraction);
        int infoX = Math.round((compactCover + gap) * xFraction);
        int infoWidth = Math.max(1, contentWidth - infoX);

        measureChildWidth(musicInfo, infoWidth);
        int infoHeight = musicInfo.getMeasuredHeight();
        int compactInfoY = Math.max(0, (compactCover - infoHeight) / 2);
        int expandedInfoY = contentWidth + gap;
        int infoY = Math.round(expandedInfoY + (compactInfoY - expandedInfoY) * yFraction);
        int headerHeight = Math.max(coverSize, infoY + infoHeight);

        int progressTop = headerHeight + dp(PROGRESS_TOP_GAP_DP);
        int progressHeight = dp(PROGRESS_HEIGHT_DP);
        int timesTop = progressTop + progressHeight + dp(TIMES_TOP_GAP_DP);
        int timesHeight = dp(TIMES_HEIGHT_DP);

        laidOutCoverSize = coverSize;
        laidOutInfoX = infoX;
        laidOutInfoY = infoY;
        laidOutInfoWidth = infoWidth;
        laidOutInfoHeight = infoHeight;
        laidOutProgressTop = progressTop;
        laidOutTimesTop = timesTop;

        measureExact(albumImage, coverSize, coverSize);
        measureExact(progressBar, contentWidth, progressHeight);
        measureExact(progressTexts, contentWidth, timesHeight);

        int totalHeight = getPaddingTop() + timesTop + timesHeight + getPaddingBottom();
        setMeasuredDimension(width, resolveSize(Math.max(totalHeight, getSuggestedMinimumHeight()), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int contentLeft = getPaddingLeft();
        int contentTop = getPaddingTop();
        albumImage.layout(contentLeft, contentTop,
                contentLeft + laidOutCoverSize, contentTop + laidOutCoverSize);
        musicInfo.layout(contentLeft + laidOutInfoX, contentTop + laidOutInfoY,
                contentLeft + laidOutInfoX + laidOutInfoWidth, contentTop + laidOutInfoY + laidOutInfoHeight);
        progressBar.layout(contentLeft, contentTop + laidOutProgressTop,
                contentLeft + progressBar.getMeasuredWidth(), contentTop + laidOutProgressTop + progressBar.getMeasuredHeight());
        progressTexts.layout(contentLeft, contentTop + laidOutTimesTop,
                contentLeft + progressTexts.getMeasuredWidth(), contentTop + laidOutTimesTop + progressTexts.getMeasuredHeight());
    }

    private void measureChildWidth(View child, int width) {
        if (child.getVisibility() == GONE) {
            return;
        }
        child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    private static void measureExact(View child, int width, int height) {
        if (child.getVisibility() == GONE) {
            return;
        }
        child.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY));
    }

    /**
     * Resets this card to an empty state without playing its own child transitions, so a
     * recycled (off-screen) card never leaks stale content into its next slide-in.
     */
    public void clear() {
        boundMusic = null;
        platformIcon.setVisibility(GONE);
        platformIcon.setImageDrawable(null);
        audioQualityWidget.clear();
        musicInfo.setLayoutTransition(null);
        try {
            albumImage.clear();
            titleText.setText("");
            artistsText.setText("");
            albumText.setText("");
            albumText.setVisibility(View.GONE);
            progressBar.setIndeterminate(false);
            progressBar.setProgressFraction(0f);
            progressBar.setVisibility(View.GONE);
            playedTimeText.setText("");
            totalTimeText.setText("");
        } finally {
            if (contentTransitionsEnabled) {
                musicInfo.setLayoutTransition(layoutTransition);
            }
        }
    }

    public void bind(MusicDetail musicDetail, int imageSize) {
        if (musicDetail == null || musicDetail.equals(MusicDetail.NONE)) {
            clear();
            albumImage.loadUrl(ImageUtils.coverPlaceholder());
            titleText.setText(I18n.get(MusicHud.MOD_ID + ".text.idle"));
            titleText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        } else {
            boundMusic = musicDetail;
            audioQualityWidget.bind(musicDetail.getId());
            titleText.setTextColor(Theme.NORMAL_TEXT_COLOR);
            Album album = musicDetail.getAlbum();
            albumImage.loadUrl(album.getPicUrl(), imageSize, imageSize);
            titleText.setText(musicDetail.getName());
            var platform = indi.mopelotus.musichud.client.utils.image.PlatformIconUtils.platform(musicDetail);
            var platformImage = platform == null ? null : indi.mopelotus.musichud.client.utils.image.PlatformIconUtils.image(platform, dp(16));
            platformIcon.setImageDrawable(platformImage == null ? null : new indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable(
                    getContext().getResources(), platformImage, dp(16), dp(16)));
            platformIcon.setVisibility(platformImage == null ? GONE : VISIBLE);
            Context context = getContext();
            SpannableStringBuilder artistsBuilder = new SpannableStringBuilder();
            for (Artist artist : musicDetail.getArtists()) {
                if (!artistsBuilder.isEmpty()) {
                    artistsBuilder.append(" / ");
                }
                int start = artistsBuilder.length();
                artistsBuilder.append(artist.getName());
                int end = artistsBuilder.length();
                if (canNavigate(musicDetail) && !artist.getSourceRef().isBlank()) {
                    artistsBuilder.setSpan(new ClickableSpan() {
                        @Override
                        public void onClick(@NotNull View widget) {
                            RouterContainer routerContainer = RouterContainer.getInstance();
                            if (routerContainer != null) {
                                routerContainer.pushNavigate(
                                        new ArtistDetailView(context, artist)
                                );
                            }
                        }

                        @Override
                        public void updateDrawState(@NotNull TextPaint ds) {
                            ds.setColor(Theme.SECONDARY_TEXT_COLOR);
                            ds.setUnderline(false);
                        }
                    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else {
                    artistsBuilder.setSpan(new ForegroundColorSpan(Theme.TERTIARY_TEXT_COLOR),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            artistsText.setText(artistsBuilder);

            String albumName = album.getName() == null ? "" : album.getName();
            SpannableStringBuilder albumBuilder = new SpannableStringBuilder(albumName);
            if (!albumName.isEmpty() && canNavigate(musicDetail) && !album.getSourceRef().isBlank()) {
                albumBuilder.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NotNull View widget) {
                        RouterContainer routerContainer = RouterContainer.getInstance();
                        if (routerContainer != null) {
                            routerContainer.pushNavigate(
                                    new MusicCollectionDetailView(context, album)
                            );
                        }
                    }

                    @Override
                    public void updateDrawState(@NotNull TextPaint ds) {
                        ds.setColor(Theme.SECONDARY_TEXT_COLOR);
                        ds.setUnderline(false);
                    }
                }, 0, albumBuilder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            albumText.setText(albumBuilder);
            albumText.setVisibility(albumName.isEmpty() ? View.GONE : View.VISIBLE);

            updateProgress(NowPlayingInfo.getInstance().snapshot(), true);
            progressBar.setVisibility(View.VISIBLE);
        }
    }

    /** Updates only this card's track; binding initializes both texts before it becomes visible. */
    public void updateProgress(NowPlayingInfo.PlaybackSnapshot snapshot, boolean refreshText) {
        MusicDetail detail = boundMusic;
        if (detail == null || detail.equals(MusicDetail.NONE)) return;
        boolean current = detail.equals(snapshot.musicDetail());
        long duration = current && snapshot.duration() != null ? Math.max(0, snapshot.duration().toMillis())
                : Math.max(0, detail.getDurationMillis());
        long elapsed = current ? snapshot.playedAt(java.time.ZonedDateTime.now()).toMillis() : 0;
        float progress = duration == 0 ? 0 : Math.min(1f, (float) elapsed / duration);
        progressBar.setProgressFraction(progress);
        if (refreshText) {
            playedTimeText.setText(formatTime(elapsed, duration));
            totalTimeText.setText(formatTime(duration, duration));
        }
    }

    static String formatTime(long millis, long durationMillis) {
        long seconds = millis / 1000;
        // Keep both labels at the same precision throughout a long track, including its first hour.
        DateTimeFormatter formatter = durationMillis >= 3_600_000 ? TIME_WITH_HOUR : TIME_WITHOUT_HOUR;
        if (seconds >= 86_400) {
            // LocalTime wraps at midnight for long recordings.
            return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return formatter.format(LocalTime.MIDNIGHT.plusSeconds(seconds));
    }

    private static boolean isPodcastOrRadio(MusicDetail music) {
        return "podcast_episode".equals(music.getSourceKind()) || "radio_station".equals(music.getSourceKind());
    }

    private static boolean canNavigate(MusicDetail music) {
        return !"video".equals(music.getSourceKind()) && !isPodcastOrRadio(music);
    }
}
