package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundData;
import indi.mopelotus.musichud.client.ui.render.FluidBackgroundSettings;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;

import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * Loads the artwork of the current track: one download, one decode, explicit ownership via
 * {@link TrackArtwork}. Requests are serialized by {@link CoverRequestGate}; the result is published
 * to {@link BackgroundState}.
 */
public final class CoverImageStore {
    private static volatile CoverImageStore instance;

    private static final int THUMBNAIL_BOX = 128;
    /** Headroom so the GPU only downscales. */
    private static final float SOURCE_HEADROOM = 1.5f;
    private static final int BACKGROUND_BOX = FluidBackgroundSettings.COVER_TARGET_MAX_LONG_EDGE;

    private final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private final CoverRequestGate<MusicDetail> coverRequests = new CoverRequestGate<>();
    private volatile int albumArtSourceSize = BACKGROUND_BOX;

    private CoverImageStore() {
    }

    public static CoverImageStore getInstance() {
        if (instance == null) {
            synchronized (CoverImageStore.class) {
                if (instance == null) {
                    instance = new CoverImageStore();
                }
            }
        }
        return instance;
    }

    public long beginRequest() {
        return coverRequests.begin();
    }

    public void invalidate() {
        coverRequests.begin();
    }

    void clear() {
        coverRequests.clear(CoverImageStore::clearArtwork);
    }

    private static void clearArtwork() {
        TrackArtworkStore.getInstance().publish(null);
        BackgroundState.getInstance().reset();
    }

    public void preload(Album album) {
        // Only the raw bytes are worth prefetching; the textures belong to TrackArtwork.
        ImageUtils.prefetchBytes(album.getPicUrl());
    }

    /** Promotes the artwork to the display-size bucket. */
    public void setSourceSize(int displayLongEdgePx,
                              Predicate<MusicDetail> currentTrack) {
        if (displayLongEdgePx <= 0) return;
        int sourceSize = quantizeSourceSize(displayLongEdgePx);
        MusicDetail current;
        long token;
        synchronized (coverRequests) {
            if (albumArtSourceSize == sourceSize) return;
            albumArtSourceSize = sourceSize;
            token = coverRequests.begin();
            current = nowPlayingInfo.getCurrentlyPlayingMusicDetail();
            MusicHud.LOGGER.debug("Album source size {} px", sourceSize);
        }
        if (current != null && current != MusicDetail.NONE) {
            loadAndSwitchAlbumImageWithRetry(current, token, sourceSize, currentTrack);
        }
    }

    /** Power-of-two bucket of the display size, clamped to the background box. */
    static int quantizeSourceSize(int displayLongEdgePx) {
        int wanted = Math.max(1, (int) Math.ceil(displayLongEdgePx * SOURCE_HEADROOM));
        int bucket = Integer.highestOneBit(wanted);
        int box = bucket == wanted ? wanted : bucket << 1;
        return Math.clamp(box, BACKGROUND_BOX, ImageUtils.CANONICAL_MAX);
    }

    public void load(MusicDetail musicDetail, long token,
                     Predicate<MusicDetail> currentTrack) {
        loadAndSwitchAlbumImageWithRetry(
                musicDetail, token, albumArtSourceSize, currentTrack);
    }

    private void loadAndSwitchAlbumImageWithRetry(MusicDetail musicDetail, long token,
                                                  int sourceSize,
                                                  Predicate<MusicDetail> currentTrack) {
        coverRequests.runIfCurrent(token, () -> currentTrack.test(musicDetail), () -> {
            CompletableFuture<Void> future = loadAlbumImage(
                    musicDetail, token, sourceSize, currentTrack);
            future.exceptionallyAsync(e -> {
                if (!publish(musicDetail, token, currentTrack, null)) return null;
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                // Admission and launch share the publication lock; replacement cannot slip between them.
                loadAndSwitchAlbumImageWithRetry(
                        musicDetail, token, sourceSize, currentTrack);
                return null;
            }, MusicHud.EXECUTOR);
        });
    }

    private CompletableFuture<Void> loadAlbumImage(MusicDetail musicDetail, long token,
                                                   int sourceSize,
                                                   Predicate<MusicDetail> currentTrack) {
        String url = musicDetail.getAlbum().getPicUrl();
        if (sourceSize <= 0 || url == null || url.isBlank()) {
            publish(musicDetail, token, currentTrack, null);
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture
                .supplyAsync(() -> TrackArtwork.load(url, THUMBNAIL_BOX, BACKGROUND_BOX, sourceSize),
                        MusicHud.EXECUTOR)
                .thenAccept(artwork -> publish(musicDetail, token, currentTrack, artwork));
    }

    private boolean publish(MusicDetail track, long token, Predicate<MusicDetail> currentTrack,
                            TrackArtwork artwork) {
        boolean accepted = coverRequests.publishIfCurrent(token, () -> currentTrack.test(track),
                track, artwork != null, () -> {
                    if (artwork == null) {
                        clearArtwork();
                        return;
                    }
                    TrackArtworkStore.getInstance().publish(artwork);
                    BackgroundState.getInstance().startTransition(new BackgroundData(artwork.images()));
                });
        if (!accepted && artwork != null) artwork.close();
        return accepted;
    }
}
