package indi.mopelotus.musichud.client.ui.lyric;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LineBlurRendererTest {
    @Test void focusStaysSharpAndDistanceSaturatesAtEveryGuiScale() {
        for (float radius : new float[]{0, 4, 8, 16, 32}) {
            assertEquals(0, LineBlurRenderer.radiusForDistance(0, radius));
            float previous = 0;
            for (int distance = 1; distance < 100; distance++) {
                float value = LineBlurRenderer.radiusForDistance(distance, radius);
                assertTrue(value >= previous && value <= radius); previous = value;
            }
            assertEquals(radius, previous);
            assertTrue(LineBlurRenderer.maxPaddingFor(radius) >= radius);
        }
    }
    @Test void invalidBlurValuesCannotAllocateUnboundedTargets() {
        for (float value : new float[]{-1, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> LineBlurRenderer.maxPaddingFor(value));
            assertThrows(IllegalArgumentException.class, () -> LineBlurRenderer.radiusForDistance(2, value));
        }
    }

    @Test void oversizedOrOverflowingRowAndBloomTargetsAreRejectedBeforeAllocation() {
        var blur = new LineBlurResources();
        var bloom = new LineBloomResources();
        var slot = new indi.mopelotus.musichud.client.ui.render.gpu.SceneBlurSlot();
        for (int padding : new int[]{-1, 4096, Integer.MAX_VALUE}) {
            assertFalse(blur.prepare(100, 50, padding, 12, 0, canvas -> fail(), slot));
            assertFalse(bloom.prepare(100, 50, padding, 6, 0, canvas -> fail(), slot));
        }
        assertEquals(0, blur.width());
        assertEquals(0, bloom.height());
        blur.close();
        bloom.close();
        slot.unregister();
    }
}
