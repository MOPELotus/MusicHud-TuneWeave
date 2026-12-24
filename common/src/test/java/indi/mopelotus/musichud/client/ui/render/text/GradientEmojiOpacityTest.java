package indi.mopelotus.musichud.client.ui.render.text;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GradientEmojiOpacityTest {
    @Test void translucentPlainTextPreservesTextureRgbAndItsOwnOpacity() {
        var gradient = GradientSpec.flat(0x55336699);
        assertEquals(0x55FFFFFF, ModernTextGeometry.colorGlyphColor(gradient, 0f, 1f));
        assertEquals(0x55FFFFFF, ModernTextGeometry.colorGlyphColor(gradient, 1f, 1f));
    }

    @Test void layoutFadeAndTextTransitionOpacityCanBeFoldedIntoTheFlatColor() {
        // TextRenderer folds its own transition and inherited layout opacity into the ARGB.
        for (float layoutAlpha : new float[]{0, .25f, .5f, 1}) {
            for (float textAlpha : new float[]{0, .25f, .5f, 1}) {
                int folded = (int) (208 * layoutAlpha * textAlpha);
                var gradient = GradientSpec.flat((folded << 24) | 0x123456);
                assertEquals(folded, ModernTextGeometry.colorGlyphColor(gradient, .5f, 1f) >>> 24);
                assertEquals(0xFFFFFF, ModernTextGeometry.colorGlyphColor(gradient, .5f, 1f) & 0xFFFFFF);
            }
        }
    }

    @Test void karaokeWindowSamplesBothEdgesOfTheSameEmojiIndependently() {
        var gradient = GradientSpec.window(0xD0336699, 0x55112233, .5f, .1f);
        assertEquals(0xD0FFFFFF, ModernTextGeometry.colorGlyphColor(gradient, .4f, 1f));
        assertEquals(0x55FFFFFF, ModernTextGeometry.colorGlyphColor(gradient, .6f, 1f));
        assertNotEquals(ModernTextGeometry.colorGlyphColor(gradient, .4f, 1f), ModernTextGeometry.colorGlyphColor(gradient, .6f, 1f));
        assertEquals((gradient.sample(.5f, .5f) & 0xFF000000) | 0xFFFFFF,
                ModernTextGeometry.colorGlyphColor(gradient, .5f, .5f));
    }

    @Test void globalLayoutFadeMultipliesTheWindowOpacityIncludingFullyHiddenState() {
        var gradient = GradientSpec.window(0xD0336699, 0x55112233, .5f, .1f);
        for (float x : new float[]{0, .4f, .5f, .6f, 1}) {
            assertEquals(0x00FFFFFF, ModernTextGeometry.colorGlyphColor(gradient, x, 0f));
            assertEquals(gradient.sample(x, .25f) >>> 24, ModernTextGeometry.colorGlyphColor(gradient, x, .25f) >>> 24);
        }
    }
}
