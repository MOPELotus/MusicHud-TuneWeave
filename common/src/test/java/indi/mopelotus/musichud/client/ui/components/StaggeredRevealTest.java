package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.HandlerActionQueue;
import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.utils.ui.StaggeredFadeIn;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
import org.junit.jupiter.api.Test;

import java.util.List;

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

    @Test void deferredColumnsTriggerAnotherVisibilityCheckWithoutScrolling() throws Exception {
        var context = new LayoutTestContext();
        var host = new View(context) {
            @Override public boolean isShown() { return true; }
        };
        var row = new View(context);
        var reveals = new StaggeredRevealQueue();
        reveals.queue(List.of(row));
        reveals.flushIfShown(host);
        host.layout(0, 0, 640, 0);
        takeCheck(host).run();
        assertEquals(0f, row.getAlpha());

        host.layout(0, 0, 640, 360);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(1, posts(host).size(), "The populated layout must retry before any scroll");
        host.getViewTreeObserver().dispatchOnScrollChanged();
        Runnable late = takeCheck(host);
        reveals.clear();
        assertEquals(1f, row.getAlpha());

        var replacement = new View(context);
        reveals.queue(List.of(replacement));
        reveals.flushIfShown(host);
        late.run();
        host.layout(0, 0, 640, 400);
        takeCheck(host).run();
        assertEquals(0f, replacement.getAlpha());
        reveals.clear();

        reveals.queue(List.of(row));
        host.layout(0, 0, 640, 480);
        host.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(0, posts(host).size(), "The old layout listener must detach on clear");
        reveals.clear();
    }

    private static Runnable takeCheck(View host) throws Exception {
        host.getViewTreeObserver().dispatchOnPreDraw();
        HandlerActionQueue posts = posts(host);
        assertNotNull(posts);
        assertEquals(1, posts.size(), "Coalesce layout and scroll checks");
        Runnable check = posts.getRunnable(0);
        posts.removeCallbacks(check);
        return check;
    }

    private static HandlerActionQueue posts(View host) throws Exception {
        var field = View.class.getDeclaredField("mRunQueue");
        field.setAccessible(true);
        return (HandlerActionQueue) field.get(host);
    }
}
