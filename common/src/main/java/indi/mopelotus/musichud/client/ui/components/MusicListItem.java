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
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.resources.language.I18n;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MusicListItem extends LinearLayout {
    public static final int imageSize = 56;
    private static final MusicService musicService = MusicService.getInstance();
    private static final DateTimeFormatter PLAY_RECORD_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter timeFormatterWithHour = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("mm:ss");
    @Getter
    private UrlImageView albumImageView;
    private MarqueeTextView musicName;
    private LinearLayout detailsRow;
    private boolean compactActions;
    private final int minimumDetailsWidth;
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
    private ModifyPlaylistTrackModalButton addToPlaylistButton;
    private PlaybackSourceLink sourceButton;
    private TextView playRecordTimeText;
    private PusherWidget pusherInfo;
    @Getter
    private LinearLayout infoRow;

    public MusicListItem(Context context) {
        super(context);
        // Match the pixel dimensions assigned to this row, even if GUI density changes
        // while an existing virtualized item is reused.
        minimumDetailsWidth = dp(imageSize + 8 + 160 + 10);
        initView(context);
    }

    private void initView(Context context) {
        setOrientation(HORIZONTAL);
        LayoutParams musicLayoutParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        setLayoutParams(musicLayoutParams);
        setGravity(Gravity.CENTER_VERTICAL);

        detailsRow = new LinearLayout(context);
        detailsRow.setOrientation(HORIZONTAL);
        detailsRow.setGravity(Gravity.CENTER_VERTICAL);
        addView(detailsRow, new LayoutParams(0, WRAP_CONTENT, 1));

        albumImageView = new UrlImageView(context);
        albumImageView.setCornerRadius(dp(4));
        albumImageView.setAspectRatio(1);
        detailsRow.addView(albumImageView, new LayoutParams(dp(imageSize), dp(imageSize)));

        LinearLayout musicTexts = new LinearLayout(context);
        musicTexts.setOrientation(VERTICAL);
        musicTexts.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams textsParams = new LayoutParams(0, WRAP_CONTENT, 1);
        textsParams.setMargins(dp(8), 0, 0, 0);
        detailsRow.addView(musicTexts, textsParams);

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        musicTexts.addView(row1, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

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

        infoRow = new LinearLayout(context);
        infoRow.setOrientation(HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        musicTexts.addView(infoRow);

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
        LayoutParams params1 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params1.setMargins(0, 0, dp(12), 0);
        infoRow.addView(feeLabel, params1);

        pusherInfo = new PusherWidget(context);
        LayoutParams params2 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params2.setMargins(0, 0, dp(12), 0);
        infoRow.addView(pusherInfo, params2);

        sourceButton = new PlaybackSourceLink(context);
        infoRow.addView(sourceButton, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        playRecordTimeText = new TextView(context);
        playRecordTimeText.setSingleLine(true);
        playRecordTimeText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        playRecordTimeText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        playRecordTimeText.setVisibility(GONE);
        LayoutParams recordTimeParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        infoRow.addView(playRecordTimeText, recordTimeParams);

        buttonsLayout = new LinearLayout(context);
        buttonsLayout.setOrientation(HORIZONTAL);
        buttonsLayout.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams buttonsLayoutParams = new LayoutParams(WRAP_CONTENT, MATCH_PARENT, 0);
        buttonsLayoutParams.setMargins(0, 0, dp(10), 0);
        addView(buttonsLayout, buttonsLayoutParams);

        InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
                .inset(dp(2))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .cornerRadius(dp(4)).build();
        addToPlaylistButton = new ModifyPlaylistTrackModalButton(context);
        backgroundFactory.applyBackgroundTo(addToPlaylistButton);
        buttonsLayout.addView(addToPlaylistButton, new LinearLayout.LayoutParams(dp(40), dp(40), 0));

        likeButton = new ToggleTrackLikeStateButton(context);
        backgroundFactory.applyBackgroundTo(likeButton);
        buttonsLayout.addView(likeButton, new LinearLayout.LayoutParams(dp(40), dp(40), 0));
    }

    public ImageButton addActionButton(String iconPath, CharSequence tooltip, View.OnClickListener listener) {
        ImageButton button = new ImageButton(getContext());
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image icon = ImageUtils.getImageFromResource(iconPath);
        if (icon != null) {
            button.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), icon, dp(14), dp(14)));
        }
        button.setContentDescription(tooltip);
        Tooltip.attach(button, tooltip);
        button.setOnClickListener(listener);
        InsetBackgroundFactory.builder().inset(dp(1)).cornerRadius(dp(4))
                .backgroundColor(Theme.GHOST_BUTTON_STATES).build().applyBackgroundTo(button);
        buttonsLayout.addView(button, new LayoutParams(dp(40), dp(40)));
        return button;
    }

    public void setActionButtonsVisible(boolean visible) {
        buttonsLayout.setVisibility(visible ? VISIBLE : GONE);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        buttonsLayout.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int available = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        boolean compact = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
                && buttonsLayout.getVisibility() != GONE
                && available < minimumDetailsWidth + buttonsLayout.getMeasuredWidth() + (compactActions ? dp(16) : 0);
        if (compact != compactActions) {
            compactActions = compact;
            setOrientation(compact ? VERTICAL : HORIZONTAL);
            LayoutParams details = (LayoutParams) detailsRow.getLayoutParams();
            details.width = compact ? MATCH_PARENT : 0;
            details.weight = compact ? 0 : 1;
            detailsRow.setLayoutParams(details);
            LayoutParams actions = (LayoutParams) buttonsLayout.getLayoutParams();
            actions.height = compact ? WRAP_CONTENT : MATCH_PARENT;
            actions.gravity = compact ? Gravity.END : Gravity.CENTER_VERTICAL;
            actions.topMargin = compact ? dp(4) : 0;
            buttonsLayout.setLayoutParams(actions);
            musicName.setTextSize(compact ? Theme.TEXT_SIZE_NORMAL : Theme.TEXT_SIZE_LARGE);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void clearData() {
        albumImageView.clear();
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

    public void bindData(MusicDetail musicDetail) {
        if (musicDetail == null || musicDetail == MusicDetail.NONE) {
            clearData();
            return;
        }
        setTag(musicDetail.getId());
        this.musicDetail = musicDetail;
        Album album = musicDetail.getAlbum();
        albumImageView.loadUrl(album.getThumbnailPicUrl(dp(imageSize)));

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
