package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import indi.mopelotus.musichud.client.ui.hud.layout.Corners;
import indi.mopelotus.musichud.interfaces.ClientConfig;

import java.util.LinkedHashMap;
import java.util.Map;

/** Folds the legacy panel geometry (width/height/radius) into a layout document. */
public final class HudLayoutMigration {
    /** The legacy layout unit is {@code hudHeight / 40}. */
    private static final float DESIGN_HEIGHT = 40f;

    private HudLayoutMigration() {
    }

    public static HudLayoutDocument migrate(ClientConfig config, HudLayoutDocument base) {
        // The old sliders enforced these limits, but the TOML may have been edited by hand.
        int height = Math.clamp(config.getHudHeight(), 16, 256);
        float scale = height / DESIGN_HEIGHT;
        float width = Math.clamp(config.getHudWidth(), height, 800) / scale;
        float radius = Math.clamp(config.getHudCornerRadius(), 0, height / 2) / scale;
        NodeDoc.BoxDoc root = base.root();
        Map<String, Object> values = new LinkedHashMap<>(root.style().values());
        values.put("width", SizeDoc.fixed(Length.du(width)));
        values.put("radius", new RadiusDoc.Fixed(Corners.all(radius)));
        NodeDoc.BoxDoc migrated = new NodeDoc.BoxDoc(
                root.id(), root.name(), root.direction(), StyleDoc.of(values), root.children());
        return base.withScale(scale).withRoot(migrated);
    }
}
