package indi.mopelotus.musichud.client.ui.components;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CoverWarpTest {
    @Test
    void eachCycleStartsAtRestAndRetainsTheRecordedFrame() {
        var warp = new CoverWarp();
        var first = warp.mesh(0, 32, 48);
        float[] rest = first.getPositions().clone();
        float[] middle = warp.mesh(5, 32, 48).getPositions();
        assertFalse(Arrays.equals(rest, middle));
        assertFalse(Arrays.equals(middle, warp.mesh(15, 32, 48).getPositions()));
        assertArrayEquals(rest, warp.mesh(9.999f, 32, 48).getPositions(), 1e-6f);
        assertArrayEquals(rest, warp.mesh(10.001f, 32, 48).getPositions(), 1e-6f);
        assertArrayEquals(rest, first.getPositions());
    }

    @Test
    void textureCoordinatesRemainInPixelsAndTrianglesNeverFoldOrUncoverEdges() {
        var warp = new CoverWarp();
        for (int frame = 0; frame < 400; frame++) {
            var mesh = warp.mesh(frame * 0.25f, 32, 48);
            var p = mesh.getPositions();
            var uv = mesh.getTexCoords();
            for (int i = 0; i < uv.length; i += 2) {
                assertTrue(uv[i] >= 0 && uv[i] <= 32 && uv[i + 1] >= 0 && uv[i + 1] <= 48);
                if (uv[i] == 0 || uv[i] == 32 || uv[i + 1] == 0 || uv[i + 1] == 48) {
                    assertEquals(uv[i] / 16 - 1, p[i], 1e-6f);
                    assertEquals(uv[i + 1] / 24 - 1, p[i + 1], 1e-6f);
                }
            }
            var indices = mesh.getIndices();
            float area = 0;
            for (int i = 0; i < indices.length; i += 3) {
                int a = 2 * indices[i], b = 2 * indices[i + 1], c = 2 * indices[i + 2];
                float cross = (p[b] - p[a]) * (p[c + 1] - p[a + 1])
                        - (p[b + 1] - p[a + 1]) * (p[c] - p[a]);
                assertTrue(cross > 0);
                area += cross / 2;
            }
            assertEquals(4f, area, 1e-4f);
        }
    }

    @Test
    void windowUsesTheOnePointFourPulseWithoutAmplifyingInvalidSamples() {
        assertEquals(1f, CoverWarp.zoom(Float.NaN, Float.POSITIVE_INFINITY));
        assertEquals(1f, CoverWarp.zoom(-1, -1));
        assertEquals(1f + 1f / 3f, CoverWarp.zoom(1, 0));
        assertEquals(1.165f, CoverWarp.zoom(0, 1));
        assertEquals(1.4983333f, CoverWarp.zoom(10, 100), 1e-6f);
    }
}
