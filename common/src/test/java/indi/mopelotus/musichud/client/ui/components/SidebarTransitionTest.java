package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.ValueAnimator;
import icyllis.modernui.view.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SidebarTransitionTest {
    private final View view = new View(new LayoutTestContext());
    private int hidden;
    private final SidebarView.PanelTransition panel = new SidebarView.PanelTransition(view, () -> hidden++);

    @Test void homeSwapFinishesAnOutgoingPanelAndDropsTheHeaderOnce() {
        assertTrue(panel.show(false, 80f));
        var outgoing = beginSlide(false);
        assertFalse(panel.request(false, true));
        assertFalse(outgoing.cancelled);
        assertEquals(0, hidden);
        assertFalse(panel.request(false, false));
        assertTrue(outgoing.cancelled);
        assertSettled(View.GONE);
        outgoing.end();
        assertEquals(1, hidden);
    }

    @Test void dockingFinishesAnIncomingPanelWithoutRestartingLyrics() {
        view.setVisibility(View.GONE);
        var incoming = beginSlide(true);
        assertFalse(panel.show(true, 80f));
        assertFalse(incoming.cancelled);
        assertFalse(panel.show(false, 80f));
        assertTrue(incoming.cancelled);
        assertSettled(View.VISIBLE);
        assertEquals(0, hidden);
    }

    @Test void lateEndsCannotHideAReopenedPanelOrFinishItsNewSlide() {
        var first = beginSlide(true);
        var second = beginSlide(false);
        var latest = beginSlide(true);
        assertTrue(first.cancelled);
        assertTrue(second.cancelled);
        first.end();
        second.end();
        assertEquals(0, hidden);
        assertEquals(View.VISIBLE, view.getVisibility());
        assertEquals(-36f, view.getTranslationX());
        assertEquals(0.4f, view.getAlpha());
        latest.end();
        assertSettled(View.VISIBLE);
        beginSlide(false).end();
        assertSettled(View.GONE);
        assertEquals(1, hidden);
    }

    @Test void reversingAnOutgoingPanelKeepsTheVisibleFraction() {
        view.setVisibility(View.GONE);
        assertTrue(panel.show(true, 80f));
        assertEquals(-80f, view.getTranslationX());
        assertEquals(0f, view.getAlpha());
        panel.show(false, 80f);
        var outgoing = beginSlide(false);
        assertTrue(panel.show(true, 80f));
        assertTrue(outgoing.cancelled);
        outgoing.end();
        assertEquals(View.VISIBLE, view.getVisibility());
        assertEquals(-36f, view.getTranslationX());
        assertEquals(0.4f, view.getAlpha());
        assertEquals(0, hidden);
    }

    @Test void detachSettlesBothDirectionsEvenWithoutAnotherRouterEvent() {
        var incoming = beginSlide(true);
        panel.finish();
        assertTrue(incoming.cancelled);
        assertSettled(View.VISIBLE);
        var outgoing = beginSlide(false);
        panel.finish();
        assertTrue(outgoing.cancelled);
        incoming.end();
        panel.finish();
        assertSettled(View.GONE);
        assertEquals(1, hidden);
        assertTrue(panel.show(false, 80f));
        outgoing.end();
        assertSettled(View.VISIBLE);
        assertEquals(1, hidden);
    }

    private Slide beginSlide(boolean show) {
        assertTrue(show ? panel.show(true, 80f) : panel.request(false, true));
        var slide = new Slide();
        panel.start(slide);
        view.setTranslationX(-36f);
        view.setAlpha(0.4f);
        return slide;
    }

    private void assertSettled(int visibility) {
        assertEquals(visibility, view.getVisibility());
        assertEquals(0f, view.getTranslationX());
        assertEquals(1f, view.getAlpha());
    }

    private static final class Slide extends ValueAnimator {
        boolean cancelled;
        @Override public void start() {}
        @Override public void cancel() { cancelled = true; end(); }
        @Override public void end() { getListeners().forEach(listener -> listener.onAnimationEnd(this)); }
    }
}
