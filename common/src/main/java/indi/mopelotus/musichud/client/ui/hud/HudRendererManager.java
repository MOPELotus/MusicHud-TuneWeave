package indi.mopelotus.musichud.client.ui.hud;

import com.mojang.blaze3d.platform.Window;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.interfaces.IClientEventService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.hud.metadata.*;
import indi.mopelotus.musichud.client.ui.hud.renderer.*;
import indi.mopelotus.musichud.client.utils.ui.ColorExtractor;
import indi.mopelotus.musichud.client.utils.PlayerInfoUtil;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudText;
import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.language.I18n;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class HudRendererManager {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static volatile HudRendererManager instance;
    @Getter
    private static volatile boolean loaded = false;
    private final PlayerHeadRenderer PLAYER_HEAD_RENDERER = new PlayerHeadRenderer();
    private final PlayingStatusRenderer PLAYING_STATUS_RENDERER = PlayingStatusRenderer.getInstance();
    private final PlatformIconRenderer PLATFORM_ICON_RENDERER = new PlatformIconRenderer();
    private final ScrollingLyricLineRenderer LYRICS_LINE_RENDERER = new ScrollingLyricLineRenderer();
    private final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private HudRenderContext hudRenderContext = new HudRenderContext();
    private HudRenderContext desktopContext;
    private final HudRenderData hudBaseData = new HudRenderData(new Layout("Base", 0, 0, 0, 0, 0), null);
    private final HudScene scene = new HudScene(this, hudBaseData, PLAYER_HEAD_RENDERER,
            PLATFORM_ICON_RENDERER, LYRICS_LINE_RENDERER);
    private HudText text = HudText.EMPTY;
    private record LyricStyles(ScrollingLyricLineRenderer.Line first, ScrollingLyricLineRenderer.Line second, NowPlayingInfo.PlaybackSnapshot source) {}
    private final indi.mopelotus.musichud.client.ui.TimedUiQueue<LyricStyles> lyrics =
            new indi.mopelotus.musichud.client.ui.TimedUiQueue<>(System::nanoTime,
                    (delay, task) -> CompletableFuture.delayedExecutor(delay, java.util.concurrent.TimeUnit.NANOSECONDS, MusicHud.EXECUTOR).execute(task),
                    task -> Minecraft.getInstance().execute(task),
                    this::publishLyricStyles, 256);
    private final indi.mopelotus.musichud.client.ui.LatestAsyncLoader<BackgroundData> artwork = new indi.mopelotus.musichud.client.ui.LatestAsyncLoader<>(
            task -> Minecraft.getInstance().execute(task),
            task -> CompletableFuture.delayedExecutor(1, java.util.concurrent.TimeUnit.SECONDS, MusicHud.EXECUTOR).execute(task), 3);
    private volatile boolean closed;
    private Logger logger;
    private int albumImageThumbnailSize = -1;
    private volatile boolean idle = true;
    private boolean pendingSwitchToEmpty;
    private final HudVisibilityFade visibilityFade = new HudVisibilityFade();

    private void publishLyricStyles(LyricStyles lines) {
        // TimedUiQueue publishes under its monitor. Never acquire the manager here: playback
        // changes already hold the manager while cancelling that queue.
        synchronized (LYRICS_LINE_RENDERER) {
            var current = nowPlayingInfo.snapshot();
            if (closed || current.musicDetail() != lines.source().musicDetail()
                    || !java.util.Objects.equals(current.startedAt(), lines.source().startedAt())) return;
            LYRICS_LINE_RENDERER.setLines(lines.first(), lines.second());
        }
    }

    protected HudRendererManager() {
        nowPlayingInfo.getLyricLineUpdateListener().add(lyricLine -> {
            if (closed) return;
            var source = nowPlayingInfo.snapshot();
            Duration totalDuration = source.duration();
            long delay = lyricLine == null ? 0 : indi.mopelotus.musichud.client.utils.lyrics.LyricTiming.delayMillis(
                    nowPlayingInfo.getPlayedDuration(), lyricLine.getStartTime());
            {
                String text = lyricLine == null ? "" : lyricLine.getText();
                String translated = lyricLine == null ? "" : lyricLine.getTranslatedText();
                long scrollMillis = -1;
                if (lyricLine != null) {
                    Duration duration = lyricLine.getDuration();
                    if (duration == null && totalDuration != null) duration = totalDuration.minus(lyricLine.getStartTime());
                    if (duration != null) scrollMillis = Math.max(0, (long)(duration.toMillis() * .75));
                }
                lyrics.add(new LyricStyles(
                        new ScrollingLyricLineRenderer.Line(lyricLine, text, Theme.HUD_FADE_COLOR, Theme.HUD_EMPHASIZE_COLOR, scrollMillis),
                        new ScrollingLyricLineRenderer.Line(lyricLine, translated, Theme.HUD_FADE_COLOR, Theme.HUD_FADE_COLOR, scrollMillis), source), delay);
            }
        });
        PLAYER_HEAD_RENDERER.setPlayerSkinSupplier(() -> {
            PlayerInfo pusherPlayerInfo = nowPlayingInfo.getPusherPlayerInfo();
            return PlayerInfoUtil.getPlayerSkin(pusherPlayerInfo);
        });
        updateLayoutFromConfig();
        refreshStyle();
        reset();
        IClientEventService.getInstance().registerClientPlayerJoin(player -> Minecraft.getInstance().execute(() -> {
            MusicDetail playing = nowPlayingInfo.snapshot().musicDetail();
            if (playing == null || playing == MusicDetail.NONE) reset();
        }));
    }

    public static HudRendererManager getInstance() {
        if (instance == null) {
            synchronized (HudRendererManager.class) {
                if (instance == null) {
                    instance = new HudRendererManager();

                    updateStatus(StreamAudioPlayer.Status.IDLE);
                    StreamAudioPlayer.getInstance().getStatusChangeListener().add(HudRendererManager::updateStatus);
                    MusicHud.getConnectStatusListeners().add((connectStatus) -> HudRendererManager.updateStatus(null));
                    loaded = true;
                }
            }
        }
        return instance;
    }

    public static void shutdown() {
        HudRendererManager manager = instance;
        if (manager == null) return;
        synchronized (manager) {
            manager.closed = true;
            manager.lyrics.cancel();
            manager.artwork.cancel();
            manager.LYRICS_LINE_RENDERER.hardClear();
            if (manager.desktopContext != null) manager.desktopContext.releaseBuffers();
        }
    }

    /** Desktop UBOs have their own ownership on the legacy renderer. */
    public static void releaseDesktopBuffers() {
        HudRendererManager manager = instance;
        if (manager == null) return;
        synchronized (manager) {
            if (manager.desktopContext != null) manager.desktopContext.releaseBuffers();
        }
    }

    private static void updateStatus(@Nullable StreamAudioPlayer.Status status) {
        if (instance != null) {
            instance.PLAYING_STATUS_RENDERER.updateStatus(status);
        }
    }

    public HudScene scene() { return scene; }

    public record DesktopSize(int width, int height) {}

    public DesktopSize desktopSize() { return scene.desktopSize(); }

    public synchronized void updateLayoutFromConfig() {
        scene.updateLayoutFromConfig();
    }

    public synchronized void refreshStyle() {
        scene.refreshStyle();
        refreshThumbnailSize();
    }

    private void refreshThumbnailSize() {
        Window window = Minecraft.getInstance().getWindow();
        //noinspection ConstantValue
        if (window != null) {
            // A document can hide the cover while retaining a fluid background. Bucket requests so
            // animated geometry and the editor's preview zoom cannot trigger a download every frame.
            int pixels = Math.clamp((int) Math.ceil(scene.coverSize() * window.getGuiScale()), 64, 1024);
            int thumbnailSize = Integer.highestOneBit(pixels - 1) * 2;
            if (albumImageThumbnailSize != thumbnailSize) {
                albumImageThumbnailSize = thumbnailSize;
                MusicDetail currentlyPlayingMusicDetail = NowPlayingInfo.getInstance().getCurrentlyPlayingMusicDetail();
                if (currentlyPlayingMusicDetail != null && currentlyPlayingMusicDetail != MusicDetail.NONE) {
                    loadAndSwitchAlbumImageWithRetry(currentlyPlayingMusicDetail);
                }
            }
        }
    }

    public synchronized void switchMusic(MusicDetail musicDetail) {
        if (closed) return;
        lyrics.cancel();
        artwork.cancel();
        try {
            boolean wasIdle = idle;
            idle = musicDetail == null || musicDetail.equals(MusicDetail.NONE);
            if (idle) {
                if ((clientConfig.getHideHudWhenNotPlaying() || !clientConfig.getEnable() || !clientConfig.getEnableHud())
                        && (!wasIdle || pendingSwitchToEmpty)) {
                    pendingSwitchToEmpty = true;
                } else {
                    resetContent();
                }
            } else {
                pendingSwitchToEmpty = false;
                PLATFORM_ICON_RENDERER.setPlatform(PlatformIconUtils.platform(musicDetail));
                String artists = musicDetail.getArtists().stream()
                        .map(Artist::getName)
                        .reduce((a, b) -> a + " / " + b)
                        .orElse("");
                text = HudText.track(musicDetail.getName(), artists, musicDetail.getAlbum().getName(),
                        musicDetail.getDurationMillis() / 1000L);
                scene.setText(text);
                LYRICS_LINE_RENDERER.clear();
                loadAndSwitchAlbumImageWithRetry(musicDetail);
            }
        } catch (Exception e) {
            if (logger == null) {
                logger = MusicHud.getLogger(HudRendererManager.class);
            }
            logger.error("While switching music", e);
        }
    }

    private void loadAndSwitchAlbumImageWithRetry(MusicDetail musicDetail) {
        artwork.load(() -> loadAlbumImage(musicDetail), data -> {
            if (musicDetail == nowPlayingInfo.getCurrentlyPlayingMusicDetail()) hudBaseData.getTransitionableBackground().startTransition(data);
        }, error -> {
            if (musicDetail == nowPlayingInfo.getCurrentlyPlayingMusicDetail()) hudBaseData.getTransitionableBackground().startTransition(BackgroundData.NONE);
        });
    }

    private CompletableFuture<BackgroundData> loadAlbumImage(MusicDetail musicDetail) {
        if (albumImageThumbnailSize <= 0) return CompletableFuture.completedFuture(BackgroundData.NONE);
        ImageTextureData[] imageTextures = new ImageTextureData[2];
        return CompletableFuture.allOf(
                        ImageUtils.downloadSquareScaledAsync(musicDetail.getAlbum().getPicUrl(), albumImageThumbnailSize, albumImageThumbnailSize).thenAccept(imageTextureData -> {
                            imageTextures[0] = imageTextureData;
                        }),
                        ImageUtils.downloadSquareScaledAsync(musicDetail.getAlbum().getPicUrl(), 1024, 1024).thenAccept(imageTextureData -> {
                            imageTextures[1] = imageTextureData;
                        })
                ).thenApply(imageTextureData -> {
                    BackgroundImages backgroundImages = new BackgroundImages(imageTextures[0], 1f);
                    return new BackgroundData(backgroundImages, indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources.RENDER.access(
                            () -> ColorExtractor.extractColors(imageTextures[1].getTexture())));
                });
    }

    public synchronized void reset() { switchMusic(MusicDetail.NONE); }

    private void resetContent() {
        if (closed) return;
        lyrics.cancel();
        artwork.cancel();
        pendingSwitchToEmpty = false;
        text = HudText.EMPTY.withIdleTitle(clientConfig.getHideHudWhenNotPlaying()
                ? "" : I18n.get(MusicHud.MOD_ID + ".text.idle"));
        scene.setText(text);
        PLATFORM_ICON_RENDERER.setPlatform(null);
        LYRICS_LINE_RENDERER.clear();
        var nextData = BackgroundData.NONE;
        hudBaseData.getTransitionableBackground().startTransition(nextData);
    }

    public void renderFrame(GuiGraphics graphics, @Nullable DeltaTracker deltaTracker) {
        renderFrame(graphics, deltaTracker, false);
    }

    /** Same renderer and playback state, with a window-independent desktop origin and buffers. */
    public synchronized boolean renderDesktopFrame(GuiGraphics graphics, Runnable draw) {
        HudRenderContext gameContext = hudRenderContext;
        if (desktopContext == null) {
            desktopContext = new HudRenderContext();
            desktopContext.setDesktopOrigin(true);
        }
        hudRenderContext = desktopContext;
        try {
            desktopContext.clearContext();
            renderFrame(graphics, null, false);
            draw.run();
            return desktopContext.getGraphics() != null;
        } finally {
            hudRenderContext = gameContext;
            gameContext.activate();
        }
    }

    /** Shader uniforms place HUD geometry; GUI mesh bounds do not include that translation. */
    public synchronized @Nullable net.minecraft.client.gui.navigation.ScreenRectangle frameBounds() {
        Layout baseLayout = scene.baseStyle();
        if (baseLayout == null || hudRenderContext.getGraphics() == null) return null;
        var position = baseLayout.calcAbsolutePosition(hudRenderContext);
        int left = (int) Math.floor(position.x()), top = (int) Math.floor(position.y());
        return new net.minecraft.client.gui.navigation.ScreenRectangle(left, top,
                (int) Math.ceil(position.x() + baseLayout.getWidth()) - left,
                (int) Math.ceil(position.y() + baseLayout.getHeight()) - top);
    }

    /** Renders the live HUD at draft geometry without writing config or issuing resize downloads. */
    public synchronized void renderEditorPreview(GuiGraphics graphics) {
        renderFrame(graphics, null, true);
    }

    private synchronized void renderFrame(GuiGraphics graphics, @Nullable DeltaTracker deltaTracker, boolean preview) {
        if (closed) return;
        try {
            float targetOpacity = HudVisibilityFade.target(clientConfig.getEnable(), clientConfig.getEnableHud(),
                    false, clientConfig.getHideHudWhenNotPlaying(), idle);
            float opacity = visibilityFade.advance(targetOpacity, System.nanoTime());
            if (pendingSwitchToEmpty && (visibilityFade.hidden() || targetOpacity > 0f)) {
                resetContent();
            }
            if (!preview && (visibilityFade.hidden()
                    || !hudRenderContext.isDesktopOrigin() && (
                    scene.isScreenOwnedPreview() || Minecraft.getInstance().screen instanceof indi.mopelotus.musichud.client.ui.screen.MusicHudScreen
                    || Minecraft.getInstance().screen instanceof indi.mopelotus.musichud.client.ui.screen.HudLayoutEditorScreen))) {
                return;
            }
            if (!preview && !hudRenderContext.isDesktopOrigin()) refreshThumbnailSize();
            if (idle && !pendingSwitchToEmpty && !clientConfig.getHideHudWhenNotPlaying()) {
                // Translation resources may become available after construction.
                text = text.withIdleTitle(I18n.get(MusicHud.MOD_ID + ".text.idle"));
            } else if (!idle) {
                var snapshot = nowPlayingInfo.snapshot();
                text = text.at(snapshot.playedAt(java.time.ZonedDateTime.now()).toSeconds());
            }
            scene.setText(text);
            hudBaseData.getTransitionableBackground().updateTransition();
            hudRenderContext.clearContext();
            hudRenderContext.setGraphics(graphics);
            scene.drawFrame(hudRenderContext, preview ? 1f : opacity);
            hudRenderContext.prepareUniforms();
        } catch (Exception e) {
            if (logger == null) {
                logger = MusicHud.getLogger(HudRendererManager.class);
            }
            logger.error("While rendering HUD frame", e);
        }
    }

    public void preloadAlbumImage(Album album) {
        if (albumImageThumbnailSize <= 0) return;
        ImageUtils.downloadSquareScaledAsync(album.getPicUrl(), albumImageThumbnailSize, albumImageThumbnailSize);
    }
}
