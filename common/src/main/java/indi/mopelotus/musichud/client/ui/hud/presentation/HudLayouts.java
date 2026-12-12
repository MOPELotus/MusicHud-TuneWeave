package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.client.ui.hud.layout.*;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import lombok.Getter;

import static indi.mopelotus.musichud.client.ui.hud.layout.AlignItems.CENTER;
import static indi.mopelotus.musichud.client.ui.hud.layout.AlignItems.STRETCH;

/**
 * HUD layout definition: derives element styles and sizes from the panel bounds and builds the
 * layout tree whose nodes drive the HUD scene elements.
 */
@Getter
public final class HudLayouts {
    private final Layout baseStyle;
    private final Layout imageStyle;
    private final Layout titleStyle;
    private final Layout platformStyle;
    private final Layout headStyle;
    private final Layout statusStyle;
    private final Layout lyricsStyle;
    private final Layout artistsStyle;
    private final Layout playTimeStyle;
    private final Layout progressStyle;

    private final float contentPadding;
    private final float contentInterval;
    private final float titleSize;
    private final float infoTextSize;
    private final float lyricsSize;
    private final float subLyricsSize;
    private final float progressHeight;

    private final LayoutTree tree;
    private final LayoutNode platformNode;
    private final LayoutNode headNode;
    private final LayoutNode statusNode;
    private final LayoutNode playTimeNode;
    private boolean lastPlatformVisible;
    private boolean lastHeadVisible;
    private boolean lastStatusVisible;
    private float lastPlayTimeWidth = Float.NaN;

