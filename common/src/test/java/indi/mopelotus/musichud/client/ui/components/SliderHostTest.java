package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.FrameLayout;
import org.junit.jupiter.api.Test;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static org.junit.jupiter.api.Assertions.*;

class SliderHostTest {
    @Test void narrowingAndRestoringTheSettingsColumnKeepsTheSliderAlignedAndInteractive() {
        checkResize(1f);
        checkResize(2f);
    }

    private static void checkResize(float scale) {
        var context = new LayoutTestContext();
        // A raw headless DisplayMetrics starts at zero density, which collapses every dp to zero.
        var metrics = context.getResources().getDisplayMetrics();
        metrics.setToDefaults();
        metrics.density = scale;
        metrics.scaledDensity = scale;
        var host = new SliderHost(context);
        assertEquals(Math.round(40 * scale), host.dp(40));
        var slider = new View(context);
        host.addView(slider, new FrameLayout.LayoutParams(MATCH_PARENT, host.dp(20)));

        for (int width : new int[]{500, 25, 0, 39, 40, 240}) {
            host.measure(MeasureSpec.makeMeasureSpec(host.dp(width), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(host.dp(48), MeasureSpec.EXACTLY));
            host.layout(0, 0, host.getMeasuredWidth(), host.getMeasuredHeight());
            assertEquals(width >= 40, slider.getVisibility() == View.VISIBLE);
            if (width >= 40) {
                assertEquals(host.dp(Math.min(width, 210)), slider.getWidth());
                assertEquals(host.getWidth(), slider.getRight());
                assertEquals((host.getHeight() - slider.getHeight()) / 2, slider.getTop());
            }
        }
    }
}
