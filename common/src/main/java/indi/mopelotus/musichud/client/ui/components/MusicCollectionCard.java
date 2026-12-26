package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.user.Profile;
import indi.mopelotus.musichud.beans.user.ProfileConfigData;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.CollectionUpdateNotifier;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MusicCollectionCard extends LinearLayout {
    private static final String ICON_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/list_music.png";
    private static final String ICON_AUDIO_LINES = "/assets/musichud_tuneweave/textures/gui/icons/audio_lines.png";
    private static final String ICON_DISC_ALBUM = "/assets/musichud_tuneweave/textures/gui/icons/disc_album.png";
    private static final String ICON_LAYOUT_GRID = "/assets/musichud_tuneweave/textures/gui/icons/layout_grid.png";
    @Getter
    MusicCollection musicCollection;
    private long lifecycleGeneration;
    @Getter private LinearLayout buttons;
    private Unregister onChangeUnregister;
    private Unregister updateNotifierUnregister;
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private UrlImageView imageView;
    private final MusicPlatformIcon platformIcon;
    private TextView nameView;
    private TextView musicTrackCountView;
    private TextView playedCountView;
    private TextView albumTypeView;

    private final LinearLayout content;
    private final FlexWrapLayout row1;
    private final LinearLayout row2;
    private final int albumSize;
    private final boolean isPrivatePlaylistToUser;
    private int backgroundPadding = dp(6);
    private int imageCornerRadius = dp(4);

    public MusicCollectionCard(Context context, MusicCollection musicCollection) {
        this(context, musicCollection, musicCollection.getPusherInfo(), 0);
    }

    public MusicCollectionCard(Context context, MusicCollection musicCollection, PusherInfo pusherInfo, int albumSize) {
        this(context, musicCollection, pusherInfo, albumSize, null);
    }

    private record Preview(String coverUrl, String name, String metadata, String iconPath) {}

    /** Reuses the album layout for catalogs with their own identity, navigation and actions. */
    public static MusicCollectionCard preview(Context context, int albumSize, String coverUrl, String name,
                                               String metadata, String iconPath) {
        return new MusicCollectionCard(context, null, null, albumSize, new Preview(coverUrl, name, metadata, iconPath));
    }

    public static MusicCollectionCard preview(Context context, int albumSize, String coverUrl, String name,
                                               String metadata, String iconPath, TuneWeavePlatform platform) {
        MusicCollectionCard card = preview(context, albumSize, coverUrl, name, metadata, iconPath);
        card.platformIcon.bindPlatform(platform);
        return card;
    }

    private MusicCollectionCard(Context context, MusicCollection musicCollection, PusherInfo pusherInfo,
                                int albumSize, Preview preview) {
        super(context);
        this.musicCollection = musicCollection;

        this.albumSize = albumSize > 0 ? albumSize : dp(160);

        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setLayoutParams(new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        imageView = new UrlImageView(context);
        LayoutParams imageParams = new LinearLayout.LayoutParams(this.albumSize, this.albumSize, 0);
        imageParams.gravity = Gravity.CENTER;
        imageView.setAspectRatio(1);
        addView(imageView, imageParams);

        addView(new View(context), new LinearLayout.LayoutParams(dp(8), dp(4), 0));

        if (preview == null) addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                ++lifecycleGeneration;
                bindTracksListener();
                registerUpdateNotifier();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                ++lifecycleGeneration;
                refreshPending.set(false);
                if (onChangeUnregister != null) {
                    onChangeUnregister.unregister();
                    onChangeUnregister = null;
                }
                unregisterUpdateNotifier();
            }
        });
        content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        addView(content, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1f));

        row1 = new FlexWrapLayout(context);
        row1.setLineGravity(Gravity.TOP);
        content.addView(row1, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        row2 = new LinearLayout(context);
        row2.setOrientation(HORIZONTAL);
        row2.setBaselineAligned(false);
        row2.setGravity(Gravity.TOP);
        content.addView(row2, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(HORIZONTAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        // Keep the full title width in both the grid and the narrower idle-source sidebar.
        platformIcon = MusicPlatformIcon.prepend(texts, 14);
        LayoutParams textParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        textParams.setMargins(dp(2), dp(2.5f), 0, 0);
        row1.addView(texts, textParams);
        if (preview != null) {
            TextView metadata = new TextView(context);
            metadata.setTextSize(Theme.TEXT_SIZE_NORMAL);
            metadata.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            metadata.setText(buildCountText(preview.metadata(), preview.iconPath()));
            texts.addView(metadata, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0));
        } else if (musicCollection instanceof Playlist playlist) {
            {
                musicTrackCountView = new TextView(context);
                musicTrackCountView.setTextSize(Theme.TEXT_SIZE_NORMAL);
                musicTrackCountView.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                musicTrackCountView.setText(buildCountText(String.valueOf(playlist.getMusicTrackCount()), playlistIcon(playlist)));
                LayoutParams params1 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0);
                params1.setMargins(0, 0, dp(8), 0);
                texts.addView(musicTrackCountView, params1);
            }
            {
                playedCountView = new TextView(context);
                playedCountView.setTextSize(Theme.TEXT_SIZE_NORMAL);
                playedCountView.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                playedCountView.setText(buildCountText(indi.mopelotus.musichud.client.utils.CountFormatter.formatCount(playlist.getDisplayPlayedCount()), ICON_AUDIO_LINES));
                texts.addView(playedCountView, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0));
            }
        } else if (musicCollection instanceof Album album) {
            {
                musicTrackCountView = new TextView(context);
                musicTrackCountView.setTextSize(Theme.TEXT_SIZE_NORMAL);
                musicTrackCountView.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                musicTrackCountView.setText(buildCountText(String.valueOf(album.getMusicTrackCount()), ICON_DISC_ALBUM));
                LayoutParams params1 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0);
                params1.setMargins(0, 0, dp(8), 0);
                texts.addView(musicTrackCountView, params1);
            }
            String type = album.getType();
            if (!type.isBlank()) {
                albumTypeView = new TextView(context);
                albumTypeView.setTextSize(Theme.TEXT_SIZE_NORMAL);
                albumTypeView.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                albumTypeView.setText(buildCountText(mappedAlbumType(type), ICON_LAYOUT_GRID));
                texts.addView(albumTypeView, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 0));
            }
        }
        row1.addView(new View(context), new LayoutParams(WRAP_CONTENT, MATCH_PARENT, 1));
        buttons = new LinearLayout(context);
        buttons.setOrientation(HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams buttonParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        buttonParams.setMargins(dp(-2), 0, 0, 0);
        row1.addView(buttons, buttonParams);
        InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(0)
                .cornerRadius(dp(4))
                .padding(new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)))
                .build();
        if (preview == null) {
            ToggleSubscribeButton toggleSubscribeButton = new ToggleSubscribeButton(context);
            backgroundFactory.applyBackgroundTo(toggleSubscribeButton);
            buttons.addView(toggleSubscribeButton, new LayoutParams(row2.dp(22), row2.dp(22), 0));
            if (musicCollection instanceof Playlist playlist) {
                Profile currentProfile = Profile.getCurrent();
                if (currentProfile == null || currentProfile.equals(Profile.ANONYMOUS)
                        || playlist.getCreator().getUserId() == currentProfile.getUserId()) {
                    toggleSubscribeButton.setVisibility(GONE);
                } else {
                    var subscribeState = MusicService.getInstance().getPlaylistSubscribeState(playlist);
                    toggleSubscribeButton.bindState(subscribeState);
                }
            } else if (musicCollection instanceof Album album) {
                var subscribeState = MusicService.getInstance().getAlbumSubscribeState(album);
                toggleSubscribeButton.bindState(subscribeState);
            }
        }

        nameView = new TextView(context);
        nameView.setTextSize(Theme.TEXT_SIZE_NORMAL);
        nameView.setTextColor(Theme.NORMAL_TEXT_COLOR);
        nameView.setSingleLine(false);
        nameView.setMaxLines(4);
        nameView.setMinLines(2);
        isPrivatePlaylistToUser =
                musicCollection instanceof Playlist playlist && playlist.getPrivacy() == Privacy.PRIVATE
                        && !playlist.getCreator().equals(ProfileConfigData.getInstance().getProfile());
        LayoutParams params1 = new LayoutParams(0, WRAP_CONTENT, 1);
        params1.setMargins(dp(2), 0, dp(2), 0);
        row2.addView(nameView, params1);

        if (preview != null) {
            applyCorner();
            applyContentMetrics();
            imageView.loadUrl(preview.coverUrl() == null || preview.coverUrl().isBlank() ? MusicHud.ICON_BASE64 : preview.coverUrl());
            nameView.setText(preview.name());
            setFocusable(true);
            return;
        }

        LocalPlayer localPlayer = Minecraft.getInstance().player;
        if (pusherInfo == null || pusherInfo.equals(PusherInfo.EMPTY)
                || (localPlayer != null && pusherInfo.getPlayerUUID().equals(localPlayer.getUUID()))) {
            buttons.addView(new IdlePlaySourceWidget(context, musicCollection, dp(22)),
                    new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

            if (musicCollection instanceof Playlist playlist
                    && TuneWeaveClientService.getInstance().supportsFavoriteIntelligence(playlist)) {
                ToggleFavoriteIntelligenceButton intelligenceButton =
                        new ToggleFavoriteIntelligenceButton(context);
                backgroundFactory.applyBackgroundTo(intelligenceButton);
                intelligenceButton.bindPlaylist(playlist);
                buttons.addView(intelligenceButton, new LayoutParams(row2.dp(22), row2.dp(22), 0));
            }
        } else {
            PusherWidget pusherRow = new PusherWidget(context);
            pusherRow.bind(pusherInfo);
            buttons.addView(pusherRow, new LayoutParams(dp(22), dp(22)));
            backgroundFactory.applyBackgroundTo(pusherRow);
        }

        if (!isPrivatePlaylistToUser) {
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> {
                RouterContainer routerContainer = RouterContainer.getInstance();
                if (routerContainer != null) {
                    routerContainer.pushNavigate(
                            new MusicCollectionDetailView(context, this.musicCollection)
                    );
                }
            });

        }
        applyCorner();
        applyContentMetrics();
        refreshCollectionInfo();
    }

    public void setBackgroundPadding(int padding) {
        backgroundPadding = Math.max(0, padding);
        applyCorner();
    }

    public void setImageCornerRadius(int radius) {
        imageCornerRadius = Math.max(0, radius);
        applyCorner();
    }

    private void applyCorner() {
        imageView.setCornerRadius(imageCornerRadius);
        int gap = backgroundPadding;
        if (isPrivatePlaylistToUser) {
            ShapeDrawable background = new ShapeDrawable();
            background.setPadding(gap, gap, gap, gap);
            setBackground(background);
        } else {
            InsetBackgroundFactory.builder().inset(dp(1))
                    .cornerRadius(Math.max(0, imageCornerRadius + gap - dp(1)))
                    .padding(new InsetBackgroundFactory.Padding(gap, gap, gap, gap))
                    .build().applyBackgroundTo(this);
        }
    }

    @Override
    public void setOrientation(int orientation) {
        //noinspection MagicConstant
        super.setOrientation(orientation);
        applyContentMetrics();
    }

    /**
     * Vertical pins the card to the image width so rows wrap instead of widening it; horizontal
     * keeps a wrapping card and lets the content fill at least the image height.
     */
    private void applyContentMetrics() {
        if (content == null) {
            return;
        }
        boolean horizontal = getOrientation() == HORIZONTAL;
        content.setMinimumWidth(horizontal ? 0 : albumSize);
        content.setMinimumHeight(horizontal ? albumSize : dp(54));
        content.removeAllViews();
        if (horizontal) {
            content.addView(row2);
            content.addView(row1);
        } else {
            content.addView(row1);
            content.addView(row2);
        }
        setLayoutParams(new LayoutParams(
                horizontal ? WRAP_CONTENT : albumSize + 2 * (backgroundPadding + dp(1)),
                WRAP_CONTENT));
    }

    private static String playlistIcon(Playlist playlist) {
        return TuneWeaveClientService.getInstance().isFavoritePlaylist(playlist)
                ? "/assets/musichud_tuneweave/textures/gui/icons/heart_filled.png"
                : playlist.isPersonalized() ? "/assets/musichud_tuneweave/textures/gui/icons/radio.png" : ICON_LIST_MUSIC;
    }

    private void bindTracksListener() {
        if (onChangeUnregister != null) onChangeUnregister.unregister();
        long expected = lifecycleGeneration;
        onChangeUnregister = musicCollection.getMusicDetails().registerOnChange(() ->
                MuiModApi.postToUiThread(() -> {
                    if (expected == lifecycleGeneration && isAttachedToWindow()) refreshCollectionInfo();
                }));
    }

    private SpannableString buildCountText(String text, String iconPath) {
        SpannableString spannableText = new SpannableString("  " + text);
        Image icon = ImageUtils.getImageFromResource(iconPath);
        if (icon != null) {
            spannableText.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return spannableText;
    }

    private void refreshCollectionInfo() {
        MusicCollection collection = musicCollection;
        if (collection == null) return;
        imageView.loadUrl(collection.getImageThumbnailUrl(albumSize));
        if (collection instanceof Playlist playlist) {
            musicTrackCountView.setText(buildCountText(String.valueOf(playlist.getMusicTrackCount()), playlistIcon(playlist)));
            if (playedCountView != null) {
                playedCountView.setText(buildCountText(indi.mopelotus.musichud.client.utils.CountFormatter.formatCount(playlist.getDisplayPlayedCount()), ICON_AUDIO_LINES));
            }
        } else if (collection instanceof Album album) {
            musicTrackCountView.setText(buildCountText(String.valueOf(album.getMusicTrackCount()), ICON_DISC_ALBUM));
            if (albumTypeView != null) {
                albumTypeView.setText(buildCountText(mappedAlbumType(album.getType()), ICON_LAYOUT_GRID));
            }
        }
        boolean isPrivatePlaylistToUser = collection instanceof Playlist playlist
                && playlist.getPrivacy() == Privacy.PRIVATE
                && !playlist.getCreator().equals(ProfileConfigData.getInstance().getProfile());
        platformIcon.bindCollection(collection);
        nameView.setText(isPrivatePlaylistToUser
                ? I18n.get(MusicHud.MOD_ID + ".text.privatePlaylist")
                : collection.getName());
    }

    private void registerUpdateNotifier() {
        if (updateNotifierUnregister != null) return;
        MusicCollection collection = musicCollection;
        if (collection instanceof Playlist playlist) {
            updateNotifierUnregister = CollectionUpdateNotifier.registerPlaylist(playlist.getId(), this::onCollectionUpdateNotified);
        } else if (collection instanceof Album album) {
            updateNotifierUnregister = CollectionUpdateNotifier.registerAlbum(album.getId(), this::onCollectionUpdateNotified);
        }
    }

    private void unregisterUpdateNotifier() {
        if (updateNotifierUnregister != null) {
            updateNotifierUnregister.unregister();
            updateNotifierUnregister = null;
        }
    }

    private void onCollectionUpdateNotified(boolean operateByRemoteSelf) {
        if (!refreshPending.compareAndSet(false, true)) {
            return;
        }
        MusicCollection collection = musicCollection;
        if (collection == null) {
            refreshPending.set(false);
            return;
        }
        long generation = lifecycleGeneration;
        Object scope = indi.mopelotus.musichud.client.services.music.MusicEntityCache.captureGeneration();
        long id = collection.getId();
        CompletableFuture<? extends MusicCollection> future;
        if (collection instanceof Album) {
            future = MusicService.getInstance().loadAlbumDetail(id, false);
        } else {
            future = MusicService.getInstance().loadPlaylistDetail(id, false);
        }
        future.whenComplete((latest, throwable) -> {
            if (generation != lifecycleGeneration) return;
            refreshPending.set(false);
            if (throwable != null || !MusicCollections.isUsable(latest) || latest.getId() != id) return;
            MuiModApi.postToUiThread(() -> {
                if (generation != lifecycleGeneration || !isAttachedToWindow()
                        || scope != indi.mopelotus.musichud.client.services.music.MusicEntityCache.captureGeneration()) return;
                if (latest != musicCollection) {
                    musicCollection = latest;
                    bindTracksListener();
                }
                refreshCollectionInfo();
            });
        });
    }

    private String mappedAlbumType(String type) {
        return switch (type) {
            case "专辑" -> I18n.get(MusicHud.MOD_ID +".text.album.type.album");
            case "EP" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.ep");
            case "Single" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.single");
            case "精选集" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.compilation");
            default -> type;
        };
    }
}