    HudLayouts(Layout baseStyle) {
        this.baseStyle = baseStyle;
        if (baseStyle.getRadius() > baseStyle.getHeight() / 2) {
            baseStyle.setRadius(baseStyle.getHeight() / 2);
        }
        float height = baseStyle.getHeight();
        contentPadding = Math.max(height / 10, 3);
        float imageSize = height - 2 * contentPadding;
        float contentHeight = height - 2 * contentPadding;
        float contentWidth = baseStyle.getWidth() - imageSize - 3 * contentPadding - baseStyle.getRadius() / 3;
        float contentUnit = Math.max(contentHeight / 32f, 1);
        titleSize = contentUnit * 7;
        infoTextSize = contentUnit * 5.5f;
        progressHeight = contentUnit * 2;
        lyricsSize = contentUnit * 6;
        subLyricsSize = contentUnit * 5;
        float lyricsMinHeight = lyricsSize + subLyricsSize + Math.min(contentUnit * 2.5f, 2f);
        contentInterval = Math.min(contentUnit * 2.5f, 2f);

        float imageRadius = Math.clamp(baseStyle.getRadius() - contentPadding, 0, imageSize / 2f);
        imageStyle = new Layout("Album", 0, 0, imageSize, imageSize, imageRadius);
        titleStyle = Layout.ofTextLayout("Title", 0, 0, contentWidth, titleSize);
        platformStyle = new Layout("PlatformIcon", 0, 0, titleSize, titleSize, 0);
        headStyle = new Layout("PlayerHead", 0, 0, titleSize, titleSize, 0);
        statusStyle = new Layout("Status", 0, 0, titleSize, titleSize, 0);
        lyricsStyle = new Layout("MainContent", 0, 0, contentWidth, lyricsMinHeight, 0);
        artistsStyle = Layout.ofTextLayout("InfoText", 0, 0, contentWidth, infoTextSize);
        playTimeStyle = Layout.ofTextLayout("PlayTimeText", 0, 0, 0, infoTextSize);
        progressStyle = new Layout("Progress", 0, 0, contentWidth, progressHeight, progressHeight / 2);
        imageStyle.setParent(baseStyle);
        titleStyle.setParent(baseStyle);
        platformStyle.setParent(baseStyle);
        headStyle.setParent(baseStyle);
        statusStyle.setParent(baseStyle);
        lyricsStyle.setParent(baseStyle);
        artistsStyle.setParent(baseStyle);
        playTimeStyle.setParent(baseStyle);
        progressStyle.setParent(baseStyle);

        LayoutSlotRegistry slots = new LayoutSlotRegistry();
        slots.register("cover", imageStyle);
        slots.register("title", titleStyle);
        slots.register("platform", platformStyle);
        slots.register("head", headStyle);
        slots.register("status", statusStyle);
        slots.register("lyrics", lyricsStyle);
        slots.register("artists", artistsStyle);
        slots.register("playtime", playTimeStyle);
        slots.register("progress", progressStyle);

        float headGap = Math.max(4, contentInterval);
        var spec = Layouts.hbox(root -> root
                .padding(contentPadding, contentPadding, contentPadding + baseStyle.getRadius() / 3, contentPadding)
                .gap(contentPadding)
                .alignItems(STRETCH)
                .child(Layouts.leaf("cover", leaf -> leaf.height(SizeSpec.FILL).aspectRatio(1)))
                .child(Layouts.vbox(content -> content
                        .grow(1)
                        .height(SizeSpec.FILL)
                        .alignItems(STRETCH)
                        .padding(0, 1, 0, 0)
                        .gap(0)
                        .justifyContent(JustifyContent.CENTER_IF_SINGLE)
                        .child(Layouts.hbox(titleRow -> titleRow
                                .height(titleSize)
                                .alignItems(CENTER)
                                .justifyContent(JustifyContent.END)
                                .margin(0, 0, 0, contentInterval / 2)
                                .child(Layouts.leaf("title", leaf -> leaf.grow(1).height(titleSize)))
                                .child(Layouts.leaf("platform", leaf -> leaf
                                        .width(titleSize)
                                        .height(titleSize)
                                        .margin(headGap, 0, 0, 0)
                                        .overflowOrder(20)
                                        .hideOnOverflow(true)))
                                .child(Layouts.leaf("head", leaf -> leaf
                                        .overflowOrder(30)
                                        .hideOnOverflow(true)
                                        .width(titleSize)
                                        .height(titleSize)
                                        .margin(headGap, 0, 0, 0)))
                                .child(Layouts.leaf("status", leaf -> leaf
                                        .margin(headGap, 0, 0, 0)
                                        .width(titleSize)
                                        .height(titleSize)
                                        .overflowOrder(10)
                                        .hideOnOverflow(true)
                                        .minWidth(titleSize)))
                        ))
                        .child(Layouts.vbox(middle -> middle
                                .grow(1)
                                .alignItems(STRETCH)
                                .collapseWhenEmptyAndTrailing(true)
                                .child(Layouts.leaf("lyrics", leaf -> leaf
                                        .height(SizeSpec.FILL)
                                        .hideOnOverflow(true)
                                        .minHeight(lyricsMinHeight)))
                        ))
                        .child(Layouts.hbox(infoRow -> infoRow
                                .height(infoTextSize)
                                .gap(contentInterval)
                                .overflowOrder(20)
                                .hideOnOverflow(true)
                                .minHeight(infoTextSize)
                                .child(Layouts.leaf("artists", leaf -> leaf
                                        .grow(1)
                                        .shrink(1)
                                        .minWidth(0)
                                        .height(infoTextSize)))
                                .child(Layouts.leaf("playtime", leaf -> leaf
                                        .hideOnOverflow(true)
                                        .height(infoTextSize)
                                        .shrink(0)
                                        .minWidth(0)))
                        ))
                        .child(Layouts.leaf("progress", leaf -> leaf
                                .height(progressHeight)
                                .overflowOrder(10)
                                .hideOnOverflow(true)
                                .minHeight(progressHeight)
                                .margin(0, contentInterval / 2, 0, 1)))
                )));
        tree = LayoutCompiler.compile(spec, slots);
        platformNode = tree.node("platform");
        headNode = tree.node("head");
        statusNode = tree.node("status");
        playTimeNode = tree.node("playtime");
    }

    public static HudLayouts create(Layout baseStyle) {
        return new HudLayouts(baseStyle);
    }

    public synchronized void arrange(boolean platformVisible, boolean headVisible, boolean statusVisible, float playTimeWidth) {
        boolean changed = lastPlatformVisible != platformVisible
                || lastHeadVisible != headVisible
                || lastStatusVisible != statusVisible
                || lastPlayTimeWidth != playTimeWidth;
        if (changed) {
            lastPlatformVisible = platformVisible;
            platformNode.setVisible(platformVisible);
            lastHeadVisible = headVisible;
            lastStatusVisible = statusVisible;
            lastPlayTimeWidth = playTimeWidth;
            headNode.setVisible(headVisible);
            statusNode.setVisible(statusVisible);
            playTimeNode.setWidth(Math.max(0, playTimeWidth));
            tree.invalidate();
        }
        tree.measureAndArrange(baseStyle.getWidth(), baseStyle.getHeight());
    }
}
