package indi.mopelotus.musichud.client.audio.info;

import indi.mopelotus.musichud.beans.music.Quality;
import org.jetbrains.annotations.Nullable;

/** Conservative quality display ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0). */
public final class QualityEstimator {
    private QualityEstimator() {}

    public static Quality estimate(@Nullable AudioStreamInfo stream) {
        if (stream == null) return Quality.NONE;
        return switch (stream.container()) {
            case FLAC, WAV -> {
                if (stream.bitsPerSample() <= 0 || stream.sampleRate() <= 0) yield Quality.NONE;
                yield stream.bitsPerSample() > 16 || stream.sampleRate() > 48_000
                        ? Quality.HIRES : Quality.LOSSLESS;
            }
            case MP3 -> {
                int bitrate = stream.bitrateBps();
                if (bitrate <= 0) yield Quality.NONE;
                yield bitrate >= 256_000 ? Quality.EX_HIGH
                        : bitrate >= 160_000 ? Quality.HIGHER : Quality.STANDARD;
            }
            default -> Quality.NONE;
        };
    }

    public static Quality effective(Quality reportedQuality, Quality estimatedQuality,
                                    @Nullable AudioStreamInfo stream) {
        Quality reported = reportedQuality == null ? Quality.NONE : reportedQuality.canonical();
        Quality estimated = estimatedQuality == null ? Quality.NONE : estimatedQuality.canonical();
        if (reported == Quality.NONE) return estimated;
        if (estimated == Quality.NONE || stream == null) return reported;
        if (stream.container() == indi.mopelotus.musichud.beans.music.FormatType.MP3 && isLosslessOrHigher(reported))
            return estimated;
        if (reported == Quality.HIRES && estimated == Quality.LOSSLESS) return Quality.LOSSLESS;
        return reported;
    }

    // TuneWeave's wire enum predates rank(); never use its protocol ordinals as quality order.
    private static boolean isLosslessOrHigher(Quality quality) {
        return switch (quality) {
            case LOSSLESS, HIRES, JY_EFFECT, JY_MASTER, SKY, DOLBY, VIVID -> true;
            default -> false;
        };
    }

    public static boolean isMismatch(Quality reportedQuality, Quality estimatedQuality, Quality effectiveQuality) {
        Quality reported = reportedQuality == null ? Quality.NONE : reportedQuality.canonical();
        Quality estimated = estimatedQuality == null ? Quality.NONE : estimatedQuality.canonical();
        Quality effective = effectiveQuality == null ? Quality.NONE : effectiveQuality.canonical();
        return reported != Quality.NONE && estimated != Quality.NONE && effective != reported;
    }
}
