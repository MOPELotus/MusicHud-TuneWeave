package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModalViewportTest {
    @Test void weightedBodyHonorsTheFinalViewportWithoutDeductingActionsTwice() {
        View content = new View(new LayoutTestContext());
        content.setMinimumHeight(2000);
        var body = Modal.scrollable(content);
        int width = MeasureSpec.makeMeasureSpec(320, MeasureSpec.EXACTLY);
        body.measure(width, MeasureSpec.makeMeasureSpec(450, MeasureSpec.AT_MOST));
        body.measure(width, MeasureSpec.makeMeasureSpec(270, MeasureSpec.EXACTLY));
        assertEquals(270, body.getMeasuredHeight());
        body.measure(width, MeasureSpec.makeMeasureSpec(48, MeasureSpec.AT_MOST));
        assertTrue(body.getMeasuredHeight() > 0 && body.getMeasuredHeight() <= 48);
    }
}
