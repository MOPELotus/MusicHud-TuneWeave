package indi.mopelotus.musichud.client.utils.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class TransitionableTest {
    private record Shade(float channel) implements Mixable<Shade> {
        @Override public Shade mix(Shade other, float t) {
            return new Shade(channel + (other.channel - channel) * t);
        }
    }

    @Test void interruptedFadeStartsAtVisibleColorAndDoesNotCompleteTheSupersededTarget() {
        var clock = new AtomicLong();
        var fade = new Transitionable<>(new Shade(0), 100, clock::get);
        var completed = new ArrayList<Shade>();
        fade.setOnCompleteCallback(completed::add);
        fade.startTransition(new Shade(100));
        clock.set(50);
        fade.startTransition(new Shade(100));
        assertEquals(0, fade.getTransitionStartMillis());
        fade.startTransition(new Shade(10));
        assertEquals(new Shade(50), fade.getMixed());
        clock.set(100);
        assertEquals(new Shade(30), fade.getMixed());
        clock.set(5000);
        assertEquals(new Shade(10), fade.getCurrent());
        assertFalse(fade.isTransitioning());
        fade.updateTransition();
        assertEquals(List.of(new Shade(10)), completed);
    }

    @Test void separateDurationsAndReentrantCompletionRemainIndependent() {
        var clock = new AtomicLong();
        var slow = new Transitionable<>(new Shade(0), 500, clock::get);
        var fast = new Transitionable<>(new Shade(0), 100, clock::get);
        slow.startTransition(new Shade(100));
        fast.startTransition(new Shade(100));
        fast.setOnCompleteCallback(value -> fast.startTransition(new Shade(0)));
        clock.set(100);
        assertEquals(new Shade(20), slow.getMixed());
        assertEquals(new Shade(100), fast.getMixed());
        clock.set(150);
        assertEquals(new Shade(50), fast.getMixed());
        assertEquals(30f, slow.getMixed().channel(), Math.ulp(30f));
    }
}
