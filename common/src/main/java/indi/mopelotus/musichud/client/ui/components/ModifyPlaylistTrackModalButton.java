package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.util.ColorStateList;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ProgressBar;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.tuneweave.UnconfirmedFavoriteWrite;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.music.Privacy;
import indi.mopelotus.musichud.beans.state.IMusicTrackState;
import indi.mopelotus.musichud.beans.user.ProfileConfigData;
import indi.mopelotus.musichud.client.services.LoginService;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.interfaces.Unregister;
import net.minecraft.client.resources.language.I18n;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class ModifyPlaylistTrackModalButton extends ImageButton {
    private final Logger logger = MusicHud.getLogger(ModifyPlaylistTrackModalButton.class);
    private final String normalTooltip;
    private MusicDetail musicDetail;
    private IMusicTrackState musicTrackState;
    private Unregister loginStateUnregister;

    public ModifyPlaylistTrackModalButton(Context context) {
        super(context);
        setScaleType(ScaleType.CENTER_INSIDE);
        normalTooltip = I18n.get(MusicHud.MOD_ID + ".button.modifyMusicTrackPlaylist");
        Tooltip.attach(this, normalTooltip);
        Image icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/bookmark.png");
        if (icon != null) {
            var resources = getContext().getResources();
            setImageDrawable(new ScaledImageDrawable(resources, icon, dp(16), dp(16)));
        }
        updateLoginState(LoginService.getInstance().isLogined());
        setOnClickListener(v -> {
            if (musicDetail != null && !musicDetail.equals(MusicDetail.NONE)) {
                if (LoginService.getInstance().isLogined()) showModal();
                else ServerPlaylistDialog.open(this, musicDetail.getName(), List.of(musicDetail));
            }
        });
    }

    // Compact layout moves the same button between containers. Reconnect on every attach.
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        var login = LoginService.getInstance();
        loginStateUnregister = login.addLoginStateListener(ignored ->
                MuiModApi.postToUiThread(() -> {
                    if (isAttachedToWindow()) updateLoginState(login.isLogined());
                }));
        updateLoginState(login.isLogined());
    }

    private void updateLoginState(boolean loggedIn) {
        if (loggedIn) {
            setEnabled(true);
            Tooltip.attach(this, normalTooltip);
        } else if (MusicHud.getConnectStatus() == MusicHud.ConnectStatus.CONNECTED) {
            setEnabled(true);
            Tooltip.attach(this, I18n.get(MusicHud.MOD_ID + ".radio.import"));
        } else {
            setEnabled(false);
            Tooltip.attach(this, I18n.get(MusicHud.MOD_ID + ".text.loginRequired"));
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (loginStateUnregister != null) {
            loginStateUnregister.unregister();
            loginStateUnregister = null;
        }
    }

    @Override
    protected boolean dispatchHoverEvent(icyllis.modernui.view.MotionEvent event) {
        Tooltip.handleHover(this, event);
        return super.dispatchHoverEvent(event);
    }

    public void bindMusicDetail(MusicDetail musicDetail) {
        this.musicDetail = musicDetail;
        if (musicDetail != null && !musicDetail.equals(MusicDetail.NONE)) {
            musicTrackState = MusicService.getInstance().getMusicTrackState(musicDetail);
        } else {
            musicTrackState = null;
        }
    }

    private void showModal() {
        IMusicTrackState trackState = musicTrackState;
        if (trackState == null) return;

        Context ctx = getContext();

        List<Playlist> availablePlaylists = new ArrayList<>();
        Map<Long, IMusicTrackState.IPlaylistSubState> subStates = new HashMap<>();
        Map<Long, Boolean> originalStates = new HashMap<>();
        Map<Long, Boolean> currentStates = new HashMap<>();
        var session = new PlaylistMembershipLoader.Session(MusicEntityCache::captureGeneration);

        FrameLayout contentLayout = new FrameLayout(ctx);

        ProgressBar progressRing = new ProgressBar(ctx);
        progressRing.setIndeterminate(true);
        progressRing.setIndeterminateTintList(ColorStateList.valueOf(Theme.EMPHASIZE_TEXT_COLOR));
        int dp160 = dp(160);
        FrameLayout.LayoutParams ringParams = new FrameLayout.LayoutParams(WRAP_CONTENT, dp160);
        ringParams.gravity = Gravity.CENTER;
        contentLayout.addView(progressRing, ringParams);

        LinearLayout errorLayout = new LinearLayout(ctx);
        errorLayout.setOrientation(LinearLayout.VERTICAL);
        errorLayout.setGravity(Gravity.CENTER);
        errorLayout.setVisibility(GONE);

        TextView errorText = Modal.text(ctx, I18n.get(MusicHud.MOD_ID + ".modal.modifyPlaylistTrack.loadError"),
                Theme.ERROR_TEXT_COLOR);
        errorText.setGravity(Gravity.CENTER);
        errorText.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        errorLayout.addView(errorText, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        Button retryButton = new Button(ctx);
        retryButton.setText(I18n.get(MusicHud.MOD_ID + ".button.retry"));
        retryButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        retryButton.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
                .padding(new InsetBackgroundFactory.Padding(retryButton.dp(2), retryButton.dp(1), retryButton.dp(2), retryButton.dp(1)))
                .cornerRadius(retryButton.dp(4)).inset(dp(1)).build();
        backgroundFactory.applyBackgroundTo(retryButton);
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        retryParams.setMargins(0, dp(4), 0, 0);
        errorLayout.addView(retryButton, retryParams);

        contentLayout.addView(errorLayout, new FrameLayout.LayoutParams(MATCH_PARENT, dp160));

        //noinspection UnstableApiUsage
        ClampingScrollView scrollView = new ClampingScrollView(ctx);
        LinearLayout listLayout = new LinearLayout(ctx);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(listLayout, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scrollView.setVisibility(GONE);
        contentLayout.addView(scrollView, new FrameLayout.LayoutParams(MATCH_PARENT, dp160));

        Modal.ActionButton confirmButton = new Modal.ActionButton(
                I18n.get(MusicHud.MOD_ID + ".button.confirm"),
                (actionButton, modal) -> {
                    actionButton.setEnabled(false);
                    indi.mopelotus.musichud.utils.collections.ListenerDispatch.notifyEach(availablePlaylists, playlist -> {
                        if (!session.isCurrent()) return;
                        long pid = playlist.getId();
                        Boolean original = originalStates.get(pid);
                        Boolean current = currentStates.get(pid);
                        if (original != null && current != null && !Objects.equals(original, current)) {
                            IMusicTrackState.IPlaylistSubState subState = subStates.get(pid);
                            (current ? subState.add() : subState.remove()).whenComplete((ignored, failure) -> {
                                if (failure != null) MuiModApi.postToUiThread(() -> {
                                    if (session.sameAccount()) {
                                        String key = UnconfirmedFavoriteWrite.matches(failure)
                                                ? ".text.favoriteUnconfirmed" : ".text.operationFailed";
                                        ToastUtil.show(I18n.get(MusicHud.MOD_ID + key));
                                    }
                                });
                            });
                        }
                    });
                    modal.dismiss();
                }
        );

        Modal.ActionButton cancelButton = new Modal.ActionButton(
                I18n.get(MusicHud.MOD_ID + ".button.cancel"),
                (actionButton, modal) -> modal.dismiss()
        );

        MusicDetail selected = musicDetail;
        Modal.ActionButton serverButton = new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".radio.title"),
                (button, dialog) -> {
                    dialog.setOnDismissListener(() -> {
                        session.close();
                        if (isAttachedToWindow() && selected == musicDetail)
                            ServerPlaylistDialog.open(this, selected.getName(), List.of(selected));
                    });
                    dialog.dismiss();
                });
        Modal.ActionButton[] actions = MusicHud.getConnectStatus() == MusicHud.ConnectStatus.CONNECTED
                ? new Modal.ActionButton[]{serverButton, confirmButton, cancelButton}
                : new Modal.ActionButton[]{confirmButton, cancelButton};
        Modal modal = Modal.titled(ctx, I18n.get(MusicHud.MOD_ID + ".modal.modifyPlaylistTrack.title"),
                contentLayout, actions);
        modal.setOnDismissListener(session::close);
        modal.show();
        if (!modal.isShowing()) return;

        Runnable startLoad = () -> {
            if (!session.isCurrent()) {
                modal.dismiss();
                return;
            }
            var request = session.begin();
            progressRing.setVisibility(VISIBLE);
            errorLayout.setVisibility(GONE);
            scrollView.setVisibility(GONE);
            confirmButton.setEnabled(false);
            listLayout.removeAllViews();
            availablePlaylists.clear();
            subStates.clear();
            originalStates.clear();
            currentStates.clear();
            MusicService.getInstance().loadUserPlaylists(false)
                    .thenComposeAsync(userPlaylists -> {
                        if (!request.getAsBoolean()) return CompletableFuture.<Map<Long, Boolean>>completedFuture(Map.of());
                        availablePlaylists.add(userPlaylists.getLikeList());
                        availablePlaylists.addAll(userPlaylists.getCreatedPlaylist());
                        return PlaylistMembershipLoader.load(availablePlaylists.stream().map(Playlist::getId).toList(), pid -> {
                            IMusicTrackState.IPlaylistSubState subState = trackState.playlist(pid);
                            subStates.put(pid, subState);
                            return subState.isContained();
                        });
                    }, MuiModApi::postToUiThread)
                    .whenCompleteAsync((containedResults, throwable) -> {
                        if (!session.sameAccount()) modal.dismiss();
                        if (!request.getAsBoolean()) return;
                        if (throwable != null) {
                            logger.warn("Failed to load playlist states", throwable);
                            progressRing.setVisibility(GONE);
                            scrollView.setVisibility(GONE);
                            errorLayout.setVisibility(VISIBLE);
                            confirmButton.setEnabled(false);
                            return;
                        }
                        for (Playlist playlist : availablePlaylists) {
                            long pid = playlist.getId();
                            Boolean contained = containedResults.get(pid);
                            if (contained == null) continue;
                            PlaylistToggleRow row = new PlaylistToggleRow(ctx, playlist, isChecked -> currentStates.put(pid, isChecked));
                            row.setChecked(contained);
                            originalStates.put(pid, contained);
                            currentStates.put(pid, contained);
                            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
                            params.setMargins(0, 0, dp(4), 0);
                            listLayout.addView(row, params);
                        }
                        int scrollHeight = Math.clamp((long) dp(56) * availablePlaylists.size() + dp(16), dp(120), dp(360));
                        scrollView.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, scrollHeight));
                        progressRing.setVisibility(GONE);
                        errorLayout.setVisibility(GONE);
                        scrollView.setVisibility(VISIBLE);
                        confirmButton.setEnabled(true);
                    }, MuiModApi::postToUiThread);
        };
        retryButton.setOnClickListener(v -> startLoad.run());
        startLoad.run();
    }

    private static class PlaylistToggleRow extends LinearLayout {
        private static final int COVER_SIZE_DP = 48;
        private static final int BG_INSET_DP = 2;
        private static final int BG_CORNER_RADIUS_DP = 6;
        private static final int[] CHECKED_STATE = {R.attr.state_checked};

        private boolean checked;

        PlaylistToggleRow(Context context, Playlist playlist, Consumer<Boolean> onChange) {
            super(context);

            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(COVER_SIZE_DP) + dp(12));
            int p = dp(8);
            setPadding(p, p, p, p);
            setClickable(true);

            InsetBackgroundFactory.builder()
                    .cornerRadius(dp(BG_CORNER_RADIUS_DP))
                    .inset(dp(BG_INSET_DP))
                    .backgroundColor(Theme.GHOST_CHECK_BUTTON_STATES)
                    .build()
                    .applyBackgroundTo(this);

            UrlImageView coverView = new UrlImageView(context);
            coverView.loadUrl(playlist.getImageThumbnailUrl(dp(COVER_SIZE_DP)));
            coverView.setCornerRadius(dp(4));

            LinearLayout textColumn = new LinearLayout(context);
            textColumn.setOrientation(VERTICAL);

            String displayName = playlist.getName();
            if (playlist.getPrivacy() == Privacy.PRIVATE
                    && !playlist.getCreator().equals(ProfileConfigData.getInstance().getProfile())) {
                displayName = I18n.get(MusicHud.MOD_ID + ".text.privatePlaylist");
            }
            TextView nameText = new TextView(context);
            nameText.setText(displayName);
            nameText.setSingleLine(false);
            nameText.setMaxLines(2);
            nameText.setTextColor(Theme.NORMAL_TEXT_COLOR);
            nameText.setTextSize(Theme.TEXT_SIZE_NORMAL);

            TextView countText = new TextView(context);
            countText.setText(I18n.get(MusicHud.MOD_ID + ".text.totalCount")
                    .replace("{}", String.valueOf(playlist.getMusicTrackCount())));
            countText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            countText.setTextSize(Theme.TEXT_SIZE_NORMAL);

            MusicPlatformIcon.wrapTitle(textColumn, nameText, new LayoutParams(MATCH_PARENT, WRAP_CONTENT), 14)
                    .bindCollection(playlist);
            textColumn.addView(countText);

            LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(dp(COVER_SIZE_DP), dp(COVER_SIZE_DP));
            coverParams.setMargins(dp(4), 0, dp(8), 0);
            addView(coverView, coverParams);

            addView(textColumn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

            setOnClickListener(v -> {
                setChecked(!this.checked);
                if (onChange != null) onChange.accept(this.checked);
            });
        }

        @Override
        protected int @NotNull [] onCreateDrawableState(int extraSpace) {
            int[] state = super.onCreateDrawableState(extraSpace + 1);
            if (checked) {
                mergeDrawableStates(state, CHECKED_STATE);
            }
            return state;
        }

        void setChecked(boolean checked) {
            if (this.checked == checked) return;
            this.checked = checked;
            refreshDrawableState();
        }
    }
}
