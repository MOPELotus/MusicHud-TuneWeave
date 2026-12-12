package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.graphics.Point;
import icyllis.modernui.graphics.Rect;
import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.utils.ui.StaggeredFadeIn;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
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

    @Test void recyclingDetachAndResetSuppressStalePreDrawCallbacks() {
        var context = new LayoutTestContext();
        class Row extends View {
            boolean visible = true;
            Row() { super(context); }
            @Override public boolean isShown() { return visible; }
            @Override public boolean isAttachedToWindow() { return true; }
            @Override public boolean getGlobalVisibleRect(Rect bounds, Point offset) {
                bounds.set(0, 0, 80, 24);
                return visible;
            }
        }
        Row host = new Row(), row = new Row();
        var tree = host.getViewTreeObserver();
        var reveals = new StaggeredRevealQueue(host);
        host.visible = false;
        reveals.queue(row, 1);
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha());

        host.visible = true;
        reveals.release(row);
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha(), "stale callback must not hide a recycled view");

        reveals.queue(row, 2);
        reveals.onViewDetachedFromWindow(host);
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha());

        reveals.onViewAttachedToWindow(host);
        reveals.clear();
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha(), "a cleared dataset cannot publish a delayed animation");

        reveals.queue(row, 4);
        reveals.finishBatch();
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha(), "a fast scroll must not start a delayed fade on the new rows");
        reveals.queue(row, 4);
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha(), "a settled scroll destination stays revealed on revisit");

        reveals.markRevealed(3);
        reveals.queue(row, 3);
        tree.dispatchOnPreDraw();
        assertEquals(1f, row.getAlpha(), "returning IDs do not replay the fade");
    }

    @Test void creatingARowUsesTheBatchDelayAndHidesOnlyTheAnimatedView() {
        var row = new View(new LayoutTestContext());
        var animation = StaggeredFadeIn.create(row, 5, 20);
        assertEquals(0f, row.getAlpha());
        assertEquals(400, animation.getDuration());
        assertEquals(StaggeredFadeIn.delayFor(5, 20), animation.getStartDelay());
    }
}
