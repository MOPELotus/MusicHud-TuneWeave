package indi.mopelotus.musichud.client.ui.hud;

import indi.mopelotus.musichud.client.ui.hud.layout.doc.*;
import indi.mopelotus.musichud.client.ui.render.SceneStyle;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudSignals;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudText;
import indi.mopelotus.musichud.client.ui.hud.presentation.ResolvedLayout;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

class HudLayoutsTest {
    private static final java.util.function.UnaryOperator<String> TRACK = template ->
            HudText.resolve(template, "Morning", "A", "B", "00:00", "04:00", "04:00");
    private static final HudTextMetrics METRICS = new HudTextMetrics() {
        @Override public float displayWidth(String text, float fontSize) {
            return text.length() * fontSize / 2;
        }

        @Override public float lyricsHeight(float line1, float line2, float gap) {
            return line1 + line2 + gap;
        }
    };

    private static ResolvedLayout resolve(int width, int height) {
        var result = HudPresetFixtures.legacyDefault();
        assertTrue(result.ok(), () -> result.issues().toString());
        ClientConfig legacy = (ClientConfig) Proxy.newProxyInstance(ClientConfig.class.getClassLoader(),
                new Class<?>[]{ClientConfig.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getHudHeight" -> height;
                    case "getHudWidth" -> width;
                    case "getHudCornerRadius" -> 8;
                    default -> throw new AssertionError(method);
                });
        var document = HudLayoutMigration.migrate(legacy, result.document());
        var layout = new ResolvedLayout(new SceneStyle(0, 0, 0, 0, 0), METRICS, TRACK);
        layout.apply(document);
        layout.arrange(HudSignals.ALL, 960, 540, 0);
        return layout;
    }

    private static SceneStyle text(ResolvedLayout layout, String id) {
        return layout.textSpecs().stream().filter(spec -> spec.id().equals(id)).findFirst().orElseThrow().style();
    }

    @Test
    void packagedTitleRowsGiveHiddenPlatformSpaceBackToLongTitles() {
        var noPlatform = new HudSignals(true, true, true, true, true, true, true, false);
        for (String name : new String[]{"horizontal", "vertical", "compact"}) {
            var result = new HudLayoutJsonCodec().read(HudPresetFixtures.bundled(name), name);
            assertTrue(result.ok(), result::firstError);
            var layout = new ResolvedLayout(new SceneStyle(0, 0, 0, 0, 0), METRICS,
                    template -> HudText.resolve(template, "Morning".repeat(12), "A", "B", "00:00", "04:00", "04:00"));
            layout.apply(result.document());
            layout.arrange(HudSignals.ALL, 960, 540, 0);
            SceneStyle title = text(layout, HudPresetFixtures.findByName(result.document().root(), "title").id());
            SceneStyle platform = layout.style(HudElementKind.PLATFORM);
            SceneStyle head = layout.style(HudElementKind.HEAD);
            SceneStyle status = layout.style(HudElementKind.STATUS);
            float titleWidth = title.getWidth();
            assertTrue(titleWidth > 0, name);
            assertEquals(platform.getWidth(), platform.getHeight(), 0.01f, name);
            assertBefore(title, platform);
            assertBefore(platform, head);
            assertBefore(head, status);
            assertTrue(status.getX() + status.getWidth() <= layout.contentWidth() + 0.01f, name);
            for (int i = 1; i <= 60; i++) layout.arrange(noPlatform, 960, 540, i * 20_000_000L);
            assertEquals(0, platform.getWidth(), name);
            assertTrue(title.getWidth() > titleWidth, name);
            assertBefore(title, head);
        }
    }

    @Test
    void titleReclaimsHiddenIconsAndClockDoesNotPushArtistOffScreen() {
        var layout = resolve(180, 52);
        SceneStyle title = text(layout, "title");
        SceneStyle platform = layout.style(HudElementKind.PLATFORM);
        float narrowTitle = title.getWidth();
        assertTrue(narrowTitle > 0);
        assertBefore(title, platform);
        assertBefore(platform, layout.style(HudElementKind.HEAD));
        assertBefore(layout.style(HudElementKind.HEAD), layout.style(HudElementKind.STATUS));
        assertBefore(text(layout, "artists"), text(layout, "playTime"));
        assertBefore(text(layout, "playTime"), text(layout, "totalTime"));
        var hidden = new HudSignals(true, false, false, false, false, false, false, false);
        for (int i = 1; i <= 60; i++) layout.arrange(hidden, 960, 540, i * 20_000_000L);
        assertTrue(title.getWidth() > narrowTitle);
        assertEquals(0, platform.getWidth());
        assertEquals(0, text(layout, "playTime").getWidth());
        for (int i = 61; i <= 120; i++) layout.arrange(HudSignals.ALL, 960, 540, i * 20_000_000L);
        assertEquals(narrowTitle, title.getWidth(), 0.01f);
        assertBefore(title, platform);
    }

