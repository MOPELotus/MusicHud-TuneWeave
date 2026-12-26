package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.mopelotus.musichud.client.ui.hud.layout.FlexDirection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HudLayoutDocumentTest {
    private final HudLayoutJsonCodec codec = new HudLayoutJsonCodec();

    @Test
    void packagedPresetRoundTripsIncludingTheTuneWeaveSource() {
        var result = HudPresetFixtures.legacyDefault();
        assertTrue(result.ok(), result::firstError);
        var doc = result.document();
        var platform = assertInstanceOf(NodeDoc.LeafDoc.class, HudLayoutEdits.findNode(doc.root(), "platform"));
        assertEquals(HudElementKind.PLATFORM, platform.kind());
        assertEquals("platform", platform.style().text("visibleWhen"));
        var saved = codec.read(JsonParser.parseString(codec.write(doc)).getAsJsonObject(), "saved");
        assertTrue(saved.ok(), saved::firstError);
        assertEquals(doc, saved.document());
    }

    @Test
    void detachedFixedElementsCanBeReinsertedWithoutMutatingEarlierSnapshots() {
        var original = HudPresetFixtures.legacyDefault().document();
        var wrapped = HudLayoutEdits.wrap(original, "platform", FlexDirection.ROW);
        String wrapper = wrapped.selectedId();
        assertNotNull(wrapper);
        assertNull(HudLayoutEdits.findNode(original.root(), wrapper));
        var detached = HudLayoutEdits.remove(wrapped.document(), wrapper).document();
        assertNull(HudLayoutEdits.findNode(detached.root(), "platform"));
        var parked = detached.unused().getFirst();
        assertEquals("platform", parked.id());
        var restored = HudLayoutEdits.insert(detached, detached.root().id(), 0, parked).document();
        assertTrue(restored.unused().isEmpty());
        assertEquals(0, HudLayoutEdits.indexOf(restored, "platform"));
        assertEquals(wrapper, HudLayoutEdits.parentOf(wrapped.document(), "platform"));
        assertFalse(codec.write(detached).contains("\"unused\""));
    }

    @Test
    void invalidMovesAndNameConflictsPreserveTheTree() {
        var doc = HudPresetFixtures.legacyDefault().document();
        var parent = HudLayoutEdits.parentOf(doc, "platform");
        var wrapped = HudLayoutEdits.wrap(doc, "platform", FlexDirection.COLUMN);
        var next = wrapped.document();
        assertSame(next, HudLayoutEdits.moveTo(next, parent, wrapped.selectedId(), 0).document());
        assertSame(next, HudLayoutEdits.remove(next, next.root().id()).document());
        var renamed = HudLayoutEdits.rename(next, wrapped.selectedId(), "platform");
        assertEquals(wrapped.selectedId(), renamed.selectedId());
        assertEquals("platform_1", HudLayoutEdits.findNode(renamed.document().root(), renamed.selectedId()).name());
    }

    @Test
    void rejectsInvalidNumbersTypesAndExcessiveNestingWithoutThrowing() {
        for (String json : List.of(
                "{\"root\":{\"id\":\"r\"},\"scale\":1e999}",
                "{\"root\":{\"id\":\"r\"},\"version\":null}",
                "{\"root\":{\"id\":\"r\"},\"version\":{}}",
                "{\"root\":{\"id\":\"r\"},\"scale\":null}",
                "{\"root\":{\"id\":\"r\"},\"scale\":-1}",
                "{\"root\":{\"id\":\"r\"},\"version\":1.9}",
                "{\"root\":{\"id\":\"r\",\"width\":\"1e99px\"}}",
                "{\"root\":{\"id\":\"r\",\"width\":true}}",
                "{\"root\":{\"id\":\"r\",\"background\":{\"mix\":\"NaN\"}}}",
                "{\"root\":{\"id\":\"r\",\"visibleWhen\":\"bogus\"}}",
                "{\"root\":{\"id\":\"r\",\"children\":[{\"id\":\"r\"}]}}",
                "{\"root\":{\"id\":\"r\",\"background\":{},\"children\":[{\"id\":\"a\",\"background\":{}}]}}",
                "{\"root\":{\"id\":[]}}")) {
            assertFalse(codec.read(JsonParser.parseString(json).getAsJsonObject(), "test").ok(), json);
        }
        JsonObject nested = JsonParser.parseString("{\"root\":{\"id\":\"r\"}}").getAsJsonObject();
        nested.add("recursive", nested);
        assertFalse(codec.read(nested, "test").ok());
    }

    @Test
    void wrapDepthLimitAppliesToBothImmediatePreviewAndLoadedFiles() {
        var doc = HudPresetFixtures.legacyDefault().document();
        for (int i = 0; i < 15; i++) {
            doc = HudLayoutEdits.wrap(doc, "platform", FlexDirection.COLUMN).document();
        }
        assertSame(doc, HudLayoutEdits.wrap(doc, "platform", FlexDirection.COLUMN).document());
        assertTrue(new HudLayoutValidator().validate(doc).isEmpty());
        var wrapper = new NodeDoc.BoxDoc("extra", FlexDirection.ROW, StyleDoc.EMPTY, List.of(doc.root()));
        var tooDeep = JsonParser.parseString(codec.write(doc.withRoot(wrapper))).getAsJsonObject();
        assertFalse(codec.read(tooDeep, "test").ok());
    }

    @Test
    void conditionsRespectBooleanPrecedenceAndRejectUnsafeExpressions() {
        var expression = HudCondition.parse("platform && !playerHead || (lyrics && album)");
        assertTrue(expression.isValid());
        assertTrue(expression.test("platform"::equals));
        assertTrue(expression.test(List.of("album", "lyrics")::contains));
        assertFalse(expression.test(List.of("platform", "playerhead")::contains));
        assertFalse(HudCondition.parse("!(".repeat(5000)).isValid());
        assertFalse(HudCondition.parse("missing || true").isValid());
    }
}
