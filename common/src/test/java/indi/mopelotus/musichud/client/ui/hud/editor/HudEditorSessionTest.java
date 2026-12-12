package indi.mopelotus.musichud.client.ui.hud.editor;

import indi.mopelotus.musichud.client.ui.hud.layout.FlexDirection;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudLayoutDocument;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.StyleDoc;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static indi.mopelotus.musichud.client.ui.hud.editor.HudEditorSession.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class HudEditorSessionTest {
    private final HudLayoutDocument original = new HudLayoutDocument(1, 1f,
            new NodeDoc.BoxDoc("root", FlexDirection.ROW, StyleDoc.EMPTY, List.of()));

    @Test
    void invalidAndFailedSavesKeepTheEditorOpenAndAllowRetry() {
        var writes = new ArrayList<HudLayoutDocument>();
        var session = new HudEditorSession("initial", original, (preset, draft) -> {
            assertEquals("initial", preset);
            writes.add(draft);
            return writes.size() == 2;
        });
        var invalid = original.withScale(2f);
        assertEquals(INVALID, session.finish(invalid, false));
        assertTrue(writes.isEmpty());
        var fixed = original.withScale(3f);
        assertEquals(FAILED, session.finish(fixed, true));
        assertEquals(CLOSED, session.finish(fixed, true));
        assertEquals(CLOSED, session.finish(original.withScale(4f), true));
        assertEquals(List.of(fixed, fixed), writes);
    }

    @Test
    void discardPreventsLateDetachWritesAndUnchangedLayoutsPreserveTheOriginalFile() {
        var session = new HudEditorSession("preset", original, (preset, draft) -> fail("discarded"));
        session.discard();
        assertEquals(CLOSED, session.finish(original.withScale(3f), true));
        var unchanged = new HudEditorSession("preset", original, (preset, draft) -> fail("unchanged"));
        assertEquals(CLOSED, unchanged.finish(original.withScale(1f), true));
    }
}
