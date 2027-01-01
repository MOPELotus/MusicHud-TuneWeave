package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.user.Profile;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.UnconfirmedFavoriteWrite;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.client.ui.AsyncCollectionMutation;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.CountFormatter;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.interfaces.IClientMusicService;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.utils.CollectionUpdateNotifier;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MusicCollectionDetailView extends LibraryDetailPane {
    private static final MusicService musicService = MusicService.getInstance();
    private static final int COVER_SIZE = 1024;
    private static final String ICON_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/list_music.png";
    private static final String ICON_LIKE_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/heart_filled.png";
    private static final String ICON_RECOMMEND_LIST_MUSIC = "/assets/musichud_tuneweave/textures/gui/icons/radio.png";
    private static final String ICON_DISC_ALBUM = "/assets/musichud_tuneweave/textures/gui/icons/disc_album.png";
    private static final String ICON_AUDIO_LINES = "/assets/musichud_tuneweave/textures/gui/icons/audio_lines.png";
    private MusicCollection musicCollection;
    private Unregister tracksSyncUnregister = null;
    private Unregister updateNotifierUnregister = null;
    private String currentCoverUrl = null;
    private long collectionId = -1;
    private boolean albumCollection = false;
    private final DetailRouteLifecycle route = new DetailRouteLifecycle(this::startDetail, this::stopDetail);
    private boolean actionsCreated;
    private final boolean editablePlaylist;
    private final Runnable trackCountChanged;
    private final CallbackGeneration callbacks = new CallbackGeneration();
    private long viewGeneration;
    private boolean loadFailed;
    private boolean detailComplete;
    private final Object detailScope = MusicEntityCache.captureGeneration();
    private long notificationGeneration;
    private final AsyncCollectionMutation edits = new AsyncCollectionMutation();

    public MusicCollectionDetailView(Context context, MusicCollection musicCollection) {
        this(context, musicCollection, false);
    }

    public MusicCollectionDetailView(Context context, MusicCollection musicCollection, boolean editablePlaylist) {
        this(context, musicCollection, editablePlaylist, () -> {});
    }

    public MusicCollectionDetailView(Context context, MusicCollection musicCollection, boolean editablePlaylist,
                                     Runnable trackCountChanged) {
        super(context);
        this.trackCountChanged = trackCountChanged;
        this.musicCollection = musicCollection;
        this.editablePlaylist = editablePlaylist;

        loadCoverImage(musicCollection);
        updateHeader(musicCollection);
        if (musicCollection instanceof Playlist playlist) {
            collectionId = playlist.getId();
        } else if (musicCollection instanceof Album album) {
            collectionId = album.getId();
            albumCollection = true;
        }
    }

    private void createActions() {
        Context context = getContext();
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
            var idlePlaySourceWidget = new IdlePlaySourceWidget(context, this.musicCollection, dp(40), v -> buttonBackgroundFactory);
            actions.addView(idlePlaySourceWidget, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }
        {
            ImageButton exportButton = new ImageButton(context);
            buttonBackgroundFactory.applyBackgroundTo(exportButton);
            Tooltip.attach(exportButton, I18n.get(MusicHud.MOD_ID + ".button.radioExport"));
            exportButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Image exportIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/upload.png");
            if (exportIcon != null) {
                exportButton.setImageDrawable(new InsetDrawable(
                        new ScaledImageDrawable(getContext().getResources(), exportIcon, dp(12), dp(16)), dp(3)));
            }
            exportButton.setOnClickListener(view -> exportRadio());
            actions.addView(exportButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        if (musicCollection instanceof Playlist playlist
                && TuneWeaveClientService.getInstance().supportsFavoriteIntelligence(playlist)) {
            ToggleFavoriteIntelligenceButton intelligence = new ToggleFavoriteIntelligenceButton(context);
            buttonBackgroundFactory.applyBackgroundTo(intelligence);
            intelligence.bindPlaylist(playlist);
            actions.addView(intelligence, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
    }

    private void exportRadio() {
        if (!route.active() || !accountCurrent()) return;
        if (!detailComplete) {
            ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".text.radioNotReady"));
            return;
        }
        var snapshot = musicCollection.getMusicDetails().snapshot();
        MusicHud.EXECUTOR.execute(() -> {
            try {
                var result = indi.mopelotus.musichud.client.services.tuneweave.RadioExport.write(
                        MusicHud.getConfigDirectory().resolve("musichud-tuneweave/radio-export"), snapshot);
                ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".text.radioExport", result.count(),
                        snapshot.size(), result.file().getFileName().toString()));
            } catch (Exception error) {
                ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".text.radioExportFailed"));
            }
        });
    }

    @Override
    protected void refresh() {
        refreshData(!loadFailed);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        route.setAttached(true);
    }

    private void startDetail() {
        if (!accountCurrent()) return;
        // The idle source widget starts observing the collection when it is built.
        if (!actionsCreated) {
            createActions();
            actionsCreated = true;
        }
        refreshData(false);
        syncBackground();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && changedView == this) {
            syncTracksView();
        }
        if (visibility == VISIBLE && route.active()) {
            syncBackground();
        }
    }

    private void registerUpdateNotifier() {
        if (updateNotifierUnregister != null || collectionId < 0) return;
        long generation = viewGeneration;
        Consumer<Boolean> notified = self -> callbacks.post(MuiModApi::postToUiThread, generation,
                () -> onCollectionUpdateNotified(generation, self));
        updateNotifierUnregister = albumCollection
                ? CollectionUpdateNotifier.registerAlbum(collectionId, notified)
                : CollectionUpdateNotifier.registerPlaylist(collectionId, notified);
    }

    private void onCollectionUpdateNotified(long generation, boolean self) {
        if (!isAttachedToWindow() || !accountCurrent()) return;
        // A TuneWeave write updates its local snapshot before the server cover catches up.
        // A passive cache notification must not supersede a running paginated detail request.
        if (self) {
            MusicCollection cached = albumCollection
                    ? MusicEntityCache.getAlbum(collectionId)
                    : MusicEntityCache.getPlaylist(collectionId);
            if (MusicCollections.isUsable(cached) && cached != musicCollection) {
                musicCollection = cached;
                registerTracksSync(cached);
            }
            syncTracksView();
        } else if (!detailComplete && !loadFailed) {
            return;
        }
        long notification = ++notificationGeneration;
        CompletableFuture<? extends MusicCollection> future;
        try {
            future = albumCollection ? musicService.loadAlbumDetail(collectionId, true)
                    : musicService.loadPlaylistDetail(collectionId, true);
        } catch (RuntimeException unavailable) {
            return;
        }
        future.whenComplete((latest, throwable) -> {
            if (throwable != null || !MusicCollections.isUsable(latest) || latest.getId() != collectionId) return;
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                if (!isAttachedToWindow() || !accountCurrent() || notification != notificationGeneration) return;
                loadCoverImage(latest);
                if (!self) {
                    musicCollection = latest;
                    detailComplete = true;
                    loadFailed = false;
                    registerTracksSync(latest);
                    syncTracksView();
                    updateEditingEnabled();
                }
            });
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        route.setAttached(false);
        super.onDetachedFromWindow();
    }

    private void stopDetail() {
        viewGeneration = callbacks.next();
        unregisterSubscriptions();
        MinecraftBackgroundView.clearArtworkOverride(this);
    }

    private void updateHeader(MusicCollection collection) {
        String typeLabel = I18n.get(collection.getNameI18nKey());
        if (collection instanceof Album album) {
            String albumType = mappedAlbumType(album.getType());
            typeText.setText(albumType.isBlank() || albumType.equals(typeLabel)
                    ? typeLabel
                    : typeLabel + " - " + albumType);
        } else {
            typeText.setText(typeLabel);
        }
        platformIcon.bindCollection(collection);
        nameView.setText(collection.getName());

        musicTrackCountView.setVisibility(GONE);
        playedCountView.setVisibility(GONE);
        this.extraInfo.setVisibility(GONE);

        if (collection instanceof Playlist playlist) {
            int musicTrackCount = playlist.getMusicTrackCount();
            if (musicTrackCount >= 0) {
                String iconPath = TuneWeaveClientService.getInstance().isFavoritePlaylist(playlist)
                        ? ICON_LIKE_LIST_MUSIC : playlist.isPersonalized() ? ICON_RECOMMEND_LIST_MUSIC : ICON_LIST_MUSIC;
                musicTrackCountView.setText(buildIconText(String.valueOf(musicTrackCount), iconPath));
                musicTrackCountView.setVisibility(VISIBLE);
            }
            long playedCount = playlist.getDisplayPlayedCount();
            if (playedCount >= 0) {
                playedCountView.setText(buildIconText(CountFormatter.formatCount(playedCount), ICON_AUDIO_LINES));
                playedCountView.setVisibility(VISIBLE);
            }
            String description = playlist.getDescription();
            if (!description.isBlank()) {
                this.extraInfo.setText(description);
                this.extraInfo.setVisibility(VISIBLE);
            }
        } else if (collection instanceof Album album) {
            int musicTrackCount = Math.max(album.getMusicTrackCount(), album.getMusicDetails().size());
            if (musicTrackCount > 0) {
                musicTrackCountView.setText(buildIconText(String.valueOf(musicTrackCount), ICON_DISC_ALBUM));
                musicTrackCountView.setVisibility(VISIBLE);
            }
            String company = album.getCompany();
            String artists = album.getArtists().stream()
                    .map(Artist::getName)
                    .reduce((a, b) -> a + " / " + b)
                    .orElse("");
            String alias = album.getAlias().stream()
                    .reduce((a, b) -> a + " | " + b)
                    .orElse("");
            String extraInfo = (company.isBlank() ? "" : (company + "\n")) + artists
                    + (alias.isBlank() ? "" : "\n" + alias);
            if (!album.getDescription().isBlank()) {
                extraInfo = extraInfo.isBlank() ? album.getDescription() : extraInfo + "\n" + album.getDescription();
            }
            if (!extraInfo.isBlank()) {
                this.extraInfo.setText(extraInfo);
                this.extraInfo.setVisibility(VISIBLE);
            }
        }
        statsRow.setVisibility(musicTrackCountView.getVisibility() == VISIBLE
                || playedCountView.getVisibility() == VISIBLE ? VISIBLE : GONE);
    }

    private SpannableString buildIconText(String text, String iconPath) {
        SpannableString value = new SpannableString("  " + text);
        Image icon = ImageUtils.getImageFromResource(iconPath);
        if (icon != null) {
            value.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return value;
    }

    private boolean accountCurrent() {
        return detailScope == MusicEntityCache.captureGeneration();
    }

    private void refreshData(boolean ignoreCache) {
        if (!route.active() || !accountCurrent()) return;
        loadFailed = false;
        detailComplete = false;
        long generation = viewGeneration = callbacks.next();
        unregisterSubscriptions();
        registerUpdateNotifier();
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(true);
        // Keep the current snapshot interactive while TuneWeave fills missing pages.
        List<MusicDetail> cachedTracks = musicCollection.getMusicDetails().snapshot().stream()
                .filter(Objects::nonNull).filter(track -> track != MusicDetail.NONE).toList();
        replaceTracks(cachedTracks);
        updateEditingEnabled();
        if (!cachedTracks.isEmpty()) {
            progressBar.setVisibility(GONE);
            registerTracksSync(musicCollection);
        }
        CompletableFuture<IClientMusicService.loadMusicCollectionMoreDataResult> request;
        try {
            request = musicService.loadMoreMusicOfCollection(musicCollection, ignoreCache, partial ->
                    callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                        if (!accountCurrent() || detailComplete || loadFailed || !MusicCollections.isUsable(partial)) return;
                        musicCollection = partial;
                        if (!partial.getMusicDetails().isEmpty()) progressBar.setVisibility(GONE);
                        registerTracksSync(partial);
                        syncTracksView();
                    }));
        } catch (RuntimeException error) {
            request = CompletableFuture.failedFuture(error);
        }
        request.whenComplete((result, throwable) -> callbacks.post(MuiModApi::postToUiThread, generation, () -> {
            if (!accountCurrent()) return;
            progressBar.setVisibility(View.GONE);
            if (throwable != null || result == null || !MusicCollections.isUsable(result.musicCollection())) {
                loadFailed = true;
                ToastUtil.show(I18n.get(MusicHud.MOD_ID
                        + (albumCollection ? ".text.albumLoadFailed" : ".text.playlistLoadFailed")));
                return;
            }
            Collection<MusicDetail> musicDetails = result.musicDetails();
            musicCollection = result.musicCollection();
            detailComplete = true;
            updateHeader(musicCollection);
            loadCoverImage(musicCollection);
            replaceTracks(musicDetails instanceof ObservableSequencedSet<MusicDetail> observable
                    ? observable.snapshot()
                    : new ArrayList<>(musicDetails));
            registerTracksSync(musicCollection);
            updateEditingEnabled();
        }));
    }

    private void unregisterSubscriptions() {
        unregisterTracksSync();
        if (updateNotifierUnregister != null) {
            updateNotifierUnregister.unregister();
            updateNotifierUnregister = null;
        }
    }

    private void unregisterTracksSync() {
        if (tracksSyncUnregister != null) {
            tracksSyncUnregister.unregister();
            tracksSyncUnregister = null;
        }
    }

    private void registerTracksSync(MusicCollection collection) {
        unregisterTracksSync();
        ObservableSequencedSet<MusicDetail> tracks = collection.getMusicDetails();
        long generation = viewGeneration;
        // A racing old listener cannot claim the next subscription's pending update.
        AtomicBoolean syncPending = new AtomicBoolean();
        tracksSyncUnregister = tracks.registerOnChange(() -> scheduleTracksSync(generation, syncPending));
    }

    private void scheduleTracksSync(long generation, AtomicBoolean syncPending) {
        if (callbacks.isCurrent(generation) && syncPending.compareAndSet(false, true)) {
            callbacks.post(MuiModApi::postToUiThread, generation, () -> {
                syncPending.set(false);
                syncTracksView();
            });
        }
    }

    private void syncTracksView() {
        MusicCollection collection = musicCollection;
        if (collection == null || !route.active() || !accountCurrent()) return;
        updateHeader(collection);
        replaceTracks(collection.getMusicDetails().snapshot());
        loadCoverImage(collection);
    }

    private void loadCoverImage(MusicCollection collection) {
        String coverUrl = collection.getImageThumbnailUrl(COVER_SIZE);
        if (coverUrl.isBlank() || Objects.equals(currentCoverUrl, coverUrl)) return;
        currentCoverUrl = coverUrl;
        imageView.loadUrl(coverUrl, imageSize, imageSize);
        syncBackground();
    }

    private void syncBackground() {
        if (route.active() && accountCurrent()) MinecraftBackgroundView.setArtworkOverride(this, currentCoverUrl);
    }

    @Override public void onRoutePushed() {
        route.setPushed(true);
    }

    @Override public void onRoutePopped() {
        route.setPushed(false);
        disposeFilter();
    }

    @Override
    protected MusicListItem createTrackItem(ViewGroup parent) {
        var musicLayout = MusicListFactory.createItem(parent, view -> !route.active() || !accountCurrent(),
                track -> track.withPlaybackSource(PlaybackSource.from(musicCollection, "MANUAL")));
        if (editablePlaylist && musicCollection instanceof Playlist) {
            ImageButton up = musicLayout.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png",
                    I18n.get(MusicHud.MOD_ID + ".button.moveUp"), v -> moveTrack(musicLayout, -1));
            up.setRotation(90);
            ImageButton down = musicLayout.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png",
                    I18n.get(MusicHud.MOD_ID + ".button.moveDown"), v -> moveTrack(musicLayout, 1));
            down.setRotation(-90);
            musicLayout.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/trash_2.png",
                    I18n.get(MusicHud.MOD_ID + ".button.remove"), v -> removeTrack(musicLayout));
        }
        return musicLayout;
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
                registerTracksSync(playlist);
                syncTracksView();
        }, () -> {});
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
                syncTracksView();
        }, trackCountChanged);
    }

    private <T> void submitEdit(Playlist playlist, List<MusicDetail> original,
                                java.util.function.Supplier<T> request, Consumer<T> commit, Runnable onSuccess) {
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
                    }, succeeded -> {
                        updateEditingEnabled();
                        if (succeeded) onSuccess.run();
                    });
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

    @Override
    protected void setItemEditingEnabled(MusicListItem item) {
        if (editablePlaylist) item.setExtraActionsEnabled(canEditTracks());
    }

    private boolean canEditTracks() {
        return editablePlaylist && detailComplete && route.active() && !edits.isBusy()
                && detailScope == MusicEntityCache.captureGeneration();
    }

    private String mappedAlbumType(String type) {
        return switch (type) {
            case "专辑" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.album");
            case "EP" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.ep");
            case "Single" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.single");
            case "精选集" -> I18n.get(MusicHud.MOD_ID + ".text.album.type.compilation");
            default -> type;
        };
    }
}
