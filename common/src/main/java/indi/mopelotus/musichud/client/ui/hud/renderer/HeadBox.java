package indi.mopelotus.musichud.client.ui.hud.renderer;

/** Square avatar centered in the editor box, with an integral pixel count per face texel. */
record HeadBox(float x, float y, float side) {
    static final float FACE_SCALE = 0.87f;

    static HeadBox snap(float x, float y, float width, float height, float scale) {
        float available = Math.min(width, height);
        float face = Math.max(8f, Math.round(available * FACE_SCALE * scale / 8f) * 8f) / scale;
        float side = face / FACE_SCALE;
        if (side > available * 1.25f) side = available;
        return new HeadBox(x + (width - side) / 2f, y + (height - side) / 2f, side);
    }
}
