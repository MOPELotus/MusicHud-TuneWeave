package indi.mopelotus.musichud.client.utils.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanelStyleTest {
    @Test
    void fillClampsBrightnessAndOpacityIndependently() {
        assertEquals(0x007F7F7F, PanelStyle.fillColor(-1, 2));
        assertEquals(0xFF000000, PanelStyle.fillColor(2, -1));
        assertEquals(0x80404040, PanelStyle.fillColor(0.5, 0.5));
    }

    @Test
    void strokeUsesHalfTheClampedOpacityAndConstantGray() {
        assertEquals(0x007F7F7F, PanelStyle.borderColor(-1));
        assertEquals(0x407F7F7F, PanelStyle.borderColor(0.5));
        assertEquals(0x807F7F7F, PanelStyle.borderColor(2));
    }
}
