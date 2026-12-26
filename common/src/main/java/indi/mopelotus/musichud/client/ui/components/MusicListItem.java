package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.SpannableStringBuilder;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.method.LinkMovementMethod;
import icyllis.modernui.text.style.ClickableSpan;
import icyllis.modernui.text.style.ForegroundColorSpan;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import org.jetbrains.annotations.NotNull;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.resources.language.I18n;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud Beta 1 MusicTrackItem (LGPL-3.0), bound to TuneWeave resources. */
public class MusicListItem extends LinearLayout {
    public static final int imageSize = 58;
    private static final int COMPACT_MAX_WIDTH_DP = 400;
    private static final int COMPACT_EXIT_WIDTH_DP = 416;
    private static final int ACTION_BUTTON_NORMAL_DP = 40;
    private static final int ACTION_BUTTON_COMPACT_DP = 22;
    private static final int ACTION_NORMAL_INSET_DP = 1;
    private static final int ACTION_NORMAL_CORNER_DP = 4;
    private static final int ACTION_COMPACT_INSET_DP = 0;
    private static final int ACTION_COMPACT_CORNER_DP = 4;
    private static final int ACTION_ICON_DP = 14;
    private static final MusicService musicService = MusicService.getInstance();
    private static final DateTimeFormatter PLAY_RECORD_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter timeFormatterWithHour = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("mm:ss");
    @Getter
    private UrlImageView albumImageView;
    private MusicPlatformIcon platformIcon;
    private MarqueeTextView musicName;
    private LinearLayout row3;
    private boolean compact;
    private InsetBackgroundFactory normalActionButtonBackground;
    private InsetBackgroundFactory compactActionButtonBackground;
    private boolean platformActionsEnabled = true;

    public void setPlatformActionsEnabled(boolean enabled) {
        platformActionsEnabled = enabled;
        if (musicDetail != null) bindData(musicDetail);
    }
    private TextView feeLabel;
    private MarqueeTextView row2;
    private TextView durationText;
    @Setter
    @Getter
    private boolean showPusherInfo = true;
    @Getter
    private MusicDetail musicDetail;
    private ToggleTrackLikeStateButton likeButton;
    @Getter
    private LinearLayout buttonsLayout;
    private final List<ImageButton> extraActions = new ArrayList<>();
    private ModifyPlaylistTrackModalButton addToPlaylistButton;
    private PlaybackSourceLink sourceButton;
    private TextView playRecordTimeText;
    private PusherWidget pusherInfo;
    @Getter
    private LinearLayout infoRow;

    public MusicListItem(Context context) {
        super(context);
        initView(context);
    }