    @Test
    void migratedDefaultWidthKeepsStatusAndTotalTimeInsideTheContentPadding() {
        var layout = resolve(152, 52);
        float contentRight = layout.contentWidth() - 4f * layout.document().scale();
        for (SceneStyle element : new SceneStyle[]{text(layout, "totalTime"), layout.style(HudElementKind.STATUS)}) {
            assertTrue(element.getWidth() > 0);
            assertEquals(contentRight, element.getX() + element.getWidth(), 0.01f);
        }
    }

    @Test
    void previewZoomAndElementRemovalCannotChangeTheSavedDocumentOrLeaveAStaleCover() {
        var layout = resolve(180, 52);
        var document = layout.document();
        float width = layout.contentWidth();
        layout.setScaleMultiplier(2);
        layout.snapAnimations();
        layout.setExplicitPlacement(8, 12);
        layout.arrange(HudSignals.ALL, 960, 540, 100);
        assertSame(document, layout.document());
        assertEquals(width * 2, layout.contentWidth(), 0.01f);
        assertEquals(8, layout.baseStyle().getX());
        assertEquals(12, layout.baseStyle().getY());
        layout.apply(HudLayoutEdits.remove(document, "cover").document());
        layout.arrange(HudSignals.ALL, 960, 540, 200);
        assertEquals(0, layout.style(HudElementKind.COVER).getWidth());
        assertTrue(layout.hasExplicitPlacement());
        layout.apply(document);
        layout.arrange(HudSignals.ALL, 960, 540, 300);
        assertTrue(layout.style(HudElementKind.COVER).getWidth() > 0);
    }

    @Test
    void resizingPanelScalesContentWithoutWaitingForSizeSprings() {
        var layout = resolve(152, 52);
        float previous = layout.contentHeight();
        layout.apply(layout.document().withScale(layout.document().scale() * 2));
        layout.arrange(HudSignals.ALL, 960, 540, 16_000_000L);
        assertEquals(previous * 2, layout.contentHeight(), 0.01f);
    }

    @Test
    void legacyTomlOutsideSliderBoundsCannotCreateAnUnrenderableDocument() {
        var high = resolve(Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(800f, high.contentWidth(), 0.01f);
        assertEquals(256 / 40f, high.document().scale());
        var low = resolve(Integer.MIN_VALUE, Integer.MIN_VALUE);
        assertEquals(16f, low.contentWidth(), 0.01f);
        assertEquals(16 / 40f, low.document().scale());
        for (var layout : new ResolvedLayout[]{high, low}) {
            assertTrue(new HudLayoutValidator().validate(layout.document()).stream().noneMatch(LayoutIssue::isError));
        }
    }

    @Test
    void narrowPanelsClipOverflowAndKeepGeometryFinite() {
        for (int height : new int[]{16, 20, 24, 32, 40, 52, 96, 256}) {
            for (int width : new int[]{height, height + 16, height + 60, 800}) {
                var layout = resolve(width, height);
                assertEquals(width, layout.contentWidth(), 0.01f);
                assertTrue(Float.isFinite(layout.contentHeight()) && layout.contentHeight() > 0);
                for (var text : layout.textSpecs()) {
                    SceneStyle style = text.style();
                    assertTrue(Float.isFinite(style.getWidth()) && style.getWidth() >= 0);
                    assertTrue(Float.isFinite(style.getHeight()) && style.getHeight() >= 0);
                    if (style.getWidth() > 0 && style.getX() + style.getWidth() > width + 0.01f) {
                        assertTrue(style.isHasClip(), text.id());
                        assertTrue(style.getClipRight() <= width + 0.01f, text.id());
                    }
                }
            }
        }
    }

    @Test
    void templatesTreatTrackMetadataLiterallyAndBoundExpandedStrings() {
        assertEquals("$1 {album} 01:00:01", HudText.resolve("{name} {remaining_time}",
                "$1 {album}", "A", "B", "00:00:00", "01:00:01", "01:00:01"));
        String expanded = HudText.resolve("A{name}".repeat(256), "🎵".repeat(3000), "", "", "", "", "");
        assertEquals(4095, expanded.length());
        assertFalse(Character.isSurrogate(expanded.charAt(0)));
        assertTrue(Character.isLowSurrogate(expanded.charAt(expanded.length() - 1)));
    }

    private static void assertBefore(SceneStyle left, SceneStyle right) {
        assertTrue(right.getWidth() > 0 && left.getX() + left.getWidth() <= right.getX() + 0.01f);
    }
}
