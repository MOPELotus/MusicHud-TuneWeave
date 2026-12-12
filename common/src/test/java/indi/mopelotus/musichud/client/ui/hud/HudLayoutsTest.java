package indi.mopelotus.musichud.client.ui.hud;

import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudLayouts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HudLayoutsTest {
    @Test
    void titleReclaimsHiddenIconsAndClockDoesNotPushArtistOffScreen() {
        HudLayouts layout = HudLayouts.create(new Layout("Base", 100, 200, 180, 52, 8));
        layout.arrange(true, true, true, 48);
        Layout title = layout.getTitleStyle();
        float narrowTitle = title.getWidth();
        assertTrue(narrowTitle > 0);
        assertBefore(title, layout.getPlatformStyle());
        assertBefore(layout.getPlatformStyle(), layout.getHeadStyle());
        assertBefore(layout.getHeadStyle(), layout.getStatusStyle());
        assertBefore(layout.getArtistsStyle(), layout.getPlayTimeStyle());
        assertEquals(48f, layout.getPlayTimeStyle().getWidth(), 0.01f);
        layout.arrange(false, false, false, 500);
        assertTrue(title.getWidth() > narrowTitle);
        assertEquals(0f, layout.getPlayTimeStyle().getWidth());
        assertEquals(title.getWidth(), layout.getArtistsStyle().getWidth(), 0.01f);
        layout.arrange(true, true, true, 48);
        assertEquals(narrowTitle, title.getWidth(), 0.01f);
        assertBefore(layout.getArtistsStyle(), layout.getPlayTimeStyle());
    }

    @Test
    void compactEditorPreviewDropsRowsWithoutDrawingOutsidePanel() {
        for (int height : new int[] {16, 20, 24, 32, 40, 52, 96, 256}) {
            for (int width : new int[] {height, height + 16, height + 60, 800}) {
                HudLayouts layout = HudLayouts.create(new Layout("Base", 0, 0, width, height, 12));
                layout.arrange(true, true, true, 48);
                for (Layout box : new Layout[] {layout.getTitleStyle(), layout.getImageStyle(),
                        layout.getPlatformStyle(), layout.getHeadStyle(), layout.getStatusStyle(),
                        layout.getLyricsStyle(), layout.getArtistsStyle(), layout.getPlayTimeStyle(),
                        layout.getProgressStyle()}) {
                    if (box.getWidth() <= 0 || box.getHeight() <= 0) continue;
                    String slot = box.getTargetElementName() + " in " + width + "x" + height;
                    assertTrue(box.getX() >= 0 && box.getY() >= 0, slot);
                    assertTrue(box.getX() + box.getWidth() <= width + 0.01f, slot);
                    assertTrue(box.getY() + box.getHeight() <= height + 0.01f, slot);
                }
            }
        }
    }

    private static void assertBefore(Layout left, Layout right) {
        assertTrue(right.getWidth() > 0 && left.getX() + left.getWidth() <= right.getX() + 0.01f);
    }
}