    private void initView(Context context) {
        setOrientation(HORIZONTAL);
        LayoutParams musicLayoutParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        setLayoutParams(musicLayoutParams);
        setGravity(Gravity.CENTER_VERTICAL);

        albumImageView = new UrlImageView(context);
        albumImageView.setCornerRadius(dp(4));
        albumImageView.setAspectRatio(1);
        addView(albumImageView, new LayoutParams(dp(imageSize), dp(imageSize)));

        LinearLayout musicTexts = new LinearLayout(context);
        musicTexts.setOrientation(VERTICAL);
        musicTexts.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams textsParams = new LayoutParams(0, WRAP_CONTENT, 1);
        textsParams.setMargins(dp(8), 0, 0, 0);
        addView(musicTexts, textsParams);

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        musicTexts.addView(row1, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        platformIcon = MusicPlatformIcon.prepend(row1, 16);
        musicName = new MarqueeTextView(context);
        musicName.setTextSize(Theme.TEXT_SIZE_LARGE);
        musicName.setTextColor(Theme.NORMAL_TEXT_COLOR);
        row1.addView(musicName, new LayoutParams(0, WRAP_CONTENT, 1));

        row2 = new MarqueeTextView(context);
        row2.setTextSize(Theme.TEXT_SIZE_NORMAL);
        row2.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setMinimumHeight(dp(16));
        row2.setMovementMethod(LinkMovementMethod.getInstance());
        musicTexts.addView(row2, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        row3 = new LinearLayout(context);
        row3.setOrientation(HORIZONTAL);
        row3.setGravity(Gravity.CENTER_VERTICAL);
        musicTexts.addView(row3, new LayoutParams(MATCH_PARENT, dp(22)));

        infoRow = new LinearLayout(context);
        infoRow.setOrientation(HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        row3.addView(infoRow, new ViewGroup.LayoutParams(WRAP_CONTENT, MATCH_PARENT));

        durationText = new TextView(context);
        durationText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        durationText.setSingleLine(true);
        durationText.setTextColor(Theme.SECONDARY_TEXT_COLOR);

        LayoutParams params = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params.setMargins(0, 0, dp(12), 0);
        infoRow.addView(durationText, params);

        feeLabel = new TextView(context);
        feeLabel.setSingleLine(true);
        feeLabel.setTextSize(Theme.TEXT_SIZE_NORMAL);
        feeLabel.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        feeLabel.setVisibility(GONE);
        LayoutParams params1 = new LayoutParams(WRAP_CONTENT, dp(16));
        params1.setMargins(0, 0, dp(12), 0);
        infoRow.addView(feeLabel, params1);

        playRecordTimeText = new TextView(context);
        playRecordTimeText.setSingleLine(true);
        playRecordTimeText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        playRecordTimeText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        playRecordTimeText.setVisibility(GONE);
        LayoutParams recordTimeParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        infoRow.addView(playRecordTimeText, recordTimeParams);

        row3.addView(new View(context), new LayoutParams(0, MATCH_PARENT, 1));

        buttonsLayout = new LinearLayout(context);
        buttonsLayout.setOrientation(HORIZONTAL);
        buttonsLayout.setGravity(Gravity.CENTER_VERTICAL);
        addView(buttonsLayout, actionButtonsContainerParams(false));

        int dp2 = dp(2);
        normalActionButtonBackground = InsetBackgroundFactory.builder()
                .inset(dp(ACTION_NORMAL_INSET_DP))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .cornerRadius(dp(ACTION_NORMAL_CORNER_DP))
                .build();
        compactActionButtonBackground = InsetBackgroundFactory.builder()
                .inset(dp(ACTION_COMPACT_INSET_DP))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .padding(new InsetBackgroundFactory.Padding(dp2, dp2, dp2, dp2))
                .cornerRadius(dp(ACTION_COMPACT_CORNER_DP))
                .build();

        pusherInfo = new PusherWidget(context);
        pusherInfo.setPadding(dp2, dp2, dp2, dp2);
        pusherInfo.setVisibility(GONE);
        pusherInfo.setFallbackIconSize(dp(ACTION_ICON_DP));
        applyActionButtonStyle(pusherInfo);
        buttonsLayout.addView(pusherInfo);

        // Navigation and public provenance stay in the TuneWeave adapter; presentation is upstream.
        sourceButton = new PlaybackSourceLink(context, ACTION_ICON_DP, 0);
        applyActionButtonStyle(sourceButton);
        buttonsLayout.addView(sourceButton);

        addToPlaylistButton = new ModifyPlaylistTrackModalButton(context);
        applyActionButtonStyle(addToPlaylistButton);
        buttonsLayout.addView(addToPlaylistButton);

        likeButton = new ToggleTrackLikeStateButton(context);
        applyActionButtonStyle(likeButton);
        buttonsLayout.addView(likeButton);
    }

    private void updateCompact(int width) {
        if (width <= 0) return;
        boolean next = compact ? width < dp(COMPACT_EXIT_WIDTH_DP) : width < dp(COMPACT_MAX_WIDTH_DP);
        if (next == compact) return;
        compact = next;
        applyResponsiveLayout();
    }

    private void applyResponsiveLayout() {
        if (row3 == null || buttonsLayout == null) return;
        musicName.setTextSize(compact ? Theme.TEXT_SIZE_NORMAL : Theme.TEXT_SIZE_LARGE);
        ViewGroup target = compact ? row3 : this;
        if (buttonsLayout.getParent() != target) {
            if (buttonsLayout.getParent() instanceof ViewGroup parent) parent.removeView(buttonsLayout);
            target.addView(buttonsLayout, actionButtonsContainerParams(compact));
        }
        applyActionButtonMetrics();
    }

    private LayoutParams actionButtonsContainerParams(boolean compactLayout) {
        LayoutParams params = new LayoutParams(WRAP_CONTENT, compactLayout ? WRAP_CONTENT : MATCH_PARENT, 0);
        if (compactLayout) params.setMargins(dp(8), 0, 0, 0);
        else params.setMargins(0, 0, dp(10), 0);
        return params;
    }

    private InsetBackgroundFactory currentActionButtonBackground() {
        return compact ? compactActionButtonBackground : normalActionButtonBackground;
    }

    private int currentActionButtonSize() {
        return dp(compact ? ACTION_BUTTON_COMPACT_DP : ACTION_BUTTON_NORMAL_DP);
    }

    private void applyActionButtonMetrics() {
        int size = currentActionButtonSize();
        InsetBackgroundFactory background = currentActionButtonBackground();
        for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
            View child = buttonsLayout.getChildAt(i);
            background.applyBackgroundTo(child);
            child.setLayoutParams(new LayoutParams(size, size, 0));
        }
    }

    private void applyActionButtonStyle(View button) {
        currentActionButtonBackground().applyBackgroundTo(button);
        int size = currentActionButtonSize();
        button.setLayoutParams(new LayoutParams(size, size, 0));
    }

    public void setNormalActionButtonBackground(InsetBackgroundFactory background) {
        normalActionButtonBackground = Objects.requireNonNull(background, "background");
        if (!compact) applyActionButtonMetrics();
    }

    public void setCompactActionButtonBackground(InsetBackgroundFactory background) {
        compactActionButtonBackground = Objects.requireNonNull(background, "background");
        if (compact) applyActionButtonMetrics();
    }

    public ImageButton addActionButton(String iconPath, CharSequence tooltip, View.OnClickListener listener) {
        ImageButton button = new ImageButton(getContext());
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image icon = ImageUtils.getImageFromResource(iconPath);
        if (icon != null) {
            button.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), icon, dp(ACTION_ICON_DP), dp(ACTION_ICON_DP)));
        }
        button.setContentDescription(tooltip);
        Tooltip.attach(button, tooltip);
        button.setOnClickListener(listener);
        applyActionButtonStyle(button);
        buttonsLayout.addView(button);
        extraActions.add(button);
        return button;
    }

    /** Added playlist controls have their own busy state, independent of likes and navigation. */
    public void setExtraActionsEnabled(boolean enabled) {
        for (ImageButton action : extraActions) action.setEnabled(enabled);
    }

    public void setActionButtonsVisible(boolean visible) {
        buttonsLayout.setVisibility(visible ? VISIBLE : GONE);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? getWidth() : MeasureSpec.getSize(widthMeasureSpec);
        updateCompact(width);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void clearData() {
        albumImageView.clear();
        platformIcon.bind(null);
        musicName.setText("");
        feeLabel.setText("");
        feeLabel.setVisibility(GONE);
        durationText.setText("");
        row2.setText("");
        pusherInfo.clear();
        playRecordTimeText.setText("");
        playRecordTimeText.setVisibility(GONE);
        addToPlaylistButton.bindMusicDetail(null);
        likeButton.bindMusicList(null);
        setTag(null);
        musicDetail = null;
        sourceButton.bind(PlaybackSource.NONE);
        pusherInfo.setVisibility(GONE);
    }

    /**
     * Shows the play-record time at the end of the last row; pass {@code null} or
     * {@link Instant#MIN} to hide it.
     */
    public void setPlayRecordTime(Instant playTime) {
        if (playRecordTimeText == null) {
            return;
        }
        if (playTime == null || playTime.equals(Instant.MIN)) {
            playRecordTimeText.setText("");
            playRecordTimeText.setVisibility(GONE);
        } else {
            playRecordTimeText.setText(PLAY_RECORD_FORMATTER.format(playTime));
            playRecordTimeText.setVisibility(VISIBLE);
        }
    }

    public void setUnavailableTitle(TuneWeavePlatform platform, String title) {
        if (musicDetail != null) return;
        platformIcon.bindPlatform(platform);
        musicName.setText(title);
    }

    public void bindData(MusicDetail musicDetail) {
        if (musicDetail == null || musicDetail == MusicDetail.NONE) {
            clearData();
            return;
        }
        // The list adapter owns the tag (queue entry or occurrence, not the track ID).
        this.musicDetail = musicDetail;
        Album album = musicDetail.getAlbum();
        albumImageView.loadUrl(album.getThumbnailPicUrl(dp(imageSize)));

        platformIcon.bind(musicDetail);
        musicName.setText(musicDetail.getName());
        Fee fee1 = musicDetail.getFee();
        if (fee1 == Fee.VIP || fee1 == Fee.SEPARATELY_PURCHASE) {
            feeLabel.setText(I18n.get(MusicHud.MOD_ID + ".text.fee." + fee1.name()));
            feeLabel.setVisibility(VISIBLE);
        } else {
            feeLabel.setVisibility(GONE);
        }

        Context context = getContext();
        List<Artist> artists = musicDetail.getArtists();
        SpannableStringBuilder metaBuilder = new SpannableStringBuilder();
        for (int i = 0; i < artists.size(); i++) {
            final Artist artist = artists.get(i);
            if (i > 0) {
                metaBuilder.append(" / ");
            }
            int start = metaBuilder.length();
            metaBuilder.append(artist.getName());
            int end = metaBuilder.length();
            if (platformActionsEnabled && isPlatformTrack(musicDetail) && !artist.getSourceRef().isBlank()) {
                metaBuilder.setSpan(new ClickableSpan() {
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
                metaBuilder.setSpan(new ForegroundColorSpan(Theme.TERTIARY_TEXT_COLOR),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        String albumName = album.getName();
        albumName = albumName == null ? "" : albumName;
        if (!Album.NONE.equals(album) && !albumName.isBlank()) {
            if (!metaBuilder.isEmpty()) {
                metaBuilder.append(" - ");
            }
            int start = metaBuilder.length();
            metaBuilder.append(albumName);
            int end = metaBuilder.length();
            if (platformActionsEnabled && isPlatformTrack(musicDetail) && !album.getSourceRef().isBlank()) {
                metaBuilder.setSpan(new ClickableSpan() {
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
                metaBuilder.setSpan(new ForegroundColorSpan(Theme.TERTIARY_TEXT_COLOR),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        row2.setText(metaBuilder);

        Duration duration = Duration.of(musicDetail.getDurationMillis(), ChronoUnit.MILLIS);
        DateTimeFormatter formatter = duration.toHoursPart() >= 1 ?
                timeFormatterWithHour :
                timeFormatter;
        durationText.setText(formatter.format(
                LocalTime.MIDNIGHT.plusSeconds(duration.toSeconds())
        ));

        pusherInfo.bind(showPusherInfo ? musicDetail.getPusherInfo() : null);
        sourceButton.bind(showPusherInfo ? musicDetail.getPlaybackSource() : PlaybackSource.NONE);
        boolean podcastOrRadio = !platformActionsEnabled || "podcast_episode".equals(musicDetail.getSourceKind())
                || "radio_station".equals(musicDetail.getSourceKind()) || "cloud_upload".equals(musicDetail.getSourceKind());
        boolean video = "video".equals(musicDetail.getSourceKind());
        addToPlaylistButton.setVisibility(podcastOrRadio ? GONE : VISIBLE);
        likeButton.setVisibility(video || podcastOrRadio ? GONE : VISIBLE);
        addToPlaylistButton.bindMusicDetail(platformActionsEnabled ? musicDetail : null);
        likeButton.bindMusicList(video || podcastOrRadio ? null
                : musicService.getMusicTrackState(musicDetail).currentUsersLikeList());
    }
    private static boolean isPlatformTrack(MusicDetail musicDetail) {
        String kind = musicDetail.getSourceKind();
        return !"cloud_upload".equals(kind) && !"video".equals(kind) && !"podcast_episode".equals(kind) && !"radio_station".equals(kind);
    }
}
