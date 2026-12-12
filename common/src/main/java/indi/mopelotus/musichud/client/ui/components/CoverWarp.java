package indi.mopelotus.musichud.client.ui.components;

import icyllis.arc3d.sketch.Vertices;

/** A small UI-thread mesh. Both rotating layers sample the same warped artwork each frame. */
final class CoverWarp {
    private static final int CELLS = 12;
    private static final int STRIDE = CELLS + 1;
    private static final int COUNT = STRIDE * STRIDE;
    private static final short[] TRIANGLES = triangles();
    private static final float PERIOD_SECONDS = 10f;
    private static final double TAU = 2 * Math.PI;
    private final float[] positions = new float[COUNT * 2];
    private final float[] uv = new float[COUNT * 2];

    static float zoom(float bass, float mid) {
        // The window uses the 1.4 half-scale pulse. Keep the independently tuned HUD unchanged.
        return 1f + 0.5f * (level(bass) * (2f / 3f) + level(mid) * 0.33f);
    }

    private static float level(float value) {
        return Float.isFinite(value) ? Math.clamp(value, 0f, 1f) : 0f;
    }

    Vertices mesh(float seconds, int width, int height) {
        double cycles = seconds / (double) PERIOD_SECONDS;
        double cycle = Math.floor(cycles);
        double phase = cycles - cycle;
        // A zero slope at both ends hides the change in flow direction between cycles.
        double strength = 0.085 * (0.5 - 0.5 * Math.cos(TAU * phase));
        double time = phase * phase * (3 - 2 * phase) * Math.PI;
        double angle = cycle * 2.399963229728653; // golden angle
        for (int row = 0, i = 0; row <= CELLS; row++) {
            float v = (float) row / CELLS;
            for (int col = 0; col <= CELLS; col++, i += 2) {
                float u = (float) col / CELLS;
                // Pin all four sides. Displacements taper to zero before the image boundary.
                double amplitude = strength * 16 * u * (1 - u) * v * (1 - v);
                double dx = amplitude * Math.sin(TAU * v + angle + time);
                double dy = amplitude * Math.cos(TAU * u - angle + time);
                positions[i] = (float) (2 * (u + dx) - 1);
                positions[i + 1] = (float) (2 * (v + dy) - 1);
                uv[i] = width * u;
                uv[i + 1] = height * v;
            }
        }
        // The recording outlives this frame, so the arrays must be copied before reuse.
        return Vertices.makeCopy(Vertices.kTriangles_VertexMode, COUNT,
                positions, 0, uv, 0, null, 0, TRIANGLES, 0, TRIANGLES.length);
    }

    private static short[] triangles() {
        short[] indices = new short[CELLS * CELLS * 6];
        for (int row = 0, i = 0; row < CELLS; row++) {
            for (int col = 0; col < CELLS; col++) {
                short a = (short) (row * STRIDE + col);
                short b = (short) (a + 1);
                short c = (short) (a + STRIDE);
                short d = (short) (c + 1);
                indices[i++] = a;
                indices[i++] = b;
                indices[i++] = c;
                indices[i++] = c;
                indices[i++] = b;
                indices[i++] = d;
            }
        }
        return indices;
    }
}
