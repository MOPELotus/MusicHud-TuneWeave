package indi.mopelotus.musichud.client.ui.hud.scene;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.client.ui.hud.HudRendererManager;
import indi.mopelotus.musichud.client.ui.hud.metadata.*;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudText;
import indi.mopelotus.musichud.client.utils.ui.HudLayoutMath;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.hud.layout.Corners;
import indi.mopelotus.musichud.client.ui.hud.layout.TextAlign;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudElementKind;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.ColorDoc;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudLayoutDocument;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudLayoutJsonCodec;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudLayoutMigration;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudTextMetrics;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.Length;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.RadiusDoc;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.SizeDoc;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.StyleDoc;
import indi.mopelotus.musichud.client.ui.hud.presentation.HudSignals;
import indi.mopelotus.musichud.client.ui.hud.presentation.ResolvedLayout;
import indi.mopelotus.musichud.client.ui.hud.renderer.*;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.Logger;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Renders the active layout document against the manager's immutable playback stream. */
public final class HudScene implements HudTextMetrics {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final Logger LOGGER = MusicHud.getLogger(HudScene.class);

    private final AlbumImageRenderer IMAGE_RENDERER = AlbumImageRenderer.getInstance();
    private final PlayingStatusRenderer PLAYING_STATUS_RENDERER = PlayingStatusRenderer.getInstance();
    private final ProgressRenderer PROGRESS_RENDERER = ProgressRenderer.getInstance();
    private final Map<String, TextRenderer> textRenderers = new LinkedHashMap<>();
    private final ScrollingLyricLineRenderer LYRICS_LINE_RENDERER;
    private final PlayerHeadRenderer PLAYER_HEAD_RENDERER;
    private final PlatformIconRenderer PLATFORM_ICON_RENDERER;
    private final HudRenderData artwork;
    private final Map<String, BackgroundSlot> backgroundSlots = new LinkedHashMap<>();
    // The same lock protects manager rendering and editor mutations. Publication of lyrics
    // only takes the lyric renderer's lock; it must never take this lock in reverse order.
    private final HudRendererManager renderLock;
    private volatile HudLayoutDocument currentDocument;
    private ResolvedLayout layout;
    private ResolvedLayout desktopLayout;
    private HudText text = HudText.EMPTY;
    private final Map<String, String> resolvedTexts = new LinkedHashMap<>();
    private List<LyricLine> measuredLyrics = List.of();
    private boolean hasLyrics;

    /** Set while a screen draws the HUD itself (editor preview). */
    private volatile boolean screenOwnedPreview;

    public HudScene(HudRendererManager owner, HudRenderData artwork, PlayerHeadRenderer head,
                    PlatformIconRenderer platform, ScrollingLyricLineRenderer lyrics) {
        renderLock = owner;
        this.artwork = artwork;
        PLAYER_HEAD_RENDERER = head;
        PLATFORM_ICON_RENDERER = platform;
        LYRICS_LINE_RENDERER = lyrics;
    }

    public static HudScene getInstance() {
        return HudRendererManager.getInstance().scene();
    }

    public void setScreenOwnedPreview(boolean owned) {
        screenOwnedPreview = owned;
    }

    public boolean isScreenOwnedPreview() {
        return screenOwnedPreview;
    }

    public Layout baseStyle() {
        return layout == null ? null : layout.baseStyle();
    }

    public float coverSize() {
        if (layout == null) return 0;
        Layout cover = layout.style(HudElementKind.COVER);
        return Math.max(cover.getWidth(), cover.getHeight()) / layout.scaleMultiplier();
    }

    public void setText(HudText text) {
        if (this.text != text) {
            this.text = text;
            resolvedTexts.clear();
        }
    }

    private String resolveText(String template) {
        return resolvedTexts.computeIfAbsent(template, text::resolve);
    }

