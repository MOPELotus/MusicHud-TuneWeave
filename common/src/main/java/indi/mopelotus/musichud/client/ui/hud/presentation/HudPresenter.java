package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.client.interfaces.IClientEventService;
import indi.mopelotus.musichud.client.ui.hud.renderer.ScrollingLyricLineRenderer;
import indi.mopelotus.musichud.client.ui.screen.HudConfigScreen;
import indi.mopelotus.musichud.client.utils.PlayerInfoUtil;
import indi.mopelotus.musichud.client.utils.ui.SpringValue;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class HudPresenter {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final DateTimeFormatter LONG_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter SHORT_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("mm:ss");
    private static volatile HudPresenter instance;

    private final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private final BackgroundState backgroundState = BackgroundState.getInstance();
    private final CoverImageStore coverImageStore = CoverImageStore.getInstance();
    @Getter
    private final HudPresentationModel model = new HudPresentationModel();
    private final ConcurrentLinkedQueue<QueuedLyric> lyricQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean lyricWorkerRunning = new AtomicBoolean();
    private final AtomicLong lyricGeneration = new AtomicLong();
    private final Object lyricLock = new Object();
    private Thread lyricWorker;
    private volatile LyricSink lyricSink;
    private volatile String idleMessage = I18n.get(MusicHud.MOD_ID + ".text.idle");
    private volatile String musicDurationString = "";
    private final SpringValue visibility = new SpringValue(0.3f, 1f);
    private boolean pendingSwitchToEmpty;
    private Logger logger;

    /** Language instance the cached idle message belongs to; a resource reload replaces it. */
    private Object idleMessageLanguage;
    private long playTimeCacheSeconds = Long.MIN_VALUE;
    private long playTimeCacheDurationSeconds = Long.MIN_VALUE;
    private String playTimeCacheText = "";
    private String remainTimeCacheText = "";
    private volatile NowPlayingInfo.PlaybackSnapshot pendingSnapshot;
    private volatile NowPlayingInfo.PlaybackSnapshot frameSnapshot;
    private boolean playbackApplied;
    private volatile boolean closed;
    private final java.util.function.Consumer<LyricLine> lyricListener = this::onLyricLine;
    private final java.util.function.Consumer<StreamAudioPlayer.Status> statusListener = this::updateStatus;
    private final java.util.function.Consumer<MusicHud.ConnectStatus> connectionListener = ignored -> updateStatus(null);
    private final Unregister playbackSubscription;
    private final Unregister quitSubscription;

    public NowPlayingInfo.PlaybackSnapshot snapshot() {
        return frameSnapshot;
    }

    private void onPlaybackState(NowPlayingInfo.PlaybackSnapshot state) {
        synchronized (lyricLock) {
            if (closed || state != nowPlayingInfo.snapshot()) return;
            var previous = pendingSnapshot;
            if (!sameSession(previous, state)) {
                invalidateLyrics();
                coverImageStore.invalidate();
            }
            pendingSnapshot = state;
        }
    }

    private static boolean sameSession(NowPlayingInfo.PlaybackSnapshot first,
                                       NowPlayingInfo.PlaybackSnapshot second) {
        return first != null && second != null && first.musicDetail() == second.musicDetail()
                && java.util.Objects.equals(first.startedAt(), second.startedAt());
    }

    private HudPresenter() {
        model.setBackground(backgroundState.getTransition());
        frameSnapshot = nowPlayingInfo.snapshot();
        pendingSnapshot = frameSnapshot;
        reset();
        playbackSubscription = nowPlayingInfo.addPlaybackStateListener(this::onPlaybackState);
        onPlaybackState(nowPlayingInfo.snapshot());
        nowPlayingInfo.getLyricLineUpdateListener().add(lyricListener);
        model.setPlayerSkinSupplier(() -> {
            var skin = PlayerInfoUtil.getPlayerSkin(nowPlayingInfo.getPusherPlayerInfo());
            return skin == null ? null : skin.toString();
        });
        quitSubscription = IClientEventService.getInstance().registerClientPlayerQuit(player -> invalidateLyrics());
        StreamAudioPlayer.getInstance().getStatusChangeListener().add(statusListener);
        MusicHud.getConnectStatusListeners().add(connectionListener);
        updateStatus(StreamAudioPlayer.getInstance().getStatus());
    }

    private void onLyricLine(LyricLine lyricLine) {
        var source = nowPlayingInfo.snapshot();
        if (closed || lyricLine != null && (!LyricLine.isTimedLine(lyricLine)
                || !LyricLine.hasTimedBodyLines(source.lyrics())
                || source.lyrics().stream().noneMatch(line -> line == lyricLine))) return;
        String text = lyricLine == null ? "" : lyricLine.getText();
        String translatedText = lyricLine == null ? "" : lyricLine.getTranslatedText();
        long scrollMillis = -1;
        long delayMillis = 0;
        if (lyricLine != null) {
            Duration duration = lyricLine.getDuration();
            if (duration == null && source.duration() != null)
                duration = source.duration().minus(lyricLine.getStartTime());
            if (duration != null) scrollMillis = Math.max(0, (long) (duration.toMillis() * .75));
            delayMillis = indi.mopelotus.musichud.client.utils.lyrics.LyricTiming.delayMillis(
                    source.playedAt(java.time.ZonedDateTime.now()), lyricLine.getStartTime());
        }
        scheduleLyricLines(new ScrollingLyricLineRenderer.Line(lyricLine, text, scrollMillis),
                new ScrollingLyricLineRenderer.Line(lyricLine, translatedText, scrollMillis), source, delayMillis);
    }

    public void close() {
        synchronized (lyricLock) {
            closed = true;
            invalidateLyrics();
            lyricSink = null;
        }
        playbackSubscription.unregister();
        quitSubscription.unregister();
        nowPlayingInfo.getLyricLineUpdateListener().remove(lyricListener);
        StreamAudioPlayer.getInstance().getStatusChangeListener().remove(statusListener);
        MusicHud.getConnectStatusListeners().remove(connectionListener);
        coverImageStore.invalidate();
    }

    public static HudPresenter getInstance() {
        if (instance == null) {
            synchronized (HudPresenter.class) {
                if (instance == null) {
                    instance = new HudPresenter();
                }
            }
        }
        return instance;
    }

    @Nullable
    public static HudPresenter getActiveInstance() {
        return instance;
    }

    public void setLyricSink(@Nullable LyricSink lyricSink) {
        this.lyricSink = lyricSink;
    }

    public synchronized void updateStatus(@Nullable StreamAudioPlayer.Status status) {
        if (status != null) {
            model.setAudioStatus(status);
        }
        model.setStatusRevision(model.getStatusRevision() + 1);
    }

    private synchronized void switchMusic(MusicDetail musicDetail) {
        long coverToken = coverImageStore.beginRequest();
        try {
            boolean wasIdle = model.isIdle();
            boolean nowIdle = musicDetail == null || musicDetail.equals(MusicDetail.NONE);
            model.setIdle(nowIdle);
            boolean autoHide = clientConfig.getHideHudWhenNotPlaying();
            if (nowIdle) {
                if (autoHide && !wasIdle) {
                    pendingSwitchToEmpty = true;
                } else {
                    reset();
                }
            } else {
                model.setTitle(musicDetail.getName());
                String artists = musicDetail.getArtists().stream()
                        .map(Artist::getName)
                        .reduce((a, b) -> a + " / " + b)
                        .orElse("");
                model.setArtists(artists);
                model.setAlbum(musicDetail.getAlbum().getName());
                coverImageStore.load(musicDetail, coverToken, this::isCurrentCoverTrack,
                        this::updateMusicDuration);
                pendingSwitchToEmpty = false;
            }
        } catch (Exception e) {
            logger().error("While switching music", e);
        }
    }

    public synchronized void reset() {
        resetBackgroundNow();
        model.setIdle(true);
        musicDurationString = "";
        idleMessage = I18n.get(MusicHud.MOD_ID + ".text.idle");
        boolean autoHide = clientConfig.getHideHudWhenNotPlaying();
        if (autoHide) {
            model.setTitle("");
        } else if (!idleMessage.equals(MusicHud.MOD_ID + ".text.idle")) {
            model.setTitle(idleMessage);
        }
        model.setArtists("");
        model.setAlbum("");
        model.setPlayTime("");
        model.setTotalTime("");
        model.setRemainingTime("");
        invalidateLyrics();
        pendingSwitchToEmpty = false;
        visibility.jumpTo(targetAlpha());
        model.setHudAlpha(visibility.getValue());
    }

    private void resetBackgroundNow() {
        coverImageStore.invalidate();
        backgroundState.reset();
    }

    public void invalidateLyrics() {
        synchronized (lyricLock) {
            lyricGeneration.incrementAndGet();
            lyricQueue.clear();
            if (lyricWorker != null) lyricWorker.interrupt();
            LyricSink sink = lyricSink;
            if (sink != null) {
                sink.clear();
            }
        }
    }

    public void setSourceSize(int displayLongEdgePx) {
        coverImageStore.setSourceSize(
                displayLongEdgePx, this::isCurrentCoverTrack, this::updateMusicDuration);
    }

    public synchronized void updateFrame() {
        if (closed) return;
        var source = pendingSnapshot;
        if (source == nowPlayingInfo.snapshot()) {
            boolean changed = !playbackApplied || !sameSession(frameSnapshot, source);
            frameSnapshot = source;
            playbackApplied = true;
            if (changed) switchMusic(source.musicDetail());
        }
        updateHudFade();
        if (!clientConfig.getHideHudWhenNotPlaying()) {
            refreshIdleMessage();
        }

        Duration playedDuration = frameSnapshot.playedAt(java.time.ZonedDateTime.now());
        Duration musicDuration = frameSnapshot.duration();
        model.setPlayedDuration(playedDuration);
        model.setMusicDuration(musicDuration);
        model.setProgressRate(musicDuration == null || musicDuration.isZero() || musicDuration.isNegative() ? 0f
                : Math.clamp((float) playedDuration.toMillis() / musicDuration.toMillis(), 0f, 1f));
        updateTimeTexts(playedDuration, musicDuration);
        model.setTotalTime(musicDurationString);
    }

    /**
     * Cached translation lookup: the idle message only changes with the language instance, so the
     * per-frame path is a single reference comparison instead of an I18n lookup plus a string
     * comparison.
     */
    private void refreshIdleMessage() {
        String title = model.getTitle();
        if (title != null && !title.isBlank()) {
            return;
        }
        Object language = Language.getInstance();
        String message = idleMessage;
        if (language != idleMessageLanguage || message == null) {
            idleMessageLanguage = language;
            message = I18n.get(MusicHud.MOD_ID + ".text.idle");
            idleMessage = message;
        }
        // Only show the message when the key is actually translated.
        if (!message.equals(MusicHud.MOD_ID + ".text.idle")) {
            model.setTitle(message);
        }
    }

    /**
     * The HUD renders at frame rate but the time strings only change once per second, so the
     * formatting results are memoized on (played seconds, duration seconds).
     */
    private void updateTimeTexts(@Nullable Duration playedDuration, @Nullable Duration musicDuration) {
        if (playedDuration == null || musicDuration == null || musicDuration.isZero()) {
            playTimeCacheSeconds = Long.MIN_VALUE;
            playTimeCacheText = "";
            remainTimeCacheText = "";
        } else {
            long seconds = playedDuration.toSeconds();
            long durationSeconds = musicDuration.toSeconds();
            if (seconds != playTimeCacheSeconds
                    || durationSeconds != playTimeCacheDurationSeconds) {
                DateTimeFormatter formatter = musicDuration.toHoursPart() >= 1
                        ? LONG_DATE_TIME_FORMATTER
                        : SHORT_DATE_TIME_FORMATTER;
                playTimeCacheText = formatter.format(LocalTime.MIDNIGHT.plusSeconds(seconds));
                remainTimeCacheText = formatter.format(LocalTime.MIDNIGHT.plusSeconds(
                        Math.max(0L, durationSeconds - seconds)));
                playTimeCacheSeconds = seconds;
                playTimeCacheDurationSeconds = durationSeconds;
            }
        }
        model.setPlayTime(playTimeCacheText);
        model.setRemainingTime(remainTimeCacheText);
    }

    private void scheduleLyricLines(ScrollingLyricLineRenderer.Line line1, ScrollingLyricLineRenderer.Line line2,
                                    NowPlayingInfo.PlaybackSnapshot source, long delayMillis) {
        synchronized (lyricLock) {
            if (closed || !sameSession(source, nowPlayingInfo.snapshot())) return;
            lyricQueue.add(new QueuedLyric(line1, line2, System.nanoTime()
                    + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(delayMillis), lyricGeneration.get(), source));
        }
        if (lyricWorkerRunning.compareAndSet(false, true)) {
            MusicHud.EXECUTOR.execute(this::drainLyricQueue);
        }
    }

    private void drainLyricQueue() {
        synchronized (lyricLock) {
            lyricWorker = Thread.currentThread();
        }
        try {
            QueuedLyric queued;
            while ((queued = lyricQueue.poll()) != null) {
                long remaining = queued.enqueueNanos() - System.nanoTime();
                if (remaining > 0) {
                    try {
                        //noinspection BusyWait
                        Thread.sleep(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
                    } catch (InterruptedException ignored) {
                    }
                }
                synchronized (lyricLock) {
                    if (closed || queued.generation() != lyricGeneration.get()
                            || !sameSession(queued.source(), nowPlayingInfo.snapshot())) {
                        continue;
                    }
                    LyricSink sink = lyricSink;
                    if (sink != null) {
                        sink.submit(queued.line1(), queued.line2());
                    }
                }
            }
        } finally {
            synchronized (lyricLock) {
                lyricWorker = null;
                lyricWorkerRunning.set(false);
                if (!lyricQueue.isEmpty() && lyricWorkerRunning.compareAndSet(false, true)) {
                    MusicHud.EXECUTOR.execute(this::drainLyricQueue);
                }
            }
        }
    }

    private float targetAlpha() {
        if (!clientConfig.getEnable() || !clientConfig.getEnableHud()) {
            return 0f;
        }
        if (HudConfigScreen.isVisible()) {
            return 1f;
        }
        if (!clientConfig.getHideHudWhenNotPlaying()) {
            return 1f;
        }
        return model.isIdle() ? 0f : 1f;
    }

    private synchronized void updateHudFade() {
        long now = System.nanoTime();
        float target = targetAlpha();
        visibility.update(now);
        if (target != visibility.getTarget()) {
            visibility.setTarget(target, now);
        }
        if (visibility.isSettled()) {
            visibility.jumpTo(target);
            if (pendingSwitchToEmpty && (target == 0f || !clientConfig.getHideHudWhenNotPlaying())) {
                reset();
                return;
            }
        }
        model.setHudAlpha(visibility.getValue());
    }

    private boolean isCurrentCoverTrack(MusicDetail musicDetail) {
        return !closed && !model.isIdle() && musicDetail == nowPlayingInfo.snapshot().musicDetail();
    }

    private void updateMusicDuration(Duration duration) {
        if (duration == null) {
            return;
        }
        DateTimeFormatter formatter = duration.toHoursPart() >= 1
                ? LONG_DATE_TIME_FORMATTER : SHORT_DATE_TIME_FORMATTER;
        musicDurationString = formatter.format(LocalTime.MIDNIGHT.plusSeconds(duration.toSeconds()));
    }

    private Logger logger() {
        if (logger == null) {
            logger = MusicHud.getLogger(HudPresenter.class);
        }
        return logger;
    }

    public interface LyricSink {
        void submit(ScrollingLyricLineRenderer.Line line1, ScrollingLyricLineRenderer.Line line2);

        void clear();
    }

    private record QueuedLyric(ScrollingLyricLineRenderer.Line line1,
                               ScrollingLyricLineRenderer.Line line2,
                               long enqueueNanos,
                               long generation, NowPlayingInfo.PlaybackSnapshot source) {
    }
}
