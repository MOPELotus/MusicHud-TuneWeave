package indi.mopelotus.musichud.client.ui.hud;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundShaderContractTest {
    @Test
    void paletteSharesDriveWeightsAndMaskControlsOpacity() throws Exception {
        String vertex = readShader("background.vsh");
        String fragment = readShader("background.fsh");
        assertTrue(vertex.contains("f_Color = Color;"));
        assertTrue(fragment.contains("u_Dark.a - 0.25"));
        assertTrue(fragment.contains("fragColor = vec4(rgb, mask * f_Color.a)"));
        assertFalse(fragment.contains("alpha * mask"));
    }

    private String readShader(String file) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream(
                "/assets/musichud_tuneweave/shaders/core/" + file)) {
            assertNotNull(stream, file);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
