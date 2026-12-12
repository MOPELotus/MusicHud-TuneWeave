package indi.mopelotus.musichud.client.ui.hud.renderer.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextEdgeFadeTest {
    @Test
    void leadingAndWrappedCopiesFadeInTheSameScreenSpace() {
        var color = GradientSpec.flat(0xC06688AA);
        var leading = color.withEdgeFade(TextEdgeFade.between(100, 180, 10, 10, 1, 1, 60, 2), 128);
        var wrapped = color.withEdgeFade(TextEdgeFade.between(100, 180, 10, 10, 1, 1, 160, 2), 128);
        assertEquals(0, leading.sample(20f / 128) >>> 24);
        assertEquals(192, leading.sample(25f / 128) >>> 24);
        assertEquals(96, leading.sample(57.5f / 128) >>> 24);
        assertEquals(96, wrapped.sample(7.5f / 128) >>> 24);
        assertEquals(0, wrapped.sampleColorGlyph(10f / 128, 1f) >>> 24);
        assertEquals(48, wrapped.sampleColorGlyph(7.5f / 128, 0.5f) >>> 24);
        assertEquals(192, color.sample(10f / 128) >>> 24);
    }
}
