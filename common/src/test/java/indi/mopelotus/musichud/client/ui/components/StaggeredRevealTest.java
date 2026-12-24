package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.utils.ui.StaggeredFadeIn;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StaggeredRevealTest {
    @Test void batchDelayStartsImmediatelyAndIsBoundedForLargeInputs() {
        assertEquals(0, StaggeredFadeIn.delayFor(0, 30));
        assertEquals(0, StaggeredFadeIn.delayFor(-1, 1));
        long previous = 0;
        for (int i = 1; i < 30; i++) {
            long delay = StaggeredFadeIn.delayFor(i, 30);
            assertTrue(delay > previous);
            previous = delay;
        }
        assertTrue(previous < 600);
        assertEquals(600, StaggeredFadeIn.delayFor(Integer.MAX_VALUE - 1, Integer.MAX_VALUE));
    }

    @Test void creatingARowUsesTheBatchDelayAndHidesOnlyTheAnimatedView() {
        var row = new View(new LayoutTestContext());
        var animation = StaggeredFadeIn.create(row, 5, 20);
        assertEquals(0f, row.getAlpha());
        assertEquals(400, animation.getDuration());
        assertEquals(StaggeredFadeIn.delayFor(5, 20), animation.getStartDelay());
    }
}
