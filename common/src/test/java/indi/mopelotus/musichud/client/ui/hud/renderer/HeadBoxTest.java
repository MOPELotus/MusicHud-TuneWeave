package indi.mopelotus.musichud.client.ui.hud.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HeadBoxTest {
    @Test void faceIsPixelAlignedAndBothLayersRemainCenteredInAWideSlot() {
        HeadBox box = HeadBox.snap(10, 20, 32, 14, 2);
        assertEquals(26f, box.x() + box.side() / 2, 0.0001f);
        assertEquals(27f, box.y() + box.side() / 2, 0.0001f);
        assertEquals(24f, box.side() * HeadBox.FACE_SCALE * 2, 0.0001f);
    }

    @Test void tinySlotsDoNotGrowToTheMinimumSkinStep() {
        assertEquals(new HeadBox(2, 4, 2), HeadBox.snap(2, 3, 2, 4, 1));
    }
}
