package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundData;
import indi.mopelotus.musichud.client.utils.ui.PlaybackTime;
import indi.mopelotus.musichud.client.utils.ui.Transitionable;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.function.Supplier;

@Getter
@Setter
public final class HudPresentationModel {
    private volatile String title = "";
    private volatile String artists = "";
    private volatile String album = "";
    private volatile String playTime = "";
    private volatile String totalTime = "";
    private volatile String remainingTime = "";
    private volatile StreamAudioPlayer.Status audioStatus = StreamAudioPlayer.Status.IDLE;
    private volatile int statusRevision;
    private volatile Supplier<String> playerSkinSupplier;
    private volatile float hudAlpha = 1f;
    private volatile boolean idle = true;
    private volatile float progressRate;
    private volatile Duration playedDuration;
    private volatile Duration musicDuration;
    private volatile Transitionable<BackgroundData> background;

    @Getter(lombok.AccessLevel.NONE) @Setter(lombok.AccessLevel.NONE)
    private long playTimeCacheSeconds = Long.MIN_VALUE;
    @Getter(lombok.AccessLevel.NONE) @Setter(lombok.AccessLevel.NONE)
    private long playTimeCacheDurationSeconds = Long.MIN_VALUE;

    /**
     * The HUD renders at frame rate but the time strings only change once per second, so the
     * formatting results are memoized on (played seconds, duration seconds).
     */
    void updateTimeTexts(@Nullable Duration playedDuration, @Nullable Duration musicDuration) {
        if (playedDuration == null || musicDuration == null || musicDuration.isZero() || musicDuration.isNegative()) {
            playTimeCacheSeconds = Long.MIN_VALUE;
            playTimeCacheDurationSeconds = Long.MIN_VALUE;
            playTime = totalTime = remainingTime = "";
        } else {
            long seconds = playedDuration.toSeconds();
            long durationSeconds = musicDuration.toSeconds();
            if (seconds != playTimeCacheSeconds
                    || durationSeconds != playTimeCacheDurationSeconds) {
                if (durationSeconds != playTimeCacheDurationSeconds) {
                    totalTime = PlaybackTime.formatSeconds(durationSeconds, durationSeconds);
                }
                playTime = PlaybackTime.formatSeconds(seconds, durationSeconds);
                remainingTime = PlaybackTime.formatSeconds(Math.max(0L, durationSeconds - seconds), durationSeconds);
                playTimeCacheSeconds = seconds;
                playTimeCacheDurationSeconds = durationSeconds;
            }
        }
    }
}
