package indi.mopelotus.musichud.client.utils.ui;

/** Playback clocks use the track's precision throughout and retain whole hours past midnight. */
public final class PlaybackTime {
    private PlaybackTime() {}

    public static String durationMillis(long millis) {
        return formatMillis(millis, millis);
    }

    public static String formatMillis(long millis, long durationMillis) {
        return formatSeconds(millis / 1000, durationMillis / 1000);
    }

    public static String formatSeconds(long seconds, long durationSeconds) {
        seconds = Math.max(0, seconds);
        String minutesAndSeconds = padded(seconds / 60 % 60) + ":" + padded(seconds % 60);
        return durationSeconds >= 3600 || seconds >= 3600
                ? padded(seconds / 3600) + ":" + minutesAndSeconds
                : minutesAndSeconds;
    }

    private static String padded(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }
}