    /** Applies preview zoom and placement in one layout mutation, so a frame cannot see half of it. */
    public void setPreviewView(float multiplier, float leftGui, float topGui) {
        if (!Float.isFinite(multiplier) || !Float.isFinite(leftGui) || !Float.isFinite(topGui)) {
            return;
        }
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null) {
                return;
            }
            current.setScaleMultiplier(multiplier);
            // Preview zoom rescales the whole layout; the size springs would lag a frame behind.
            current.snapAnimations();
            current.setExplicitPlacement(leftGui, topGui);
            configureRenderers(current);
        }
    }

    /** Editor preview zoom; re-resolves the layout and the renderer font sizes. */
    public void setPreviewScale(float multiplier) {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null || !Float.isFinite(multiplier)) {
                return;
            }
            current.setScaleMultiplier(multiplier);
            // Preview zoom rescales the whole layout; the size springs would lag a frame behind.
            current.snapAnimations();
            configureRenderers(current);
        }
    }

    public void setPreviewPlacement(float leftGui, float topGui) {
        if (!Float.isFinite(leftGui) || !Float.isFinite(topGui)) {
            return;
        }
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current != null) {
                current.setExplicitPlacement(leftGui, topGui);
            }
        }
    }

    public void clearPreviewPlacement() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current != null) {
                current.clearExplicitPlacement();
            }
        }
    }

    /** Applies an edited document to the live scene without touching the preview placement. */
    public void applyDocument(HudLayoutDocument document) {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null || document == null) {
                return;
            }
            resolvedTexts.clear();
            currentDocument = document;
            desktopLayout = null;
            current.apply(document);
            applyConfigPlacement();
            current.arrange(signals(), guiWidth(), guiHeight(),
                    System.nanoTime());
            configureRenderers(current);
        }
    }

    public HudLayoutDocument currentDocument() {
        return currentDocument;
    }

    /** Node geometry for the editor canvas, in GUI units with root-local offsets. */
    public record EditorNode(String id, int depth, boolean box,
                             float left, float top, float width, float height,
                             boolean visible) {
    }

    public record EditorSnapshot(icyllis.modernui.graphics.RectF hudRect,
                                 List<EditorNode> nodes, HudLayoutDocument document) {
    }

    public record DesignSize(float width, float height) {
    }

    public EditorSnapshot editorSnapshot() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            HudLayoutDocument document = currentDocument;
            if (current == null || document == null || current.tree() == null) {
                return null;
            }
            if (current.tree().isDirty()) {
                // Node rects are only valid after a pass; a fresh rebuild starts at zero.
                current.arrange(signals(), guiWidth(), guiHeight(),
                        System.nanoTime());
            }
            List<EditorNode> nodes = new java.util.ArrayList<>();
            collectEditorNodes(document.root(), 0, current.tree(), nodes, true);
            return new EditorSnapshot(hudGuiRect(), nodes, document);
        }
    }

    /** Full design size with every visibleWhen forced true; used by the editor's fit. */
    public DesignSize editorDesignSize() {
        synchronized (renderLock) {
            HudLayoutDocument document = currentDocument;
            if (document == null) {
                return new DesignSize(0f, 0f);
            }
            try {
                ResolvedLayout design = new ResolvedLayout(new Layout("Base", 0, 0, 0, 0, 0), this,
                        this::resolveText);
                design.apply(document);
                design.arrange(HudSignals.ALL, guiWidth(), guiHeight(), System.nanoTime(), true);
                return new DesignSize(design.contentWidth(), design.contentHeight());
            } catch (RuntimeException failure) {
                LOGGER.debug("While measuring the editor design size", failure);
                return new DesignSize(0f, 0f);
            }
        }
    }

    private static void collectEditorNodes(NodeDoc node, int depth,
                                           indi.mopelotus.musichud.client.ui.hud.layout.LayoutTree tree,
                                           List<EditorNode> out, boolean ancestorVisible) {
        indi.mopelotus.musichud.client.ui.hud.layout.LayoutNode layoutNode = tree.node(node.id());
        boolean visible = ancestorVisible && (layoutNode == null || layoutNode.isLayoutVisible());
        if (layoutNode != null) {
            out.add(new EditorNode(node.id(), depth, node instanceof NodeDoc.BoxDoc,
                    layoutNode.getX(), layoutNode.getY(),
                    layoutNode.getWidth(), layoutNode.getHeight(), visible));
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                collectEditorNodes(child, depth + 1, tree, out, visible);
            }
        }
    }

    private HudSignals signals() {
        var lines = NowPlayingInfo.getInstance().snapshot().lyrics();
        if (lines != measuredLyrics) {
            measuredLyrics = lines;
            hasLyrics = lines.stream().anyMatch(line -> line.getType() == LyricLine.Type.NORMAL
                    || line.getType() == LyricLine.Type.RHYTHM);
        }
        return new HudSignals(!text.title().isBlank(), !text.artists().isBlank(), !text.album().isBlank(),
                hasLyrics, PLAYER_HEAD_RENDERER.isVisible(), PLAYING_STATUS_RENDERER.isVisible(),
                !text.idle(), PLATFORM_ICON_RENDERER.isVisible());
    }

    private static float guiWidth() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledWidth();
    }

    private static float guiHeight() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledHeight();
    }

    /** Editing zoom and pan are window-local. Companion always uses the unzoomed document. */
    private ResolvedLayout renderLayout(boolean desktop) {
        if (!desktop || layout == null || layout.scaleMultiplier() == 1f) return layout;
        if (desktopLayout == null) desktopLayout = createLayout(currentDocument);
        return desktopLayout;
    }

    public HudRendererManager.DesktopSize desktopSize() {
        synchronized (renderLock) {
            ResolvedLayout current = renderLayout(true);
            if (current == null) return new HudRendererManager.DesktopSize(
                    clientConfig.getHudWidth(), clientConfig.getHudHeight());
            current.arrange(signals(), guiWidth(), guiHeight(), System.nanoTime());
            return new HudRendererManager.DesktopSize(Math.max(1, (int) Math.ceil(current.contentWidth())),
                    Math.max(1, (int) Math.ceil(current.contentHeight())));
        }
    }

    /** Called under the manager lock, after the frame's playback snapshot was sampled. */
    public void drawFrame(HudRenderContext context, float opacity) {
        ResolvedLayout current = renderLayout(context.isDesktopOrigin());
        if (current == null) return;
        current.baseStyle().setAlpha(opacity);
        PLAYER_HEAD_RENDERER.update();
        current.arrange(signals(), guiWidth(), guiHeight(), System.nanoTime());
        try {
            if (current != layout) configureRenderers(current);
            DynamicStatusUniform.getInstance().setTransitionable(artwork.getTransitionableBackground());
            for (ResolvedLayout.BackgroundRef ref : current.backgroundRefs()) {
                if (ref.style().getWidth() > 0 && ref.style().getHeight() > 0) {
                    backgroundSlots.get(ref.id()).renderer.render(context);
                }
            }
            Layout cover = current.style(HudElementKind.COVER);
            if (cover.getWidth() > 0 && cover.getHeight() > 0) IMAGE_RENDERER.render(context);
            PLATFORM_ICON_RENDERER.render(context);
            PLAYER_HEAD_RENDERER.render(context);
            PLAYING_STATUS_RENDERER.render(context);
            PROGRESS_RENDERER.render(context);
            for (ResolvedLayout.TextSpec spec : current.textSpecs()) {
                TextRenderer renderer = textRenderers.get(spec.id());
                renderer.setText(resolveText(spec.template()));
                if (spec.style().getWidth() > 0 && spec.style().getHeight() > 0) renderer.render(context);
            }
            LYRICS_LINE_RENDERER.render(context);
        } finally {
            if (current != layout) configureRenderers(layout);
        }
    }

    /** Re-reads the anchor and offsets; the layout file owns size, radius and scale. */
    public void updateLayoutFromConfig() {
        synchronized (renderLock) {
            applyConfigPlacement();
        }
    }

    private void applyConfigPlacement() {
        ResolvedLayout current = layout;
        if (current == null) {
            return;
        }
        current.setPlacement(
                HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()));
        current.setOffset(clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY());
    }

    /** Current HUD rect in GUI space, or {@code null} before the first layout. */
    public icyllis.modernui.graphics.RectF hudGuiRect() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null) {
                return null;
            }
            Layout base = current.baseStyle();
            float width = base.getWidth();
            float height = base.getHeight();
            if (width <= 0 || height <= 0) {
                return null;
            }
            if (current.hasExplicitPlacement()) {
                float left = current.explicitLeft();
                float top = current.explicitTop();
                return new icyllis.modernui.graphics.RectF(left, top, left + width, top + height);
            }
            float guiWidth = guiWidth();
            float guiHeight = guiHeight();
            if (guiWidth <= 0 || guiHeight <= 0) {
                return null;
            }
            return HudLayoutMath.computeGuiRect(
                    (int) guiWidth, (int) guiHeight,
                    HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                    VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()),
                    clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY(),
                    Math.round(width), Math.round(height));
        }
    }

    /** Root width in design units; the measured width is used when the root is not fixed. */
    public float rootWidthDu() {
        synchronized (renderLock) {
            HudLayoutDocument document = currentDocument;
            if (document == null) {
                return 0f;
            }
            SizeDoc width = document.root().style().width();
            Length value = width.value();
            if (width.isFixed() && value != null) {
                return value.toPx(1f);
            }
            ResolvedLayout current = layout;
            float scale = document.scale();
            return current == null || scale <= 0 ? 0f : current.contentWidth() / scale;
        }
    }

    /** Writes the root width in design units; the config screen is only a view over the document. */
    public void setRootWidthDu(float widthDu) {
        updateRootStyle("width", SizeDoc.fixed(Length.du(Math.clamp(widthDu, 4f, 4096f))));
    }

    /** Root corner radius in design units, or 0 when the document uses auto/percent. */
    public float rootRadiusDu() {
        HudLayoutDocument document = currentDocument;
        if (document == null) {
            return 0f;
        }
        return document.root().style().radius() instanceof RadiusDoc.Fixed fixed
                ? fixed.corners().topLeft() : 0f;
    }

    /** Root corners in GUI units, per corner, including the document scale. */
    public Corners rootCorners() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            return current == null ? Corners.NONE : current.baseStyle().getCorners();
        }
    }

    public void setRootRadiusDu(float radiusDu) {
        updateRootStyle("radius", new RadiusDoc.Fixed(
                Corners.all(Math.clamp(radiusDu, 0f, 4096f))));
    }

    private void updateRootStyle(String key, Object value) {
        HudLayoutDocument document = currentDocument != null ? currentDocument : loadDocument();
        if (document == null) {
            return;
        }
        NodeDoc.BoxDoc root = document.root();
        java.util.Map<String, Object> values = new java.util.LinkedHashMap<>(root.style().values());
        values.put(key, value);
        HudLayoutDocument updated = document.withRoot(new NodeDoc.BoxDoc(
                root.id(), root.direction(), StyleDoc.of(values), root.children()));
        if (updated.equals(document)) {
            return;
        }
        persistAndApply(updated);
    }

    /** Only present a changed preset after a successful save. */
    private void persistAndApply(HudLayoutDocument updated) {
        if (!HudPresetRepository.save(clientConfig.getActiveLayout(), updated)) {
            LOGGER.warn("Could not persist HUD layout");
            return;
        }
        if (currentDocument == null) {
            refreshStyle();
            return;
        }
        applyDocument(updated);
    }

    /** Scale of the active layout document. */
    public float layoutScale() {
        HudLayoutDocument document = currentDocument;
        return document == null ? 1f : document.scale();
    }

    /** Sets the active layout scale absolutely; used by the panel resize handles. */
    public void setLayoutScale(float scale) {
        HudLayoutDocument document = currentDocument != null ? currentDocument : loadDocument();
        if (document == null) {
            return;
        }
        float target = Math.clamp(scale, 0.25f, 8f);
        if (Math.abs(target - document.scale()) < 1e-4f) {
            return;
        }
        // Legacy mirror only; the document scale is the source of truth.
        HudLayoutDocument updated = document.withScale(target);
        persistAndApply(updated);
        if (updated.equals(currentDocument)) {
            clientConfig.setHudHeight(Math.clamp(Math.round(target * 40f), 16, 256));
            clientConfig.save();
        }
    }

    /** Multiplies the active layout scale. */
    public void scaleLayout(float factor) {
        setLayoutScale(layoutScale() * factor);
    }

    private ResolvedLayout createLayout(HudLayoutDocument document) {
        ResolvedLayout next = new ResolvedLayout(new Layout("Base", 0, 0, 0, 0, 0), this,
                this::resolveText);
        next.setPlacement(HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()));
        next.setOffset(clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY());
        next.apply(document);
        next.arrange(signals(), guiWidth(), guiHeight(), System.nanoTime());
        return next;
    }

    public void refreshStyle() {
        try {
            HudLayoutDocument document = loadDocument();
            if (document == null) return;
            synchronized (renderLock) {
                resolvedTexts.clear();
                ResolvedLayout next = createLayout(document);
                configureRenderers(next);
                currentDocument = document;
                layout = next;
                desktopLayout = null;
            }
        } catch (RuntimeException failure) {
            LOGGER.error("While refreshing HUD style", failure);
        }
    }

    private HudLayoutDocument loadDocument() {
        String id = clientConfig.getActiveLayout();
        if (id == null || id.isBlank()) id = HudPresetRepository.DEFAULT_ID;
        HudLayoutJsonCodec.LoadResult result = HudPresetRepository.load(id);
        logIssues(id, result.issues());
        if (!result.ok() || result.document() == null) {
            // An invalid user copy must never be replaced by the fallback on startup.
            var fallback = HudPresetRepository.loadBuiltIn(HudPresetRepository.DEFAULT_ID);
            if (!fallback.ok()) LOGGER.error("No usable HUD layout, retaining the previous scene");
            return fallback.ok() ? fallback.document() : null;
        }
        if (clientConfig.isHudLayoutMigrated() || !HudPresetRepository.DEFAULT_ID.equals(id)
                || HudPresetRepository.hasUserCopy(id)) return result.document();
        HudLayoutDocument migrated = HudLayoutMigration.migrate(clientConfig, result.document());
        if (HudPresetRepository.save(id, migrated)) {
            clientConfig.setHudLayoutMigrated(true);
            clientConfig.save();
        } else {
            LOGGER.warn("Could not persist the migrated HUD layout");
        }
        return migrated;
    }

    private void logIssues(String id, List<indi.mopelotus.musichud.client.ui.hud.layout.doc.LayoutIssue> issues) {
        for (var issue : issues) {
            if (issue.isError()) {
                LOGGER.warn("HUD layout '{}' {}", id, issue);
            } else {
                LOGGER.info("HUD layout '{}' {}", id, issue);
            }
        }
    }

    @Override
    public float displayWidth(String text, float fontSizePx) {
        return TextRenderer.measureTextWidth(text, fontSizePx);
    }

    @Override
    public float lyricsHeight(float line1Px, float line2Px, float lineSpacingPx) {
        return LYRICS_LINE_RENDERER.measureDisplayHeight(line1Px, line2Px, lineSpacingPx);
    }

    private void configureRenderers(ResolvedLayout current) {
        configureBackgrounds(current);
        HudRenderData cover = new HudRenderData(current.style(HudElementKind.COVER));
        cover.setFallback(artwork);
        IMAGE_RENDERER.configure(cover);
        PLATFORM_ICON_RENDERER.configure(current.style(HudElementKind.PLATFORM));
        configureProgressRenderer(current.style(HudElementKind.PROGRESS));

        PLAYING_STATUS_RENDERER.configure(current.style(HudElementKind.STATUS));
        PLAYING_STATUS_RENDERER.setVisibility(true);
        PLAYER_HEAD_RENDERER.configure(current.style(HudElementKind.HEAD));
        configureTextRenderers(current);

        LYRICS_LINE_RENDERER.setLayout(current.style(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLine1Height(current.fontSize(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLine2Height(current.subFontSize(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLineSpacing(current.lineSpacing(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setUnsungColor(colorOr(current.lyricsColor(), Theme.HUD_FADE_COLOR));
        LYRICS_LINE_RENDERER.setHighlightColor(
                colorOr(current.lyricsHighlightColor(), Theme.HUD_EMPHASIZE_COLOR));
        LYRICS_LINE_RENDERER.setTranslationColor(
                colorOr(current.lyricsTranslationColor(), Theme.HUD_FADE_COLOR));
    }

    /** Reuses one renderer per text component; document order is kept by the specs list. */
    private void configureTextRenderers(ResolvedLayout current) {
        Set<String> live = new HashSet<>();
        for (ResolvedLayout.TextSpec spec : current.textSpecs()) {
            live.add(spec.id());
            TextRenderer renderer = textRenderers.computeIfAbsent(spec.id(), id -> new TextRenderer());
            renderer.configure(spec.style(), colorOr(spec.color(), Theme.NORMAL_TEXT_COLOR),
                    textPosition(spec.align()), spec.fontSize(), spec.marquee());
        }
        textRenderers.keySet().retainAll(live);
    }

    private static int colorOr(ColorDoc color, int fallback) {
        return color == null ? fallback : color.value();
    }

    private static TextRenderer.Position textPosition(TextAlign align) {
        return switch (align) {
            case LEFT -> TextRenderer.Position.LEFT;
            case CENTER -> TextRenderer.Position.CENTER;
            case RIGHT -> TextRenderer.Position.RIGHT;
        };
    }

    private void configureProgressRenderer(Layout hudStyle) {
        PROGRESS_RENDERER.setProgressData(new ProgressBarData(
                hudStyle,
                Theme.HUD_PROGRESS_LEFT,
                Theme.HUD_PROGRESS_CURRENT,
                Theme.HUD_PROGRESS_BACKGROUND,
                hudStyle.getHeight() * 6,
                2f,
                0.01f
        ));
    }

    private void configureBackgrounds(ResolvedLayout current) {
        Set<String> live = new HashSet<>();
        for (ResolvedLayout.BackgroundRef ref : current.backgroundRefs()) {
            live.add(ref.id());
            BackgroundSlot slot = backgroundSlots.computeIfAbsent(ref.id(), id -> new BackgroundSlot());
            HudRenderData data = new HudRenderData(ref.style());
            data.setFallback(artwork);
            slot.renderer.configure(data, ref.doc(), current.baseStyle());
        }
        backgroundSlots.keySet().retainAll(live);
    }

    private static final class BackgroundSlot {
        private final BackgroundRenderer renderer = new BackgroundRenderer();
    }
}
