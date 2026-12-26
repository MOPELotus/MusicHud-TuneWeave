package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Choreographer;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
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
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import net.minecraft.sounds.SoundSource;
import net.minecraft.client.Minecraft;
import indi.mopelotus.musichud.client.ui.FrameProgressUpdater;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveVideo;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveVideoCreator;
import org.apache.logging.log4j.Logger;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.*;
import indi.mopelotus.musichud.client.ui.components.FlexWrapLayout;
import indi.mopelotus.musichud.client.ui.components.ArtistDetailView;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionDetailView;
import indi.mopelotus.musichud.client.ui.shadow.BlurShadowDrawable;
import indi.mopelotus.musichud.client.ui.shadow.BlurShadowSpec;
import indi.mopelotus.musichud.client.utils.ui.LayoutTransitionReflow;
import indi.mopelotus.musichud.client.utils.ui.SpringInterpolator;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Home page body: the player information column on the left and the large lyric column on the
 * right. {@link #infoColumn} and {@link #staggeredLyricScrollView} are direct children so the
 * layout transition can animate the visible column itself when the lyric column disappears.
 */
public class HomeView extends ViewGroup {
    private static final DateTimeFormatter TIME_WITH_HOUR = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter TIME_WITHOUT_HOUR = DateTimeFormatter.ofPattern("mm:ss");

    private static final int INFO_MAX_WIDTH_DP = 520;
    private static final int INFO_MIN_WIDTH_DP = 240;
    private static final int INFO_SAFE_LEFT_DP = 16;
    private static final int INFO_SAFE_RIGHT_DP = 16;
    /** Keeps the info column clear of the floating navigator bar. */
    private static final int INFO_SAFE_TOP_DP = 64;
    private static final int INFO_SAFE_BOTTOM_DP = 16;
    private static final int INFO_LYRICS_GAP_DP = 32;
    private static final int LYRICS_RIGHT_DP = 32;
    private static final int LYRICS_TOP_DP = 64;
    private static final int LYRICS_BOTTOM_DP = 64;
    private static final int INFO_COVER_GAP_DP = 28;
    /** Width and height are coupled through the content height; a few passes settle it. */
    private static final int INFO_FIT_PASSES = 4;
    /** The action row moves onto its own line above this share of the available width. */
    private static final float BUTTONS_WRAP_RATIO = 0.5f;
    private static final float COVER_MIN_SCALE = 0.8f;
    private static final int COVER_SCALE_DURATION_MS = 350;
    private static final int LAYOUT_TRANSITION_DURATION = 350;
    private static final SpringInterpolator LAYOUT_TRANSITION_INTERPOLATOR =
            new SpringInterpolator((float) LAYOUT_TRANSITION_DURATION / 1000, 1);
    private static final SpringInterpolator COVER_SCALE_INTERPOLATOR =
            new SpringInterpolator((float) COVER_SCALE_DURATION_MS / 1000, 1);

    private final ClientConfig clientConfig = ClientConfig.getInstance();
    private final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private static final Logger LOGGER = MusicHud.getLogger(HomeView.class);
    private static final ActiveViewReference<HomeView> ACTIVE_INSTANCE = new ActiveViewReference<>();
    private Unregister playbackStateRegister;
    private NowPlayingInfo.PlaybackSnapshot renderedSnapshot;
    private final Consumer<NowPlayingInfo.PlaybackSnapshot> playbackStateListener = snapshot ->
            postHome(() -> {
                if (ACTIVE_INSTANCE.isCurrent(this) && NowPlayingInfo.getInstance().snapshot() == snapshot) {
                    applyPlaybackSnapshot(snapshot);
                }
            });
    private LinearLayout videoPreview;
    private UrlImageView videoPreviewImage;
    private TextView videoPreviewTitle;
    private TextView videoPreviewMeta;
    private TextView videoPreviewDescription;
    private volatile String videoPreviewKey = "";
    private long videoPreviewRequestGeneration;
    public static HomeView getInstance() {
        return ACTIVE_INSTANCE.get();
    }

    private final indi.mopelotus.musichud.client.ui.CallbackGeneration callbackGeneration = new indi.mopelotus.musichud.client.ui.CallbackGeneration();
    private volatile long notificationGeneration;
    private void postHome(Runnable action) {
        long ticket = notificationGeneration;
        callbackGeneration.post(MuiModApi::postToUiThread, ticket, () -> {
            if (ACTIVE_INSTANCE.isCurrent(this)) action.run();
        });
    }


    @Getter
    private StaggeredLyricScrollView staggeredLyricScrollView;

    private View notificationView;
    private InfoColumn infoColumn;
    private UrlImageView albumImage;
    private FrameLayout coverContainer;
    private BlurShadowDrawable coverShadow;
    private MusicPlatformIcon platformIcon;
    private MarqueeTextView name;
    private MarqueeTextView artistsAndAlbum;
    private LinearProgressBar progressBar;
    private TextView played;
    private TextView total;
    private AudioQualityWidget audioQualityWidget;
    private MediaControlBar mediaControlBar;

    private final FrameProgressUpdater progressUpdater = new FrameProgressUpdater(
            frame -> Choreographer.getInstance().postFrameCallback((choreographer, nanos) -> frame.run()),
            () -> System.nanoTime() / 1_000_000);
    private AnimatorSet coverScaleAnimator;
    private boolean audioListenerRegistered;
    private final Consumer<StreamAudioPlayer.Status> statusListener =
            status -> postHome(() -> {
                applyAudioStatus(StreamAudioPlayer.getInstance().getStatus());
                updateCoverScale(true);
            });

    private int laidOutInfoX;
    private int laidOutInfoY;
    private int laidOutInfoWidth;
    private int laidOutInfoHeight;
    private int laidOutLyricsX;
    private int laidOutLyricsWidth;

    public HomeView(Context context) {
        super(context);
        refresh();
    }

    public void refresh() {
        notificationGeneration = callbackGeneration.next();
        videoPreviewKey = "";
        videoPreviewRequestGeneration++;
        progressUpdater.stop();
        cancelCoverScaleAnimator();
        // Drop the old transition before rebuilding, otherwise removed children stay in the
        // disappearing set and the fresh layout is dropped while isChangingLayout() is true.
        setLayoutTransition(null);
        clearDisappearingChildren();
        removeAllViews();
        clearBoundViews();

        Context context = getContext();
        boolean enabled = clientConfig.getEnable();
        if (MusicHud.getConnectStatus() != MusicHud.ConnectStatus.CONNECTED
                && !clientConfig.getEnableIsolatedMode() || !enabled) {
            notificationView = Theme.getNotificationTextView(context, enabled);
            addView(notificationView, new ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            return;
        }

        buildInfoColumn(context);
        staggeredLyricScrollView = new StaggeredLyricScrollView(context);
        staggeredLyricScrollView.setLyricFollowRatio(0.3f);
        staggeredLyricScrollView.setManualScrollFadeOffset(dp(56));
        addView(staggeredLyricScrollView, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        buildVideoPreview(context);

        LayoutTransition layoutTransition = new LayoutTransition();
        LayoutTransitionReflow.attach(layoutTransition);
        layoutTransition.setAnimateParentHierarchy(false);
        layoutTransition.setInterpolator(LayoutTransition.CHANGING, LAYOUT_TRANSITION_INTERPOLATOR);
        layoutTransition.setInterpolator(LayoutTransition.APPEARING, LAYOUT_TRANSITION_INTERPOLATOR);
        layoutTransition.setInterpolator(LayoutTransition.DISAPPEARING, LAYOUT_TRANSITION_INTERPOLATOR);
        layoutTransition.setInterpolator(LayoutTransition.CHANGE_APPEARING, LAYOUT_TRANSITION_INTERPOLATOR);
        layoutTransition.setInterpolator(LayoutTransition.CHANGE_DISAPPEARING, LAYOUT_TRANSITION_INTERPOLATOR);
        layoutTransition.setDuration(LAYOUT_TRANSITION_DURATION);
        // Start the reflow together with the lyric fade instead of waiting a whole default cycle.
        layoutTransition.setStartDelay(LayoutTransition.CHANGE_DISAPPEARING, 0);
        layoutTransition.setStartDelay(LayoutTransition.APPEARING, 0);
        // Attached only after the initial children exist so building the page does not animate.
        setLayoutTransition(layoutTransition);

        if (isAttachedToWindow()) applyPlaybackSnapshot(nowPlayingInfo.snapshot());
    }

    private void clearBoundViews() {
        renderedSnapshot = null;
        videoPreview = null;
        videoPreviewImage = null;
        videoPreviewTitle = null;
        videoPreviewMeta = null;
        videoPreviewDescription = null;
        notificationView = null;
        infoColumn = null;
        albumImage = null;
        coverContainer = null;
        if (coverShadow != null) {
            setBackground(null);
            coverShadow.close();
            coverShadow = null;
        }
        platformIcon = null;
        name = null;
        artistsAndAlbum = null;
        progressBar = null;
        played = null;
        total = null;
        if (audioQualityWidget != null) {
            audioQualityWidget.clear();
            audioQualityWidget = null;
        }
        mediaControlBar = null;
        staggeredLyricScrollView = null;
    }

    private void buildInfoColumn(Context context) {
        LinearLayout infoView = new LinearLayout(context);
        infoView.setOrientation(LinearLayout.VERTICAL);

        FlexWrapLayout row1 = new FlexWrapLayout(context);
        row1.setLineGravity(Gravity.CENTER_VERTICAL);
        infoView.addView(row1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        row1.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        {
            name = new MarqueeTextView(context);
            name.setTextSize(Theme.TEXT_SIZE_LARGE);
            name.setTextColor(Theme.NORMAL_TEXT_COLOR);
            name.setTextStyle(TextPaint.BOLD);
            platformIcon = MusicPlatformIcon.wrapTitle(texts, name,
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT), 16);
        }
        {
            artistsAndAlbum = new MarqueeTextView(context);
            artistsAndAlbum.setTextSize(Theme.TEXT_SIZE_LARGE);
            artistsAndAlbum.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            artistsAndAlbum.setMovementMethod(LinkMovementMethod.getInstance());
            texts.addView(artistsAndAlbum, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        mediaControlBar = new MediaControlBar(context);
        row1.addView(mediaControlBar, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        row1.setWrapThresholdRatio(mediaControlBar, BUTTONS_WRAP_RATIO);

        progressBar = new LinearProgressBar(context, Theme.mediaProgressStyle());
        progressBar.setProgressFraction(0f);
        progressBar.setVisibility(GONE);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(MATCH_PARENT, dp(6));
        progressParams.setMargins(0, dp(12), 0, 0);
        infoView.addView(progressBar, progressParams);

        LinearLayout progressTexts = new LinearLayout(context);
        progressTexts.setOrientation(LinearLayout.HORIZONTAL);
        progressTexts.setLayoutTransition(StagedLayoutTransition.standard());
        infoView.addView(progressTexts, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        {
            played = new TextView(context);
            played.setTextSize(Theme.TEXT_SIZE_NORMAL);
            played.setTextColor(Theme.TERTIARY_TEXT_COLOR);
            LinearLayout.LayoutParams playedParams =
                    new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            playedParams.setMargins(0, dp(8), 0, dp(4));
            progressTexts.addView(played, playedParams);
        }
        progressTexts.addView(new View(context), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        {
            audioQualityWidget = new AudioQualityWidget(context);
            LinearLayout.LayoutParams qualityParams =
                    new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            qualityParams.gravity = Gravity.CENTER_VERTICAL;
            qualityParams.setMargins(0, dp(2), 0, 0);
            progressTexts.addView(audioQualityWidget, qualityParams);
        }
        progressTexts.addView(new View(context), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        {
            total = new TextView(context);
            total.setTextSize(Theme.TEXT_SIZE_NORMAL);
            total.setTextColor(Theme.TERTIARY_TEXT_COLOR);
            LinearLayout.LayoutParams totalParams =
                    new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            totalParams.setMargins(0, dp(8), 0, dp(4));
            progressTexts.addView(total, totalParams);
        }

        LinearLayout controlBar = new LinearLayout(context);
        controlBar.setOrientation(LinearLayout.HORIZONTAL);
        controlBar.setGravity(Gravity.CENTER);
        infoView.addView(controlBar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(48)));

        albumImage = new UrlImageView(context);
        albumImage.setCornerRadius(dp(8));
        albumImage.loadUrl(ImageUtils.coverPlaceholder());

        coverContainer = new FrameLayout(context);
        coverContainer.addView(albumImage, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        coverShadow = new BlurShadowDrawable(new BlurShadowSpec(
                new BlurShadowSpec.Shape.RoundedRect(8f),
                32f, 0f, 8f, 0x70000000, 1f,
                BlurShadowSpec.CacheMode.STATIC), coverContainer);
        setBackground(coverShadow);

        infoColumn = new InfoColumn(context, coverContainer, infoView);
        addView(infoColumn, new ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int contentWidth = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int contentHeight = Math.max(0, height - getPaddingTop() - getPaddingBottom());

        if (notificationView != null) {
            notificationView.measure(
                    MeasureSpec.makeMeasureSpec(contentWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.AT_MOST));
        } else if (infoColumn != null) {
            View companion = companionColumn();
            boolean lyricsVisible = companion != null;
            int split = Math.min(contentWidth,
                    lyricsVisible ? Math.max(dp(INFO_MIN_WIDTH_DP), contentWidth / 2) : contentWidth);

            int slotLeft = getPaddingLeft() + dp(INFO_SAFE_LEFT_DP);
            int slotRight = getPaddingLeft() + split
                    - (lyricsVisible ? dp(INFO_LYRICS_GAP_DP) : dp(INFO_SAFE_RIGHT_DP));
            int slotWidth = Math.max(0, slotRight - slotLeft);
            int infoWidth = Math.min(slotWidth, dp(INFO_MAX_WIDTH_DP));

            int availableInfoHeight = Math.max(0,
                    contentHeight - dp(INFO_SAFE_TOP_DP) - dp(INFO_SAFE_BOTTOM_DP));
            infoColumn.measure(
                    MeasureSpec.makeMeasureSpec(infoWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(availableInfoHeight, MeasureSpec.AT_MOST));
            laidOutInfoWidth = infoColumn.getMeasuredWidth();
            laidOutInfoHeight = infoColumn.getMeasuredHeight();
            laidOutInfoX = slotLeft + Math.max(0, (slotWidth - laidOutInfoWidth) / 2);
            laidOutInfoY = getPaddingTop() + dp(INFO_SAFE_TOP_DP)
                    + Math.max(0, (availableInfoHeight - laidOutInfoHeight) / 2);

            laidOutLyricsX = getPaddingLeft() + split;
            laidOutLyricsWidth = Math.max(0, contentWidth - split - dp(LYRICS_RIGHT_DP));
            if (lyricsVisible) {
                int lyricsHeight = Math.max(0,
                        contentHeight - dp(LYRICS_TOP_DP) - dp(LYRICS_BOTTOM_DP));
                companion.measure(
                        MeasureSpec.makeMeasureSpec(laidOutLyricsWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(lyricsHeight, MeasureSpec.EXACTLY));
            }
        }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (notificationView != null) {
            int width = getWidth() - getPaddingLeft() - getPaddingRight();
            int height = getHeight() - getPaddingTop() - getPaddingBottom();
            int childWidth = notificationView.getMeasuredWidth();
            int childHeight = notificationView.getMeasuredHeight();
            int x = getPaddingLeft() + Math.max(0, (width - childWidth) / 2);
            int y = getPaddingTop() + Math.max(0, (height - childHeight) / 2);
            notificationView.layout(x, y, x + childWidth, y + childHeight);
            return;
        }
        if (infoColumn != null) {
            infoColumn.layout(laidOutInfoX, laidOutInfoY,
                    laidOutInfoX + laidOutInfoWidth, laidOutInfoY + laidOutInfoHeight);
        }
        View companion = companionColumn();
        if (companion != null) {
            int lyricsTop = getPaddingTop() + dp(LYRICS_TOP_DP);
            int lyricsBottom = Math.max(lyricsTop,
                    getHeight() - getPaddingBottom() - dp(LYRICS_BOTTOM_DP));
            companion.layout(laidOutLyricsX, lyricsTop,
                    laidOutLyricsX + laidOutLyricsWidth, lyricsBottom);
        }
    }

    private View companionColumn() {
        if (videoPreview != null && videoPreview.getVisibility() == VISIBLE) return videoPreview;
        return staggeredLyricScrollView != null && staggeredLyricScrollView.getVisibility() == VISIBLE
                ? staggeredLyricScrollView : null;
    }

    private void buildVideoPreview(Context context) {
        videoPreview = new LinearLayout(context);
        videoPreview.setOrientation(LinearLayout.VERTICAL);
        videoPreview.setGravity(Gravity.CENTER);
        videoPreview.setVisibility(GONE);

        videoPreviewImage = new UrlImageView(context);
        videoPreviewImage.setSquareCrop(false);
        videoPreviewImage.setAspectRatio(16f / 9f);
        videoPreviewImage.setCornerRadius(dp(8));
        LinearLayout.LayoutParams previewImageParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        previewImageParams.setMargins(dp(16), dp(8), dp(16), dp(16));
        videoPreview.addView(videoPreviewImage, previewImageParams);

        videoPreviewTitle = new TextView(context);
        videoPreviewTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        videoPreviewTitle.setTextSize(Theme.TEXT_SIZE_LARGE);
        videoPreviewTitle.setGravity(Gravity.CENTER);
        videoPreviewTitle.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        videoPreviewTitle.setMaxLines(2);
        LinearLayout.LayoutParams previewTitleParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        previewTitleParams.setMargins(dp(32), 0, dp(32), dp(4));
        videoPreview.addView(videoPreviewTitle, previewTitleParams);

        videoPreviewMeta = new TextView(context);
        videoPreviewMeta.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        videoPreviewMeta.setTextSize(Theme.TEXT_SIZE_NORMAL);
        videoPreviewMeta.setGravity(Gravity.CENTER);
        videoPreviewMeta.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams previewMetaParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        previewMetaParams.setMargins(dp(32), 0, dp(32), dp(8));
        videoPreview.addView(videoPreviewMeta, previewMetaParams);

        videoPreviewDescription = new TextView(context);
        videoPreviewDescription.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        videoPreviewDescription.setTextSize(Theme.TEXT_SIZE_NORMAL);
        videoPreviewDescription.setGravity(Gravity.CENTER);
        videoPreviewDescription.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        videoPreviewDescription.setMaxLines(5);
        LinearLayout.LayoutParams previewDescriptionParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        previewDescriptionParams.setMargins(dp(32), 0, dp(32), dp(32));
        videoPreview.addView(videoPreviewDescription, previewDescriptionParams);

        addView(videoPreview, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    private void applyPlaybackSnapshot(NowPlayingInfo.PlaybackSnapshot snapshot) {
        if (staggeredLyricScrollView == null) return;
        MusicDetail detail = snapshot.musicDetail();
        // Idle rerolls publish a new snapshot while the playing track and its artwork stay put.
        var previous = renderedSnapshot;
        renderedSnapshot = snapshot;
        if (previous != null && previous.musicDetail() == detail && previous.lyrics().equals(snapshot.lyrics())) {
            restartProgressUpdater();
            return;
        }
        bindMusic(detail);
        updatePlaybackContent(detail, snapshot.lyrics());
        if (hasNormalLyrics(snapshot.lyrics())) {
            if (!staggeredLyricScrollView.isShowing(detail, snapshot.lyrics())) {
                staggeredLyricScrollView.switchLyrics(detail, snapshot.lyrics());
            }
        } else {
            staggeredLyricScrollView.clearLyrics();
        }
    }

    private void updatePlaybackContent(MusicDetail musicDetail, Collection<LyricLine> lyricLines) {
        if (staggeredLyricScrollView == null || videoPreview == null) return;
        boolean video = musicDetail != null && musicDetail != MusicDetail.NONE
                && "video".equals(musicDetail.getSourceKind());
        boolean hasVideoLyrics = hasNormalLyrics(lyricLines);
        boolean showVideoPreview = video && !hasVideoLyrics;
        staggeredLyricScrollView.setVisibility(hasVideoLyrics ? VISIBLE : GONE);
        videoPreview.setVisibility(showVideoPreview ? VISIBLE : GONE);
        if (showVideoPreview && videoPreviewKey.equals(videoPreviewKey(musicDetail))) return;
        long requestGeneration = ++videoPreviewRequestGeneration;
        if (!showVideoPreview) {
            videoPreviewKey = "";
            return;
        }

        String previewKey = videoPreviewKey(musicDetail);
        videoPreviewKey = previewKey;

        videoPreviewImage.loadUrl(musicDetail.getAlbum().getPicUrl());
        videoPreviewTitle.setText(musicDetail.getName());
        String artists = musicDetail.getArtists().stream()
                .map(artist -> artist.getName())
                .filter(name -> name != null && !name.isBlank())
                .reduce((left, right) -> left + " / " + right)
                .orElse("Bilibili");
        videoPreviewMeta.setText(artists);
        videoPreviewDescription.setText(I18n.get(MusicHud.MOD_ID + ".text.video.loading"));
        if (!isAttachedToWindow()) {
            videoPreviewKey = "";
            return;
        }
        MusicHud.EXECUTOR.execute(() -> {
            try {
                TuneWeaveVideo videoInfo = TuneWeaveClientService.getInstance()
                        .loadVideoDetail(musicDetail);
                postHome(() -> applyVideoPreviewInfo(
                        previewKey, requestGeneration, musicDetail, videoInfo));
            } catch (RuntimeException error) {
                LOGGER.warn("Failed to load Bilibili video preview details for {}", previewKey, error);
                postHome(() -> applyVideoPreviewError(previewKey, requestGeneration));
            }
        });
    }

    private void applyVideoPreviewInfo(String expectedKey, long requestGeneration,
                                       MusicDetail expectedMusic, TuneWeaveVideo videoInfo) {
        if (!isCurrentVideoPreview(expectedKey, requestGeneration)) return;
        videoPreviewTitle.setText(videoInfo.title());
        String creators = videoInfo.creators().isEmpty()
                ? expectedMusic.getArtists().stream().map(artist -> artist.getName())
                .filter(name -> name != null && !name.isBlank())
                .reduce((left, right) -> left + " / " + right).orElse("Bilibili")
                : videoInfo.creators().stream()
                .map(TuneWeaveVideoCreator::name)
                .reduce((left, right) -> left + " / " + right).orElse("Bilibili");
        String publishedAt = formatPublishedAt(videoInfo.publishedAt());
        videoPreviewMeta.setText(publishedAt.isBlank() ? creators : creators + "  ·  " + publishedAt);
        videoPreviewDescription.setText(videoInfo.description().isBlank()
                ? I18n.get(MusicHud.MOD_ID + ".text.video.noDescription") : videoInfo.description());
    }

    private void applyVideoPreviewError(String expectedKey, long requestGeneration) {
        if (!isCurrentVideoPreview(expectedKey, requestGeneration)) return;
        videoPreviewDescription.setText(I18n.get(MusicHud.MOD_ID + ".text.video.detailsUnavailable"));
    }

    private boolean isCurrentVideoPreview(String expectedKey, long requestGeneration) {
        return videoPreviewRequestGeneration == requestGeneration
                && videoPreviewKey.equals(expectedKey)
                && videoPreview.getVisibility() == VISIBLE;
    }

    private static String videoPreviewKey(MusicDetail musicDetail) {
        return musicDetail.getSourceRef() + "|" + musicDetail.getSourcePartRef();
    }

    private static String formatPublishedAt(String publishedAt) {
        if (publishedAt == null || publishedAt.isBlank()) return "";
        int timeSeparator = publishedAt.indexOf('T');
        return timeSeparator > 0 ? publishedAt.substring(0, timeSeparator) : publishedAt;
    }

    private static boolean hasNormalLyrics(@Nullable Collection<LyricLine> lines) {
        return StaggeredLyricScrollView.hasDisplayableLyrics(lines);
    }

    private void bindMusic(@Nullable MusicDetail detail) {
        if (infoColumn == null) {
            return;
        }
        if (detail == null || detail.equals(MusicDetail.NONE)) {
            bindIdle();
            return;
        }

        Album album = detail.getAlbum();
        // Binding precedes layout. The previous track's column can be narrower than this one.
        int coverTarget = Math.min(dp(INFO_MAX_WIDTH_DP), ImageUtils.CANONICAL_MAX);
        albumImage.loadUrl(album.getPicUrl(), coverTarget, coverTarget);
        updateCoverScale(false);

        name.setTextColor(Theme.NORMAL_TEXT_COLOR);
        platformIcon.bind(detail);
        name.setText(detail.getName());
        artistsAndAlbum.setText(buildMetaText(detail));

        Duration duration = Duration.of(detail.getDurationMillis(), ChronoUnit.MILLIS);
        DateTimeFormatter formatter = formatterFor(duration);
        total.setText(formatter.format(LocalTime.MIDNIGHT.plusSeconds(duration.toSeconds())));

        progressBar.setVisibility(VISIBLE);
        progressBar.setProgressFraction(nowPlayingInfo.getProgressRate());
        applyAudioStatus(StreamAudioPlayer.getInstance().getStatus());

        audioQualityWidget.bind(detail.getId());
        mediaControlBar.bind(detail);
        startProgressUpdater(detail, formatter, duration);
    }

    private void bindIdle() {
        albumImage.loadUrl(ImageUtils.coverPlaceholder());
        updateCoverScale(false);
        name.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        platformIcon.bind(null);
        name.setText(I18n.get(MusicHud.MOD_ID + ".text.idle"));
        artistsAndAlbum.setText("");
        mediaControlBar.bind(null);
        progressBar.setIndeterminate(false);
        progressBar.setProgressFraction(0f);
        progressBar.setVisibility(GONE);
        played.setText("");
        total.setText("");
        audioQualityWidget.clear();
        progressUpdater.stop();
    }

    private CharSequence buildMetaText(MusicDetail detail) {
        Context context = getContext();
        SpannableStringBuilder builder = new SpannableStringBuilder();
        boolean track = !"video".equals(detail.getSourceKind()) && !"podcast_episode".equals(detail.getSourceKind())
                && !"radio_station".equals(detail.getSourceKind());
        List<Artist> artists = detail.getArtists();
        for (int i = 0; i < artists.size(); i++) {
            Artist artist = artists.get(i);
            if (i > 0) {
                builder.append(" / ");
            }
            int start = builder.length();
            builder.append(artist.getName());
            int end = builder.length();
            if (track && !artist.getSourceRef().isBlank()) {
                builder.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NotNull View widget) {
                        RouterContainer routerContainer = RouterContainer.getInstance();
                        if (routerContainer != null) {
                            routerContainer.pushNavigate(new ArtistDetailView(context, artist));
                        }
                    }

                    @Override
                    public void updateDrawState(@NotNull TextPaint ds) {
                        ds.setColor(Theme.SECONDARY_TEXT_COLOR);
                        ds.setUnderline(false);
                    }
                }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                builder.setSpan(new ForegroundColorSpan(Theme.TERTIARY_TEXT_COLOR),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        Album album = detail.getAlbum();
        String albumName = album.getName() == null ? "" : album.getName();
        if (!Album.NONE.equals(album) && !albumName.isBlank()) {
            if (!builder.isEmpty()) {
                builder.append(" - ");
            }
            int start = builder.length();
            builder.append(albumName);
            int end = builder.length();
            if (track && !album.getSourceRef().isBlank()) {
                builder.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NotNull View widget) {
                        RouterContainer routerContainer = RouterContainer.getInstance();
                        if (routerContainer != null) {
                            routerContainer.pushNavigate(new MusicCollectionDetailView(context, album));
                        }
                    }

                    @Override
                    public void updateDrawState(@NotNull TextPaint ds) {
                        ds.setColor(Theme.SECONDARY_TEXT_COLOR);
                        ds.setUnderline(false);
                    }
                }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                builder.setSpan(new ForegroundColorSpan(Theme.TERTIARY_TEXT_COLOR),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return builder;
    }

    private static DateTimeFormatter formatterFor(Duration duration) {
        return duration.toHoursPart() >= 1 ? TIME_WITH_HOUR : TIME_WITHOUT_HOUR;
    }

    private void startProgressUpdater(MusicDetail detail, DateTimeFormatter formatter, Duration duration) {
        NowPlayingInfo.PlaybackSnapshot snapshot = nowPlayingInfo.snapshot();
        if (snapshot.musicDetail() != detail) return;
        progressUpdater.start(() -> ACTIVE_INSTANCE.isCurrent(this) && isShown()
                        && nowPlayingInfo.snapshot() == snapshot && progressBar != null,
                () -> nowPlayingInfo.getPlayedDuration().toMillis(), duration.toMillis(), refreshText -> {
                    if (refreshText) {
                        played.setText(formatter.format(LocalTime.MIDNIGHT.plusSeconds(
                                nowPlayingInfo.getPlayedDuration().toSeconds())));
                    }
                    progressBar.setProgressFraction(nowPlayingInfo.getProgressRate());
                });
    }

    private void applyAudioStatus(StreamAudioPlayer.Status status) {
        if (progressBar == null) {
            return;
        }
        progressBar.setIndeterminate(status == StreamAudioPlayer.Status.BUFFERING
                || status == StreamAudioPlayer.Status.RETRYING);
    }

    private boolean isCoverExpanded() {
        MusicDetail detail = NowPlayingInfo.getInstance().getCurrentlyPlayingMusicDetail();
        // Match playback: use slider values rather than Dynamic FPS focus/idle multipliers.
        float targetGain = indi.mopelotus.musichud.client.audio.PlaybackGain.calculate(
                (float)clientConfig.getSoundVolume(), clientConfig.getMixWithVanillaSoundVolume(),
                clientConfig.getMuted(), Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).get().floatValue(),
                Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MUSIC).get().floatValue(), 1);
        if (detail == null || detail.equals(MusicDetail.NONE) || targetGain == 0) {
            return false;
        }
        StreamAudioPlayer.Status status = StreamAudioPlayer.getInstance().getStatus();
        return status == StreamAudioPlayer.Status.PLAYING;
    }

    public void updateCoverScale(boolean animate) {
        View cover = coverContainer != null ? coverContainer : albumImage;
        if (cover == null) {
            return;
        }
        float target = isCoverExpanded() ? 1f : COVER_MIN_SCALE;
        cancelCoverScaleAnimator();
        if (!animate) {
            cover.setScaleX(target);
            cover.setScaleY(target);
            return;
        }
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(cover, View.SCALE_X, target);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(cover, View.SCALE_Y, target);
        for (ObjectAnimator animator : new ObjectAnimator[]{scaleX, scaleY}) {
            animator.setInterpolator(COVER_SCALE_INTERPOLATOR);
            animator.setDuration(COVER_SCALE_DURATION_MS);
        }
        AnimatorSet set = new AnimatorSet();
        set.playTogether(scaleX, scaleY);
        coverScaleAnimator = set;
        set.start();
    }

    private void cancelCoverScaleAnimator() {
        if (coverScaleAnimator != null) {
            coverScaleAnimator.cancel();
            coverScaleAnimator = null;
        }
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            restartProgressUpdater();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            restartProgressUpdater();
        }
    }

    private void restartProgressUpdater() {
        if (progressBar == null) {
            return;
        }
        MusicDetail detail = nowPlayingInfo.getCurrentlyPlayingMusicDetail();
        if (detail == null || detail.equals(MusicDetail.NONE)) {
            return;
        }
        Duration duration = Duration.of(detail.getDurationMillis(), ChronoUnit.MILLIS);
        startProgressUpdater(detail, formatterFor(duration), duration);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ACTIVE_INSTANCE.attach(this);
        renderedSnapshot = null;
        notificationGeneration = callbackGeneration.next();
        subscribePlaybackState();
        applyPlaybackSnapshot(nowPlayingInfo.snapshot());
        if (!audioListenerRegistered) {
            StreamAudioPlayer.getInstance().getStatusChangeListener().add(statusListener);
            audioListenerRegistered = true;
        }
        applyAudioStatus(StreamAudioPlayer.getInstance().getStatus());
        updateCoverScale(false);
    }

    private void subscribePlaybackState() {
        if (playbackStateRegister == null) {
            playbackStateRegister = NowPlayingInfo.getInstance()
                    .addPlaybackStateListener(playbackStateListener);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        progressUpdater.stop();
        cancelCoverScaleAnimator();
        if (audioQualityWidget != null) {
            audioQualityWidget.clear();
        }
        if (audioListenerRegistered) {
            StreamAudioPlayer.getInstance().getStatusChangeListener().remove(statusListener);
            audioListenerRegistered = false;
        }
        notificationGeneration = callbackGeneration.next();
        videoPreviewKey = "";
        videoPreviewRequestGeneration++;
        if (playbackStateRegister != null) {
            playbackStateRegister.unregister();
            playbackStateRegister = null;
        }
        renderedSnapshot = null;
        ACTIVE_INSTANCE.detach(this);
        super.onDetachedFromWindow();
    }

    /**
     * Cover and everything below it share one width. The cover is square, so its height is also
     * that width; the content height depends on it too, hence the small settling loop.
     */
    private static final class InfoColumn extends ViewGroup {
        private final View cover;
        private final LinearLayout content;

        InfoColumn(Context context, View cover, LinearLayout content) {
            super(context);
            this.cover = cover;
            this.content = content;
            // The layout frame lags behind the final child sizes while HomeView animates a
            // column resize, so clipping here would cut the cover mid-transition.
            setClipChildren(false);
            addView(cover, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxWidth = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? Math.max(getWidth(), 0) : MeasureSpec.getSize(widthMeasureSpec);
            int maxHeight = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE : MeasureSpec.getSize(heightMeasureSpec);
            // The cover is square with the column width as its side, so the column may never be
            // wider than the height the page grants it.
            int heightCap = maxHeight == Integer.MAX_VALUE
                    ? maxWidth : Math.min(maxWidth, maxHeight);
            int minWidth = Math.min(dp(INFO_MIN_WIDTH_DP), heightCap);

            // Content height is non-increasing in width, so shrinking from the widest candidate
            // only moves one way and settles in a couple of passes.
            //noinspection SuspiciousNameCombination
            int columnWidth = heightCap;
            int contentHeight = measureContent(columnWidth);
            for (int i = 0; i < INFO_FIT_PASSES; i++) {
                int fit = maxHeight == Integer.MAX_VALUE
                        ? maxWidth : maxHeight - dp(INFO_COVER_GAP_DP) - contentHeight;
                int next = Math.clamp(fit, minWidth, heightCap);
                if (next == columnWidth) {
                    break;
                }
                columnWidth = next;
                contentHeight = measureContent(columnWidth);
            }

            cover.measure(MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY));
            int totalHeight = columnWidth + dp(INFO_COVER_GAP_DP) + contentHeight;
            setMeasuredDimension(columnWidth, Math.min(totalHeight, maxHeight));
        }

        private int measureContent(int width) {
            content.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            return content.getMeasuredHeight();
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            cover.layout(0, 0, width, width);
            int contentTop = width + dp(INFO_COVER_GAP_DP);
            content.layout(0, contentTop, width, contentTop + content.getMeasuredHeight());
        }
    }
}
