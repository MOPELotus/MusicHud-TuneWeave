package indi.mopelotus.musichud.client.ui.hud.renderer;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** UI thread publishes device pixels only. The render thread never touches a ModernUI view. */
public final class EditorBackdropRegions {
    private static final ConcurrentHashMap<Object, Panel> panels = new ConcurrentHashMap<>();

    private EditorBackdropRegions() {}

    public record Panel(int surfaceWidth, int surfaceHeight, int left, int top, int right, int bottom,
                        int corner, int radius, float alpha) {
        boolean visible(int width, int height) {
            return surfaceWidth == width && surfaceHeight == height && radius > 0 && alpha > 0.001f
                    && Math.max(0, left) < Math.min(width, right) && Math.max(0, top) < Math.min(height, bottom);
        }
    }

    public static void show(Object key, Panel panel) {
        panels.put(key, panel);
    }

    public static void hide(Object key) {
        panels.remove(key);
    }

    static List<Panel> snapshot(int width, int height) {
        return panels.values().stream().filter(panel -> panel.visible(width, height)).toList();
    }
}
