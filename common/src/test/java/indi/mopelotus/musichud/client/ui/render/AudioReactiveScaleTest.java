package indi.mopelotus.musichud.client.ui.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AudioReactiveScaleTest {
    @Test void silenceResetsScaleAndUnexpectedPcmLevelsCannotDistortGeometry() {
        assertEquals(1f, AudioReactiveScale.compute(0, 0));
        assertEquals(1f, AudioReactiveScale.compute(Float.NaN, Float.POSITIVE_INFINITY));
        assertEquals(1f, AudioReactiveScale.compute(-1, -2));
        assertEquals(1.4983333f, AudioReactiveScale.compute(10, 100), 1e-6f);
        assertTrue(AudioReactiveScale.compute(1, 0) > AudioReactiveScale.compute(0, 1));
    }
}
