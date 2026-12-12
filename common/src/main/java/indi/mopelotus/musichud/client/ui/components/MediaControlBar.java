package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.ModifyPlaylistTrackModalButton;
import indi.mopelotus.musichud.client.ui.components.ToggleTrackLikeStateButton;
import indi.mopelotus.musichud.client.ui.components.VoteSkipButton;
import indi.mopelotus.musichud.client.ui.components.volume.VolumeIconButton;
import indi.mopelotus.musichud.client.ui.components.volume.VolumeUiController;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.LayoutTransitionReflow;

/**
 * Per-track action row: requester avatar, volume, source, like, add-to-playlist and vote-skip.
 * Track binding is all-or-nothing, so the row never shows actions for another track.
 */
public class MediaControlBar extends LinearLayout {
    private static final String ICON_SOURCE = "/assets/musichud_tuneweave/textures/gui/icons/square_arrow_out_up_right.png";
    private static final int DEFAULT_BUTTON_SIZE_DP = 36;
    private static final int PUSHER_PADDING_DP = 8;

    private final PusherWidget pusherWidget;
    private final VolumeIconButton volumeButton;
    private final PlaybackSourceLink sourceButton;
    private final ToggleTrackLikeStateButton likeButton;
    private final ModifyPlaylistTrackModalButton addToPlaylistButton;
    private final VoteSkipButton skipCurrentButton;

    public MediaControlBar(Context context) {
        this(context, DEFAULT_BUTTON_SIZE_DP);
    }

    /**
     * @param buttonSizeDp hit box edge in dp, chosen so the avatar, volume, source and three
     *                     actions fit a fixed-width row
     */
    public MediaControlBar(Context context, int buttonSizeDp) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.START);
        LayoutTransition layoutTransition = new LayoutTransition();
        LayoutTransitionReflow.attach(layoutTransition);
        setLayoutTransition(layoutTransition);

        InsetBackgroundFactory buttonBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .cornerRadius(dp(4))
                .build();
        int buttonSize = dp(buttonSizeDp);

        pusherWidget = new PusherWidget(context);
        pusherWidget.setVisibility(GONE);
        buttonBackground.applyBackgroundTo(pusherWidget);
        int pusherPadding = dp(PUSHER_PADDING_DP);
        pusherWidget.setPadding(pusherPadding, pusherPadding, pusherPadding, pusherPadding);
        addView(pusherWidget, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        volumeButton = new VolumeIconButton(context);
        buttonBackground.applyBackgroundTo(volumeButton);
        addView(volumeButton, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        sourceButton = new PlaybackSourceLink(context);
        sourceButton.setGravity(Gravity.CENTER);
        buttonBackground.applyBackgroundTo(sourceButton);
        addView(sourceButton, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        likeButton = new ToggleTrackLikeStateButton(context);
        buttonBackground.applyBackgroundTo(likeButton);
        addView(likeButton, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        addToPlaylistButton = new ModifyPlaylistTrackModalButton(context);
        buttonBackground.applyBackgroundTo(addToPlaylistButton);
        addView(addToPlaylistButton, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        skipCurrentButton = new VoteSkipButton(context);
        buttonBackground.applyBackgroundTo(skipCurrentButton);
        addView(skipCurrentButton, new LinearLayout.LayoutParams(buttonSize, buttonSize));

        setVisibility(GONE);
    }

    /** Binds every action to the track that is currently shown; null idles the whole row. */
    public void bind(@Nullable MusicDetail detail) {
        if (detail == null || detail.equals(MusicDetail.NONE)) {
            likeButton.bindMusicList(null);
            addToPlaylistButton.bindMusicDetail(null);
            bindPusher(null);
            sourceButton.bind(null);
            setVisibility(GONE);
            VolumeUiController.getInstance().dismiss();
            return;
        }
        skipCurrentButton.reset();
        boolean program = "podcast_episode".equals(detail.getSourceKind()) || "radio_station".equals(detail.getSourceKind());
        boolean track = !program && !"video".equals(detail.getSourceKind());
        likeButton.setVisibility(track ? VISIBLE : GONE);
        likeButton.bindMusicList(track ? MusicService.getInstance().getMusicTrackState(detail).currentUsersLikeList() : null);
        addToPlaylistButton.setVisibility(program ? GONE : VISIBLE);
        addToPlaylistButton.bindMusicDetail(program ? null : detail);
        bindPusher(detail);
        sourceButton.bind(detail.getPlaybackSource());
        Image icon = ImageUtils.getImageFromResource(ICON_SOURCE);
        if (icon != null && sourceButton.getVisibility() == VISIBLE) {
            SpannableString label = new SpannableString(" ");
            label.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sourceButton.setText(label);
        }
        setVisibility(VISIBLE);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        VolumeUiController.getInstance().register(volumeButton);
    }

    @Override
    protected void onDetachedFromWindow() {
        VolumeUiController.getInstance().unregister(volumeButton);
        super.onDetachedFromWindow();
    }

    private void bindPusher(@Nullable MusicDetail detail) {
        PusherInfo pusherInfo = detail == null ? null : detail.getPusherInfo();
        if (pusherInfo == null || PusherInfo.EMPTY.equals(pusherInfo)) {
            pusherWidget.clear();
            pusherWidget.setVisibility(GONE);
        } else {
            pusherWidget.bind(pusherInfo);
            pusherWidget.getPusherText().setVisibility(GONE);
            Tooltip.attach(pusherWidget, pusherInfo.getPlayerName());
        }
    }
}
