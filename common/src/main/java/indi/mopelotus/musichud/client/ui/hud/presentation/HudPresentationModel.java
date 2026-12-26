package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundData;
import indi.mopelotus.musichud.client.utils.ui.Transitionable;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;

@Getter
@Setter
public final class HudPresentationModel {
    private static final DateTimeFormatter LONG_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter SHORT_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("mm:ss");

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
                DateTimeFormatter formatter = musicDuration.toHours() >= 1
                        ? LONG_DATE_TIME_FORMATTER
                        : SHORT_DATE_TIME_FORMATTER;
                if (durationSeconds != playTimeCacheDurationSeconds) {
                    totalTime = formatter.format(LocalTime.MIDNIGHT.plusSeconds(durationSeconds));
                }
                playTime = formatter.format(LocalTime.MIDNIGHT.plusSeconds(seconds));
                remainingTime = formatter.format(LocalTime.MIDNIGHT.plusSeconds(
                        Math.max(0L, durationSeconds - seconds)));
                playTimeCacheSeconds = seconds;
                playTimeCacheDurationSeconds = durationSeconds;
            }
        }
    }
}
