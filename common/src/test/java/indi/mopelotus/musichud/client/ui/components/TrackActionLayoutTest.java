package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.LinearLayout.LayoutParams;
import org.junit.jupiter.api.Test;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.junit.jupiter.api.Assertions.*;

class TrackActionLayoutTest {
    @Test void compactActionsShareDurationRowAndRestoreOriginalWidthsOnExpansion() {
        var context = new LayoutTestContext();
        context.getResources().getDisplayMetrics().setToDefaults();
        var track = new LinearLayout(context);
        var third = new LinearLayout(context);
        var metadata = new LinearLayout(context);
        var provenance = new LinearLayout(context);
        var actions = new LinearLayout(context);
        third.addView(metadata, new LayoutParams(WRAP_CONTENT, MATCH_PARENT));
        third.addView(provenance, new LayoutParams(0, MATCH_PARENT, 1));
        track.addView(third, new LayoutParams(0, track.dp(22), 1));
        var icon = new View(context);
        var label = new View(context);
        actions.addView(icon, new LayoutParams(track.dp(36), track.dp(40)));
        actions.addView(label, new LayoutParams(WRAP_CONTENT, track.dp(40)));
        var layout = new TrackActionLayout(track, third, metadata, provenance, actions);
        assertFalse(layout.update(track.dp(400)));
        assertSame(track, actions.getParent());
        assertTrue(layout.update(track.dp(399)));
        assertSame(third, actions.getParent());
        assertEquals(1f, ((LayoutParams) metadata.getLayoutParams()).weight);
        assertEquals(WRAP_CONTENT, provenance.getLayoutParams().width);
        assertEquals(track.dp(22), icon.getLayoutParams().height);
        assertEquals(track.dp(22), icon.getLayoutParams().width);
        assertEquals(WRAP_CONTENT, label.getLayoutParams().width);
        var extra = new View(context);
        actions.addView(extra, new LayoutParams(track.dp(32), track.dp(40)));
        assertFalse(layout.update(track.dp(410)));
        assertEquals(track.dp(22), extra.getLayoutParams().width);
        assertFalse(layout.update(0));
        assertTrue(layout.update(track.dp(416)));
        assertSame(track, actions.getParent());
        assertEquals(1f, ((LayoutParams) provenance.getLayoutParams()).weight);
        assertEquals(WRAP_CONTENT, metadata.getLayoutParams().width);
        assertEquals(track.dp(36), icon.getLayoutParams().width);
        assertEquals(track.dp(40), icon.getLayoutParams().height);
        assertEquals(track.dp(32), extra.getLayoutParams().width);
        assertEquals(WRAP_CONTENT, label.getLayoutParams().width);
    }
}
