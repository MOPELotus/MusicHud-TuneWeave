package indi.mopelotus.musichud.client.ui.render.warp;

public enum WarpMeshInterpolation {
    B_SPLINE,
    CATMULL_ROM;

    public String labelKey() {
        return "musichud_tuneweave.warpPreset.interpolation." + name();
    }
}
