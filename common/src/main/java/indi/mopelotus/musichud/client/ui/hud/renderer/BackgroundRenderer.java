package indi.mopelotus.musichud.client.ui.hud.renderer;

import icyllis.modernui.mc.ModernUIMod;
import indi.mopelotus.musichud.client.ui.hud.metadata.DynamicStatusUniform;
import indi.mopelotus.musichud.client.ui.hud.metadata.HudRenderData;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.client.ui.hud.metadata.ThemedColors;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderPipelines;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.client.ui.hud.layout.doc.BackgroundDoc;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudQuadStyle;
import indi.mopelotus.musichud.client.ui.render.FluidBackgroundSettings;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;

public class BackgroundRenderer implements HudRenderer {
    private static volatile BackgroundRenderer instance;
    private HudRenderData currentData;
    private Layout root;
    private BackgroundDoc background = BackgroundDoc.DEFAULT;
    private final DynamicStatusUniform dynamicStatusUniform = DynamicStatusUniform.getInstance();

    public static BackgroundRenderer getInstance() {
        if (instance == null) {
            synchronized (BackgroundRenderer.class) {
                if (instance == null)
                    instance = new BackgroundRenderer();
            }
        }
        return instance;
    }

    public void configure(HudRenderData data) {
        configure(data, BackgroundDoc.DEFAULT, data == null ? null : data.getLayout());
    }

    public void configure(HudRenderData data, BackgroundDoc doc, Layout root) {
        this.currentData = data;
        this.background = doc == null ? BackgroundDoc.DEFAULT : doc;
        this.root = root;
    }

    private static final int SWATCH_SIZE = 20;
    private static final int PADDING = 4;
    private static final int START_X = 4;
    private static final int START_Y = 4;

    public void drawColorDebug(HudRenderContext renderContext, ThemedColors colors) {
        if (colors == null) return;
        int currentY = START_Y;
        drawColorDebugLine(renderContext, currentY, colors.primary, "Primary");
        currentY += SWATCH_SIZE + PADDING;
        drawColorDebugLine(renderContext, currentY, colors.secondary, "Secondary");
        currentY += SWATCH_SIZE + PADDING;
        drawColorDebugLine(renderContext, currentY, colors.bright, "Bright");
        currentY += SWATCH_SIZE + PADDING;
        drawColorDebugLine(renderContext, currentY, colors.dark, "Dark");
    }

    private static void drawColorDebugLine(HudRenderContext renderContext, int currentY, int color, String label) {
        int opaque = 0xFF000000 | (color & 0x00FFFFFF);
        int share = (color >>> 24) & 0xFF;
        renderContext.fill(START_X, currentY, START_X + SWATCH_SIZE, currentY + SWATCH_SIZE, 0xFF000000);
        renderContext.fill(START_X + 1, currentY + 1, START_X + SWATCH_SIZE - 1, currentY + SWATCH_SIZE - 1, opaque);
        String hex = String.format("#%06X A=%d", color & 0x00FFFFFF, share);
        renderContext.drawString(Minecraft.getInstance().font, label + ": " + hex,
                START_X + SWATCH_SIZE + PADDING, currentY + (SWATCH_SIZE - 8) / 2, 0xFFFFFFFF, true);
    }

    @Override
    public void render(HudRenderContext hudRenderContext) {
        if (currentData == null) return;

        Layout layout = currentData.getLayout();
        if (layout == null || root == null || layout.getWidth() <= 0 || layout.getHeight() <= 0
                || layout.getEffectiveAlpha() <= 0) return;
        var transition = currentData.getTransitionableBackground();
        if (transition == null) return;
        dynamicStatusUniform.setTransitionable(transition);
        var mixed = transition.getMixed();
        var art = AlbumImageRenderer.getInstance().artwork(transition);
        ClientConfig config = ClientConfig.getInstance();
        float defaultMix = (float) config.getHudBackgroundFluidOpacity();
        float mix = background.mix() < 0 ? defaultMix : background.mix();
        var scene = HudSceneCapture.reserve(hudRenderContext.isDesktopOrigin(),
                !art.available() || mix < 1f || background.vividnessMix() > 0);
        mixed.setCoverAvailable(art.available());
        mixed.setCaptureAvailable(scene != null);
        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        // All declared samplers must be bound on Vulkan, even when their branch is inactive.
        var textures = new TextureSetup(scene != null ? scene : art.current().getTextureView(),
                art.current().getTextureView(), art.next().getTextureView(), linear, linear, linear);

        HudQuadStyle style = HudQuadStyle.background(layout.getCorners(), layout.getWidth(), layout.getHeight(),
                layout.getEffectiveAlpha(), background, defaultMix, (float) config.getHudBackgroundSamplingBlackOverlay(),
                FluidBackgroundSettings.BACKGROUND_OVERALL_BRIGHTNESS, config.getHudBackgroundBlurRadius(), scene != null);
        Layout.AbsolutePosition center = layout.calcAbsoluteCenterPosition(hudRenderContext);
        Layout.AbsolutePosition origin = root.calcAbsoluteCenterPosition(hudRenderContext);
        var pose = hudRenderContext.currentPose().translate(center.x() - origin.x(), center.y() - origin.y());
        layout.pushClip(hudRenderContext);
        try {
            HudRenderState hudRenderState = new HudRenderState(
                    HudRenderPipelines.BACKGROUND,
                    textures,
                    pose,
                    layout,
                    style,
                    root,
                    mixed,
                    dynamicStatusUniform
            );

            if (ModernUIMod.isDeveloperMode()) {
                drawColorDebug(hudRenderContext, mixed.color());
            }

            hudRenderContext.submitHudRenderState(hudRenderState);
            hudRenderContext.nextStratum();
        } finally {
            layout.popClip(hudRenderContext);
        }
    }
}
