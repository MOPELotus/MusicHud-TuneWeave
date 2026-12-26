package indi.mopelotus.musichud.client.ui.render;

import indi.mopelotus.musichud.client.audio.SpectrumSnapshot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AudioReactiveScaleTest {
    private static float scale(float low, float mid) {
        return AudioReactiveScale.compute(new SpectrumSnapshot(1, 1, 1, low, mid, 0, 48000, 1024),
                FluidBackgroundSettings.AUDIO_SCALE_AMOUNT,
                FluidBackgroundSettings.AUDIO_LOW_WEIGHT, FluidBackgroundSettings.AUDIO_MID_WEIGHT);
    }

    @Test void readsBothBandsFromOneSnapshotAndRespectsDisabledScaling() {
        assertEquals(1f, AudioReactiveScale.compute(null, .5, .5, .5));
        assertEquals(1.4983333f, scale(1, 1), 1e-6f);
        var loud = new SpectrumSnapshot(1, 1, 1, 1, 1, 1, 48000, 1024);
        assertEquals(1f, AudioReactiveScale.compute(loud, .00001, .5, .5));
    }

    @Test void silenceResetsScaleAndUnexpectedPcmLevelsCannotDistortGeometry() {
        assertEquals(1f, scale(0, 0));
        assertEquals(1f, scale(Float.NaN, Float.POSITIVE_INFINITY));
        assertEquals(1f, scale(-1, -2));
        assertEquals(1.5f, scale(10, 100), 1e-6f);
        assertTrue(scale(1, 0) > scale(0, 1));
    }
}
