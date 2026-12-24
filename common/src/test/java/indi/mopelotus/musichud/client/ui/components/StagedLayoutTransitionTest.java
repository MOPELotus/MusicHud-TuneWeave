package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StagedLayoutTransitionTest {
    @Test void enteringControlStaysHiddenUntilReflowEndsWithoutChangingItsDisabledAlpha() {
        var view = new View(new LayoutTestContext());
        view.setAlpha(0.4f);
        var fade = StagedLayoutTransition.standard().fade(view, true);
        fade.setCurrentFraction(0f);
        assertEquals(0f, view.getTransitionAlpha());
        assertEquals(0.95f, view.getScaleX(), 0.0001f);
        fade.setCurrentFraction(470f / 720f);
        assertEquals(0f, view.getTransitionAlpha(), 0.0001f);
        assertEquals(0.4f, view.getAlpha());
        fade.setCurrentFraction(1f);
        assertEquals(1f, view.getTransitionAlpha());
        assertEquals(1f, view.getScaleX());
        assertEquals(1f, view.getScaleY());
        assertEquals(0.4f, view.getAlpha());
    }

    @Test void removalFinishesItsFadeBeforeSurvivingControlsMove() {
        var view = new View(new LayoutTestContext());
        view.setAlpha(0.6f);
        var fade = StagedLayoutTransition.standard().fade(view, false);
        fade.setCurrentFraction(0f);
        assertEquals(1f, view.getTransitionAlpha());
        fade.setCurrentFraction(1f);
        assertEquals(0f, view.getTransitionAlpha());
        assertEquals(0.6f, view.getAlpha());
        assertEquals(0.95f, view.getScaleX(), 0.0001f);
    }
}
