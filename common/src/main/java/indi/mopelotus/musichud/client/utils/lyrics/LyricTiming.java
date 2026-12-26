package indi.mopelotus.musichud.client.utils.lyrics;

import java.time.Duration;

/** Matching translated lines to the original lyric timeline. */
public final class LyricTiming {
    public static final long TRANSLATION_MATCH_TOLERANCE_MILLIS = 80;

    private LyricTiming() {}

    /** Closest original-line timestamp within tolerance; QQ LRC translations are often ~10ms off QRC. */
    public static Duration nearest(Duration target, Iterable<Duration> candidates, long toleranceMillis) {
        if (target == null || candidates == null || toleranceMillis < 0) return null;
        Duration best = null;
        long bestDelta = Long.MAX_VALUE;
        long targetMillis = target.toMillis();
        for (Duration candidate : candidates) {
            if (candidate == null) continue;
            long delta = Math.abs(candidate.toMillis() - targetMillis);
            if (delta <= toleranceMillis && delta < bestDelta) {
                best = candidate;
                bestDelta = delta;
            }
        }
        return best;
    }

    public static boolean isPlaceholderTranslation(String text) {
        if (text == null) return true;
        String normalized = text.replace('\u00A0', ' ').replace('\n', ' ').trim();
        return normalized.isEmpty()
                || normalized.equals("//")
                || normalized.equals("/")
                || normalized.equals("…")
                || normalized.equals("...");
    }
}
