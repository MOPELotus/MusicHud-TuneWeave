package indi.mopelotus.musichud.client.audio.info;

import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.Quality;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QualityEstimatorTest {
    private static AudioStreamInfo stream(FormatType type, int rate, int bits, int bitrate) {
        return new AudioStreamInfo(type, AudioChannelLayout.STEREO, rate, 2, bits, bitrate, 0, 0, false);
    }

    @Test void decoderSourceDepthNotFloatOutputControlsLosslessTier() {
        var cd = stream(FormatType.FLAC, 44100, 16, 0);
        assertEquals(Quality.LOSSLESS, QualityEstimator.estimate(cd));
        var effective = QualityEstimator.effective(Quality.HIRES, QualityEstimator.estimate(cd), cd);
        assertEquals(Quality.LOSSLESS, effective);
        assertTrue(QualityEstimator.isMismatch(Quality.HIRES, QualityEstimator.estimate(cd), effective));
        var high = stream(FormatType.FLAC, 44100, 24, 0);
        assertEquals(Quality.HIRES, QualityEstimator.estimate(high));
        assertEquals(Quality.STANDARD, QualityEstimator.effective(Quality.STANDARD, QualityEstimator.estimate(high), high));
    }

    @Test void aKnownLossyStreamDowngradesLosslessReportsButUnknownMeasurementsDoNotInventTier() {
        var mp3 = stream(FormatType.MP3, 44100, 0, 320000);
        assertEquals(Quality.EX_HIGH, QualityEstimator.effective(Quality.LOSSLESS, QualityEstimator.estimate(mp3), mp3));
        var unknown = stream(FormatType.MP3, 44100, 0, 0);
        assertEquals(Quality.NONE, QualityEstimator.estimate(unknown));
        assertFalse(QualityEstimator.isMismatch(Quality.HIRES, Quality.NONE, Quality.HIRES));
        assertEquals(Quality.NONE, QualityEstimator.estimate(null));
    }
}
