package indi.mopelotus.musichud.client.ui.hud.pipelines;

import com.mojang.blaze3d.vertex.VertexConsumer;
import indi.mopelotus.musichud.client.ui.hud.layout.Corners;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.BackgroundDoc;

/**
 * Per-element data goes in the vertices, since Minecraft can batch all backgrounds
 * with a single uniform binding. UV0 carries signed local coordinates. The two
 * 16-bit UV2 components carry four corner fractions and a blur/vividness pair.
 * Album and progress use only the color attribute for their four corner fractions.
 */
public record HudQuadStyle(int color, int corners, int sampling, boolean background) {
    public static HudQuadStyle shape(Corners corners, float width, float height) {
        float half = Math.min(width, height) * 0.5f;
        return new HudQuadStyle(packCorners(corners, half, 8), 0, 0, false);
    }

    public static HudQuadStyle background(Corners corners, float width, float height, float alpha,
                                          BackgroundDoc doc, float defaultMix, float defaultOverlay,
                                          float defaultBrightness, int defaultBlur, boolean hasScene) {
        float half = Math.min(width, height) * 0.5f;
        int color = channel(alpha) << 24
                | channel(doc.mix() < 0 ? defaultMix : doc.mix()) << 16
                | channel(doc.blackOverlay() < 0 ? defaultOverlay : doc.blackOverlay()) << 8
                | channel(doc.darken() < 0 ? defaultBrightness : 1f - doc.darken());
        int blur = Math.clamp(doc.blur() < 0 ? defaultBlur : Math.round(doc.blur()), 0, 1024);
        int vividness = Math.round(Math.clamp(doc.vividnessMix(), 0f, 1f) * 31);
        // Zero encodes an absent scene, one an unblurred scene.
        int sampling = (vividness << 11) | (hasScene ? blur + 1 : 0);
        return new HudQuadStyle(color, packCorners(corners, half, 4), sampling, true);
    }

    private static int channel(float value) {
        return Math.round(Math.clamp(value, 0f, 1f) * 255);
    }

    private static int packCorners(Corners corners, float half, int bits) {
        if (!(half > 0)) return 0;
        int max = (1 << bits) - 1;
        // In RGBA order, top-left, top-right, bottom-right, bottom-left.
        return Math.round(Math.clamp(corners.topLeft() / half, 0f, 1f) * max) << (bits * 2)
                | Math.round(Math.clamp(corners.topRight() / half, 0f, 1f) * max) << bits
                | Math.round(Math.clamp(corners.bottomRight() / half, 0f, 1f) * max)
                | Math.round(Math.clamp(corners.bottomLeft() / half, 0f, 1f) * max) << (bits * 3);
    }

    public void write(VertexConsumer vertex, float x, float y) {
        vertex.setColor(color);
        if (background) vertex.setUv(x, y).setUv2(corners, sampling);
    }
}
