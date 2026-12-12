package indi.mopelotus.musichud.client.ui.hud.pipelines;

import indi.mopelotus.musichud.client.ui.hud.layout.Corners;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.BackgroundDoc;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HudQuadStyleTest {
    @Test void independentPanelsKeepTheirOwnSettingsWhenBatched() {
        var first = HudQuadStyle.background(new Corners(0, 1, 2, 3), 30, 90, 0.5f,
                BackgroundDoc.DEFAULT, 1, 0, 0.65f, 0, true);
        var second = HudQuadStyle.background(Corners.all(80), 30, 90, 1,
                new BackgroundDoc(0, 1, 1, 1, 1024), 1, 0, 0.65f, 0, true);
        assertEquals(0x80FF00A6, first.color());
        assertEquals(0x3012, first.corners());
        assertEquals(1, first.sampling());
        assertEquals(0xFF00FF00, second.color());
        assertEquals(0xFFFF, second.corners());
        // UV2 consists of signed shorts. Decode as GLSL does, including the sign bit.
        int sampling = (short) second.sampling();
        assertEquals(31, (sampling >> 11) & 31);
        assertEquals(1024, (sampling & 2047) - 1);
    }

    @Test void desktopHasNoSceneAndCollapsedShapesHaveNoRadius() {
        var desktop = HudQuadStyle.background(Corners.NONE, 16, 16, 1,
                BackgroundDoc.DEFAULT, 1, 0, 1, 16, false);
        assertEquals(0, desktop.sampling() & 2047);
        assertEquals(0, HudQuadStyle.shape(Corners.all(4), 0, 10).color());
        var mask = HudQuadStyle.shape(new Corners(0, 1, 2, 3), 6, 10);
        assertFalse(mask.background());
        assertEquals(0xFF0055AA, mask.color());
    }
}
