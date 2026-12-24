package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.*;
import icyllis.modernui.text.style.ImageSpan;
import icyllis.modernui.view.ViewGroup;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.user.Profile;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.UnconfirmedFavoriteWrite;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.client.ui.AsyncCollectionMutation;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.utils.CollectionUpdateNotifier;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.SequencedSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MusicCollectionDetailView extends FrameLayout implements RouterContainer.RouteAware {
    private static final MusicService musicService = MusicService.getInstance();
    private static final int COVER_SIZE = 1024;
    private static final int BAR_MARGIN = 12;
    private static final int BAR_CORNER_RADIUS = 16;
    private static final int PANEL_WIDTH_DP = 280;
    private static final int PANEL_PADDING_DP = 20;
    private static final int PANEL_MARGIN_DP = 12;
    private static final int PANEL_GAP_DP = 12;
    private static final int PANEL_WIDTH = PANEL_WIDTH_DP + PANEL_PADDING_DP * 2;
    private static final int LIST_RIGHT_INSET = PANEL_WIDTH + PANEL_MARGIN_DP + PANEL_GAP_DP;
    private static final String ICON_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/list_music.png";
    private static final String ICON_LIKE_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/heart_filled.png";
    private static final String ICON_RECOMMEND_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/radio.png";
    private static final String ICON_DISC_ALBUM = "/assets/musichud_tuneweave/textures/gui/icons/disc_album.png";
    private static final String ICON_AUDIO_LINES = "/assets/musichud_tuneweave/textures/gui/icons/audio_lines.png";
    private final LinearLayout topBar;
    private final ScrollView scrollView;
    private final ProgressBar progressBar;
    private final VirtualizedListLayout<MusicDetail, MusicListItem> tracksListView;
    private final DetailFilter<MusicDetail> filter;
    private final TextView noMatches;
    private final UrlImageView imageView;
    private final TextView typeText;
    private final TextView nameView;
    private final TextView musicTrackCountView;
    private final TextView playedCountView;
    private final LinearLayout statsRow;
    private final TextView extraInfo;
    private final AtomicBoolean syncPending = new AtomicBoolean();
    private final int imageSize = dp(PANEL_WIDTH_DP);
    private MusicCollection musicCollection;
    private Unregister tracksSyncUnregister = null;
    private Unregister updateNotifierUnregister = null;
    private String currentCoverUrl = null;
    private long collectionId = -1;
    private boolean albumCollection = false;
    private boolean routeActive;
    private final boolean editablePlaylist;
    private final CallbackGeneration callbacks = new CallbackGeneration();
    private long viewGeneration;
    private boolean detached;
    private boolean loadFailed;
    private boolean detailComplete;
    private Object detailScope;
    private final AsyncCollectionMutation edits = new AsyncCollectionMutation();

    public MusicCollectionDetailView(Context context, MusicCollection musicCollection) {
        this(context, musicCollection, false);
    }

    public MusicCollectionDetailView(Context context, MusicCollection musicCollection, boolean editablePlaylist) {
        super(context);
        this.musicCollection = musicCollection;
        this.editablePlaylist = editablePlaylist;

        // The list fills the page and scrolls underneath the floating bar, so it is added first.
        tracksListView = new VirtualizedListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
            public long idOf(MusicDetail track) { return track.getId(); }
            public MusicListItem createItem(ViewGroup parent) { return createTrackItem(context); }
            public void clearItem(MusicListItem item) { item.clearData(); }
            public void bindItem(MusicListItem item, MusicDetail track) {
                item.bindData(track);
                setItemEditingEnabled(item);
            }
            public long boundIdOf(MusicListItem item) {
                return item.getMusicDetail() == null ? -1 : item.getMusicDetail().getId();
            }
        });
        tracksListView.setItemTransition(StagedLayoutTransition.standard());
        tracksListView.setDefaultItemHeight(dp(MusicListItem.imageSize));
        tracksListView.setRevealMode(VirtualizedListLayout.RevealMode.TOGETHER);
        scrollView = new ScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scrollView.setClipToPadding(false);
        scrollView.addView(tracksListView, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                updateVirtualWindow());
        scrollView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateVirtualWindow());
        scrollView.post(this::updateVirtualWindow);
        LayoutParams params = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
        params.setMargins(dp(2), 0, dp(2), 0);
        addView(scrollView, params);

        noMatches = new TextView(context);
        noMatches.setText(I18n.get(MusicHud.MOD_ID + ".text.filterNoMatches"));
        noMatches.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        noMatches.setVisibility(GONE);
        LayoutParams params1 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER);
        params1.setMargins(0, 0, dp(PANEL_WIDTH + PANEL_MARGIN_DP) / 2, 0);
        addView(noMatches, params1);
        filter = new DetailFilter<>(scrollView, tracksListView, DetailSearchIndex::track, this::displayTracks);

        progressBar = new ProgressBar(context);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        progressParams.setMargins(0, dp(32), dp(LIST_RIGHT_INSET), 0);
        addView(progressBar, progressParams);

        LinearLayout infoPanel = new LinearLayout(context);
        infoPanel.setOrientation(LinearLayout.VERTICAL);
        infoPanel.setPadding(dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP));
        PanelStyle.applyDynamically(infoPanel, dp(BAR_CORNER_RADIUS),
                new InsetBackgroundFactory.Padding(0, 0, 0, 0),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);

        imageView = new UrlImageView(context);
        imageView.setCornerRadius(dp(8));
        infoPanel.addView(imageView, new LinearLayout.LayoutParams(MATCH_PARENT, imageSize));
        loadCoverImage();

        nameView = new TextView(context);
        nameView.setTextSize(Theme.TEXT_SIZE_LARGE);
        nameView.setTextColor(Theme.NORMAL_TEXT_COLOR);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        nameParams.setMargins(0, dp(12), 0, 0);
        infoPanel.addView(nameView, nameParams);

        musicTrackCountView = createStatView(context);
        playedCountView = createStatView(context);
        statsRow = new LinearLayout(context);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setBaselineAligned(false);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statsRowParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        statsRowParams.setMargins(0, dp(6), 0, 0);
        infoPanel.addView(statsRow, statsRowParams);
        LinearLayout.LayoutParams musicTrackCountParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        musicTrackCountParams.setMargins(0, 0, dp(12), 0);
        statsRow.addView(musicTrackCountView, musicTrackCountParams);
        statsRow.addView(playedCountView, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        ScrollView extraInfoScroll = new ScrollView(context);
        extraInfoScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        LinearLayout.LayoutParams extraInfoScrollParams = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1);
        extraInfoScrollParams.setMargins(0, dp(12), 0, 0);
        infoPanel.addView(extraInfoScroll, extraInfoScrollParams);

        extraInfo = new TextView(context);
        extraInfo.setTextSize(Theme.TEXT_SIZE_NORMAL);
        extraInfo.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        extraInfoScroll.addView(extraInfo, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(dp(PANEL_WIDTH), MATCH_PARENT);
        panelParams.gravity = Gravity.TOP | Gravity.END;
        panelParams.setMargins(0, dp(64), dp(PANEL_MARGIN_DP), dp(PANEL_MARGIN_DP));
        addView(infoPanel, panelParams);

        topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setClickable(true);

        InsetBackgroundFactory buttonBackgroundFactory = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(dp(1))
                .cornerRadius(dp(14))
                .build();
        {
            ImageButton backButton = new ImageButton(context);
            Tooltip.attach(backButton, I18n.get(MusicHud.MOD_ID + ".button.back"));
            Image backIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png");
            if (backIcon != null) {
                backButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                backButton.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), backIcon, dp(16), dp(16)));
            }
            backButton.setOnClickListener(view -> {
                RouterContainer routerContainer = RouterContainer.getInstance();
                if (routerContainer != null) {
                    routerContainer.popNavigate();
                }
            });
            buttonBackgroundFactory.applyBackgroundTo(backButton);
            actions.addView(backButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }

        typeText = new TextView(context);
        typeText.setTextSize(Theme.TEXT_SIZE_LARGE);
        typeText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        typeText.setSingleLine();
        typeText.setEllipsize(TextUtils.TruncateAt.END);
        typeText.setMaxWidth(dp(320));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        titleParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(typeText, titleParams);

        {
            ImageButton refreshButton = new ImageButton(context);
            buttonBackgroundFactory.applyBackgroundTo(refreshButton);
            Tooltip.attach(refreshButton, I18n.get(MusicHud.MOD_ID + ".button.refresh"));
            refreshButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Image refreshIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/rotate_cw.png");
            if (refreshIcon != null) {
                refreshButton.setImageDrawable(new InsetDrawable(
                        new ScaledImageDrawable(getContext().getResources(), refreshIcon, dp(12), dp(16)), dp(3)));
            }
            refreshButton.setOnClickListener(view -> refreshData(!loadFailed));
            actions.addView(refreshButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        {
            ToggleSubscribeButton toggleSubscribeButton = new ToggleSubscribeButton(context);
            buttonBackgroundFactory.applyBackgroundTo(toggleSubscribeButton);
            actions.addView(toggleSubscribeButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
            if (musicCollection instanceof Playlist playlist) {
                Profile current = Profile.getCurrent();
                if (current == null || current.equals(Profile.ANONYMOUS) || playlist.getCreator().getUserId() == current.getUserId()) {
                    toggleSubscribeButton.setVisibility(GONE);
                } else {
                    var subscribeState = musicService.getPlaylistSubscribeState(playlist);
                    toggleSubscribeButton.bindState(subscribeState);
                }
            } else if (musicCollection instanceof Album album) {
                var subscribeState = musicService.getAlbumSubscribeState(album);
                toggleSubscribeButton.bindState(subscribeState);
            }
        }
        {
            var idlePlaySourceWidget = new IdlePlaySourceWidget(context, this.musicCollection, dp(40));
            actions.addView(idlePlaySourceWidget, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }
        if (musicCollection instanceof Playlist playlist
                && TuneWeaveClientService.getInstance().supportsFavoriteIntelligence(playlist)) {
            ToggleFavoriteIntelligenceButton intelligence = new ToggleFavoriteIntelligenceButton(context);
            buttonBackgroundFactory.applyBackgroundTo(intelligence);
            intelligence.bindPlaylist(playlist);
            actions.addView(intelligence, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }

        topBar.addView(actions, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        DetailSearchBox search = new DetailSearchBox(context, filter::setQuery);
        search.setMinimumWidth(dp(284));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(44));
        searchParams.setMargins(dp(8), 0, 0, 0);
        topBar.addView(search, searchParams);
        PanelStyle.applyDynamically(actions, dp(BAR_CORNER_RADIUS),
                new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        FrameLayout.LayoutParams topBarParams = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        topBarParams.gravity = Gravity.TOP;
        topBarParams.setMargins(0, dp(BAR_MARGIN), 0, dp(BAR_MARGIN));
        // Added last: its backdrop blur samples the content recorded underneath.
        addView(topBar, topBarParams);

        updateHeader(musicCollection);

        if (musicCollection instanceof Playlist playlist) {
            collectionId = playlist.getId();
            albumCollection = false;
        } else if (musicCollection instanceof Album album) {
            collectionId = album.getId();
            albumCollection = true;
        }

        refreshData(false);
    }

    /**
     * The list inset equals the space the bar and the info panel occupy, which is only known after
     * measure for the bar. Applying it before laying children out keeps the first frame correct.
     */
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        int topInset = lp.topMargin + topBar.getMeasuredHeight() + lp.bottomMargin;
        int rightInset = dp(LIST_RIGHT_INSET);
        if (scrollView.getPaddingTop() != topInset || scrollView.getPaddingRight() != rightInset) {
            scrollView.setPadding(0, topInset, rightInset, 0);
        }
        super.onLayout(changed, left, top, right, bottom);
    }

    private void updateVirtualWindow() {
        int viewport = scrollView.getHeight();
        if (viewport <= 0) {
            return;
        }
        // The list is laid out below the bar, so shift the window up by that inset to keep the
        // content covered by the bar realized (it is what the bar's blur samples).
        tracksListView.updateWindow(scrollView.getScrollY() - scrollView.getPaddingTop(), viewport);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (detached) {
            detached = false;
            refreshData(false);
        }
        registerUpdateNotifier();
        setArtwork(musicCollection.getImageThumbnailUrl(COVER_SIZE));
    }

    private void registerUpdateNotifier() {
        if (updateNotifierUnregister != null || collectionId < 0) return;
        long generation = viewGeneration;
        Runnable notified = () -> {
            if (callbacks.isCurrent(generation)) onCollectionUpdateNotified(generation);
        };
        updateNotifierUnregister = albumCollection
                ? CollectionUpdateNotifier.registerAlbum(collectionId, notified)
                : CollectionUpdateNotifier.registerPlaylist(collectionId, notified);
    }

    private void onCollectionUpdateNotified(long generation) {
        // Path 1: list sync from cache (instant, no network round-trip, never
        // overrides the local optimistic state with an in-flight server state)
        callbacks.post(MuiModApi::postToUiThread, generation, () -> {
            if (!isAttachedToWindow()) return;
            MusicCollection latest = albumCollection
                    ? MusicEntityCache.getAlbum(collectionId)
                    : MusicEntityCache.getPlaylist(collectionId);
            if (latest != null && latest != musicCollection) {
                musicCollection = latest;
                unregisterTracksSync();
                registerTracksSync(latest);
            }
            updateHeader(musicCollection);
            syncTracksView();
        });
        // Path 2: cover refresh from network (latest URL only)
        CompletableFuture<? extends MusicCollection> future;
        if (albumCollection) {
            future = musicService.loadAlbumDetail(collectionId, true);
        } else {
            future = musicService.loadPlaylistDetail(collectionId, true);
        }
        future.whenComplete((latest, throwable) -> {
            if (throwable != null || latest == null) return;
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                if (!isAttachedToWindow()) return;
                String newCoverUrl = latest.getImageThumbnailUrl(imageSize);
                if (!Objects.equals(currentCoverUrl, newCoverUrl)) {
                    currentCoverUrl = newCoverUrl;
                    setArtwork(latest.getImageThumbnailUrl(1024));
                    imageView.loadUrl(newCoverUrl);
                }
            });
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        MinecraftBackgroundView.clearArtworkOverride(this);
        detached = true;
        viewGeneration = callbacks.next();
        syncPending.set(false);
        unregisterTracksSync();
        if (updateNotifierUnregister != null) {
            updateNotifierUnregister.unregister();
            updateNotifierUnregister = null;
        }
    }

    private void updateHeader(MusicCollection collection) {
        String type = I18n.get(collection.getNameI18nKey());
        String albumType = collection instanceof Album album ? mappedAlbumType(album.getType()) : "";
        typeText.setText(albumType.isBlank() || albumType.equals(type) ? type : type + " - " + albumType);
        nameView.setText(collection.getName());
        setArtwork(collection.getImageThumbnailUrl(1024));
        playedCountView.setVisibility(collection instanceof Playlist playlist && playlist.getDisplayPlayedCount() >= 0 ? VISIBLE : GONE);
        if (collection instanceof Playlist playlist) {
            extraInfo.setText(playlist.getDescription());
            if (playedCountView != null) {
                SpannableString text = new SpannableString("  " + indi.mopelotus.musichud.client.utils.CountFormatter.formatCount(playlist.getDisplayPlayedCount()));
                Image icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/audio_lines.png");
                if (icon != null) text.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                playedCountView.setText(text);
            }
        } else if (collection instanceof Album album) {
            String company = album.getCompany();
            String artists = album.getArtists().stream().map(Artist::getName).collect(Collectors.joining(" / "));
            String alias = String.join(" | ", album.getAlias());
            extraInfo.setText((company.isBlank() ? "" : company + "\n") + artists + (alias.isBlank() ? "" : "\n" + alias)
                    + (album.getDescription().isBlank() ? "" : "\n" + album.getDescription()));
        }
        extraInfo.setVisibility(extraInfo.getText().toString().isBlank() ? GONE : VISIBLE);
        if (collection instanceof Playlist playlist) updatePlaylistTrackCountView(playlist);
        else if (collection instanceof Album album) updateAlbumTrackCountView(album);
        statsRow.setVisibility(musicTrackCountView.getVisibility() == VISIBLE
                || playedCountView.getVisibility() == VISIBLE ? VISIBLE : GONE);
    }

    private void updatePlaylistTrackCountView(Playlist playlist) {
        musicTrackCountView.setVisibility(playlist.getMusicTrackCount() >= 0 ? VISIBLE : GONE);
        SpannableString text = new SpannableString("  " + playlist.getMusicTrackCount());
        String iconPath = TuneWeaveClientService.getInstance().isFavoritePlaylist(playlist) ? "heart_filled.png" : playlist.isPersonalized() ? "radio.png" : "list_music.png";
        Image icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + iconPath);
        if (icon != null) {
            ImageSpan iconSpan = ImageUtils.getIconSpan(icon);
            text.setSpan(iconSpan, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        musicTrackCountView.setText(text);
    }

    private void updateAlbumTrackCountView(Album album) {
        int musicTrackCount = Math.max(album.getMusicTrackCount(), album.getMusicDetails().size());
        if (musicTrackCount <= 0) {
            musicTrackCountView.setVisibility(GONE);
            return;
        }
        musicTrackCountView.setVisibility(VISIBLE);
        SpannableString text = new SpannableString("  " + musicTrackCount);
        Image icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/disc_album.png");
        if (icon != null) {
            ImageSpan iconSpan = ImageUtils.getIconSpan(icon);
            text.setSpan(iconSpan, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        musicTrackCountView.setText(text);
    }

    private void refreshData(boolean ignoreCache) {
        loadFailed = false;
        detailComplete = false;
        Object loadingScope = detailScope = MusicEntityCache.captureGeneration();
        long generation = viewGeneration = callbacks.next();
        unregisterTracksSync();
        if (updateNotifierUnregister != null) {
            updateNotifierUnregister.unregister();
            updateNotifierUnregister = null;
        }
        if (isAttachedToWindow()) registerUpdateNotifier();
        Context context = getContext();
        filter.replace(List.of());
        syncPending.set(false);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(true);
        // Keep an already materialized partial/complete snapshot interactive while the
        // detail request fills missing pages. The request below remains authoritative.
        Collection<MusicDetail> cachedTracks = musicCollection.getMusicDetails();
        showTracks(cachedTracks.stream().filter(Objects::nonNull)
                .filter(track -> track != MusicDetail.NONE).toList());
        if (!cachedTracks.isEmpty()) {
            progressBar.setVisibility(GONE);
            registerTracksSync(musicCollection);
        }
        MusicService.getInstance().loadMoreMusicOfCollection(musicCollection, ignoreCache, partial ->
                callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                    if (loadingScope != MusicEntityCache.captureGeneration()) return;
                    this.musicCollection = partial;
                    updateHeader(partial);
                    if (!partial.getMusicDetails().isEmpty()) progressBar.setVisibility(GONE);
                    registerTracksSync(partial);
                    syncTracksList(partial.getMusicDetails());
                    if (musicTrackCountView != null) {
                        if (partial instanceof Playlist playlist) updatePlaylistTrackCountView(playlist);
                        else if (partial instanceof Album album) updateAlbumTrackCountView(album);
                    }
                }))
                .thenAcceptAsync(result -> {
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                if (loadingScope != MusicEntityCache.captureGeneration()) return;
                Collection<MusicDetail> musicDetails = result.musicDetails();
                MusicCollection musicCollection1 = result.musicCollection();
                this.musicCollection = musicCollection1;
                updateHeader(musicCollection1);
                detailComplete = true;
                currentCoverUrl = musicCollection1.getImageThumbnailUrl(imageSize);
                this.imageView.loadUrl(currentCoverUrl);
                if (musicTrackCountView != null) {
                    if (musicCollection1 instanceof Album album) {
                        updateAlbumTrackCountView(album);
                    } else if (musicCollection1 instanceof Playlist playlist){
                        updatePlaylistTrackCountView(playlist);
                    }
                }
                progressBar.setVisibility(View.GONE);
                showTracks(new ArrayList<>(musicDetails));
                updateTrackWindow();
                updateEditingEnabled();
                unregisterTracksSync();
                registerTracksSync(musicCollection1);
            });
        }, MusicHud.EXECUTOR).exceptionally(error -> {
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                loadFailed = true;
                progressBar.setVisibility(View.GONE);
                ToastUtil.show(Toast.makeText(context,
                        I18n.get(MusicHud.MOD_ID + ".button.loadingError"), Toast.LENGTH_SHORT));
            });
            return null;
        });
    }

    private void unregisterTracksSync() {
        if (tracksSyncUnregister != null) {
            tracksSyncUnregister.unregister();
            tracksSyncUnregister = null;
        }
    }

    private void registerTracksSync(MusicCollection collection) {
        unregisterTracksSync();
        SequencedSet<MusicDetail> musicDetails = collection.getMusicDetails();
        if (!(musicDetails instanceof ObservableSequencedSet<MusicDetail> tracks)) {
            return;
        }
        long generation = viewGeneration;
        tracksSyncUnregister = tracks.registerOnChange(() -> scheduleTracksSync(generation));
    }

    private void scheduleTracksSync(long generation) {
        if (callbacks.isCurrent(generation) && syncPending.compareAndSet(false, true)) {
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                syncPending.set(false);
                syncTracksView();
            });
        }
    }

    private void syncTracksView() {
        MusicCollection collection = musicCollection;
        if (collection == null) return;
        SequencedSet<MusicDetail> musicDetails = collection.getMusicDetails();
        if (musicDetails instanceof ObservableSequencedSet<MusicDetail> tracks) {
            syncTracksList(tracks);
        }
        String newCoverUrl = collection.getImageThumbnailUrl(imageSize);
        if (!Objects.equals(currentCoverUrl, newCoverUrl)) {
            currentCoverUrl = newCoverUrl;
            setArtwork(collection.getImageThumbnailUrl(1024));
            imageView.loadUrl(newCoverUrl);
        }
    }

    private void updateTrackWindow() {
        tracksListView.updateWindow(scrollView.getScrollY() - scrollView.getPaddingTop(), scrollView.getHeight());
    }

    private void syncTracksList(ObservableSequencedSet<MusicDetail> tracks) {
        showTracks(tracks.snapshot());
        updateTrackWindow();
    }

    private void showTracks(List<MusicDetail> tracks) {
        filter.replace(tracks);
    }

    private void displayTracks(List<MusicDetail> tracks, boolean filterChanged) {
        noMatches.setVisibility(tracks.isEmpty() && !filter.query().isBlank() ? VISIBLE : GONE);
        tracksListView.syncItems(tracks, filterChanged);
        updateTrackWindow();
    }

    private TextView createStatView(Context context) {
        TextView view = new TextView(context);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        return view;
    }

    private void loadCoverImage() {
        String url = musicCollection.getImageThumbnailUrl(COVER_SIZE);
        if (!url.isBlank()) {
            currentCoverUrl = url;
            imageView.loadUrl(url, imageSize, imageSize);
        }
    }

    private void setArtwork(String url) {
        if (routeActive) MinecraftBackgroundView.setArtworkOverride(this, url);
    }

    @Override public void onRoutePushed() {
        routeActive = true;
        setArtwork(musicCollection.getImageThumbnailUrl(COVER_SIZE));
    }

    @Override public void onRoutePopped() {
        routeActive = false;
        detached = true;
        viewGeneration = callbacks.next();
        filter.dispose();
        MinecraftBackgroundView.clearArtworkOverride(this);
    }

    private MusicListItem createTrackItem(Context context) {
        var musicLayout = new MusicListItem(context);
        musicLayout.setShowPusherInfo(false);
        InsetBackgroundFactory background = InsetBackgroundFactory.builder()
                .cornerRadius(dp(12))
                .inset(dp(1))
                .padding(new InsetBackgroundFactory.Padding(dp(4), dp(4), dp(4), dp(4))).build();
        background.applyBackgroundTo(musicLayout);

        musicLayout.setClickable(true);
        musicLayout.setOnClickListener(view -> {
            MusicDetail musicDetail = musicLayout.getMusicDetail();
            if (musicDetail == null || detached) return;
            QueueSubmissionFeedback.submit(view,
                    musicDetail.withPlaybackSource(PlaybackSource.from(this.musicCollection, "MANUAL")));
        });
        if (editablePlaylist && musicCollection instanceof Playlist) {
            musicLayout.getButtonsLayout().addView(trackOrderButton(context, 90, ".button.moveUp",
                    v -> moveTrack(musicLayout, -1)), new LinearLayout.LayoutParams(dp(32), dp(40)));
            musicLayout.getButtonsLayout().addView(trackOrderButton(context, -90, ".button.moveDown",
                    v -> moveTrack(musicLayout, 1)), new LinearLayout.LayoutParams(dp(32), dp(40)));
            ImageButton remove = new ImageButton(context);
            remove.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Image trash = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/trash_2.png");
            if (trash != null) {
                remove.setImageDrawable(new ScaledImageDrawable(context.getResources(), trash, dp(16), dp(16)));
            }
            Tooltip.attach(remove, I18n.get(MusicHud.MOD_ID + ".button.remove"));
            InsetBackgroundFactory.builder().cornerRadius(dp(4)).inset(dp(2))
                    .build().applyBackgroundTo(remove);
            remove.setOnClickListener(v -> removeTrack(musicLayout));
            musicLayout.getButtonsLayout().addView(remove, new LinearLayout.LayoutParams(dp(36), dp(40)));
            setItemEditingEnabled(musicLayout);
        }
        return musicLayout;
    }

    private ImageButton trackOrderButton(Context context, float rotation, String tooltipKey,
                                         OnClickListener listener) {
        ImageButton button = new ImageButton(context);
        String label = I18n.get(MusicHud.MOD_ID + tooltipKey);
        Tooltip.attach(button, label);
        button.setContentDescription(label);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image arrow = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png");
        if (arrow != null) {
            button.setImageDrawable(new ScaledImageDrawable(context.getResources(), arrow, dp(16), dp(16)));
        }
        button.setRotation(rotation);
        InsetBackgroundFactory.builder().cornerRadius(dp(4)).inset(dp(2))
                .build().applyBackgroundTo(button);
        button.setOnClickListener(listener);
        return button;
    }

    private void moveTrack(MusicListItem item, int delta) {
        if (!(musicCollection instanceof Playlist playlist) || !canEditTracks()) return;
        List<MusicDetail> original = List.copyOf(playlist.getMusicDetails());
        int from = original.indexOf(item.getMusicDetail());
        int to = from + delta;
        List<MusicDetail> reordered = new ArrayList<>(original);
        if (from < 0 || to < 0 || to >= reordered.size()) return;
        MusicDetail moved = reordered.remove(from);
        reordered.add(to, moved);
        submitEdit(playlist, original, () -> {
                TuneWeaveClientService.getInstance().reorderPlaylistTracks(playlist, List.copyOf(reordered));
                return reordered;
            }, result -> {
                ObservableSequencedSet<MusicDetail> tracks = new ObservableSequencedSet<>();
                tracks.addAll(result);
                playlist.setTracks(tracks);
                unregisterTracksSync();
                registerTracksSync(playlist);
                syncTracksList(tracks);
        });
    }

    private void removeTrack(MusicListItem item) {
        if (!(musicCollection instanceof Playlist playlist) || !canEditTracks()) return;
        List<MusicDetail> original = List.copyOf(playlist.getMusicDetails());
        MusicDetail track = item.getMusicDetail();
        if (!original.contains(track)) return;
        submitEdit(playlist, original, () -> {
                TuneWeaveClientService.getInstance().modifyPlaylistTracks(playlist, track, false);
                return track;
            }, removed -> {
                if (playlist.getTracks().remove(removed))
                    playlist.setMusicTrackCount(Math.max(0, playlist.getMusicTrackCount() - 1));
                syncTracksList(playlist.getMusicDetails());
                updatePlaylistTrackCountView(playlist);
        });
    }

    private <T> void submitEdit(Playlist playlist, List<MusicDetail> original,
                                java.util.function.Supplier<T> request, Consumer<T> commit) {
        long generation = viewGeneration;
        Object scope = detailScope;
        try {
            var holder = new java.util.concurrent.atomic.AtomicReference<java.util.function.Supplier<T>>();
            MusicEntityCache.publish(scope, () -> holder.set(TuneWeaveClientService.getInstance().prepareRequest(request)));
            var prepared = holder.get();
            edits.submit(MusicHud.EXECUTOR, MuiModApi::postToUiThread,
                    () -> callbacks.isCurrent(generation) && scope == MusicEntityCache.captureGeneration(),
                    prepared, value -> {
                        if (musicCollection == playlist && original.equals(List.copyOf(playlist.getMusicDetails())))
                            MusicEntityCache.publish(scope, () -> commit.accept(value));
                        else refreshData(true);
                    }, error -> {
                        if (UnconfirmedFavoriteWrite.matches(error)) {
                            ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".text.favoriteUnconfirmed"));
                            refreshData(true);
                        } else ToastUtil.show(Toast.makeText(getContext(),
                                I18n.get(MusicHud.MOD_ID + ".button.loadingError"), Toast.LENGTH_SHORT));
                    }, this::updateEditingEnabled);
            updateEditingEnabled();
        } catch (RuntimeException error) {
            updateEditingEnabled();
            ToastUtil.show(Toast.makeText(getContext(), I18n.get(MusicHud.MOD_ID + ".button.loadingError"), Toast.LENGTH_SHORT));
        }
    }

    private void updateEditingEnabled() {
        for (int i = 0; i < tracksListView.getChildCount(); i++)
            if (tracksListView.getChildAt(i) instanceof MusicListItem item) setItemEditingEnabled(item);
    }

    private void setItemEditingEnabled(MusicListItem item) {
        if (!editablePlaylist) return;
        var buttons = item.getButtonsLayout();
        for (int i = 0; i < buttons.getChildCount(); i++) buttons.getChildAt(i).setEnabled(canEditTracks());
    }

    private boolean canEditTracks() {
        return editablePlaylist && detailComplete && !detached && !edits.isBusy()
                && detailScope == MusicEntityCache.captureGeneration();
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
