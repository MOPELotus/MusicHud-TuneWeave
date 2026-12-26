package indi.mopelotus.musichud.client.ui.render.background;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundData;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundImages;
import indi.mopelotus.musichud.client.ui.hud.presentation.BackgroundOverrideStack;
import indi.mopelotus.musichud.client.ui.hud.presentation.BackgroundState;
import indi.mopelotus.musichud.client.ui.hud.renderer.BackgroundRenderer;
import indi.mopelotus.musichud.client.ui.hud.renderer.BackgroundTarget;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.HorizontalAlign;
import indi.mopelotus.musichud.client.ui.render.VerticalAlign;
import indi.mopelotus.musichud.client.ui.render.SceneStyle;
import indi.mopelotus.musichud.client.ui.render.VanillaSceneGraphics;
import indi.mopelotus.musichud.client.ui.render.gpu.MinecraftBackgroundTexture;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneRetirement;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import net.minecraft.client.gui.GuiGraphics;

/** Render-thread adapter between TuneWeave artwork ownership and the upstream GUI background. */
public final class GuiBackground {
    private static final BackgroundRenderer RENDERER = new BackgroundRenderer(BackgroundTarget.GUI);
    private static final SceneStyle STYLE = new SceneStyle(0, 0, 0, 0, 0, HorizontalAlign.CENTER, VerticalAlign.CENTER);
    private static ImageTextureData ownedArtwork;
    private static BackgroundOverrideStack.Layer artworkLayer;
    private static boolean rendered;
    private static final indi.mopelotus.musichud.client.ui.render.RenderScene SCENE = context ->
            rendered = RENDERER.renderFluidBackground(context, STYLE, MinecraftBackgroundTexture.background());

    static {
        indi.mopelotus.musichud.interfaces.ICommonEventService.getInstance()
                .registerCommonLifecycleStopping(GuiBackground::stop);
    }

    private GuiBackground() {}

    public static void setArtwork(ImageTextureData artwork, boolean owned) {
        ImageTextureData previous = ownedArtwork;
        ownedArtwork = owned ? artwork : null;
        var overrides = BackgroundState.getInstance().getOverrides();
        if (artwork == null) {
            overrides.pop(artworkLayer);
            artworkLayer = null;
        } else {
            var data = new BackgroundData(new BackgroundImages(artwork, 1f));
            if (!overrides.update(artworkLayer, data)) artworkLayer = overrides.push(data);
        }
        // The crossfade owns its resolved targets, not the source upload. Retain the current
        // input until replaced so a hidden-but-attached view can resume without a closed source.
        if (previous != null && previous != artwork) SceneRetirement.retire(previous::close);
    }

    public static boolean extract(GuiGraphics graphics, int width, int height, float alpha) {
        STYLE.setBounds(0, 0, width, height);
        STYLE.setAlpha(alpha);
        rendered = false;
        try {
            RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(graphics), SCENE);
            if (!rendered) MinecraftBackgroundTexture.clear();
            return rendered;
        } catch (RuntimeException | LinkageError failure) {
            MusicHud.getLogger(GuiBackground.class).debug("While rendering the GUI background", failure);
            return false;
        }
    }

    public static void clear() {
        setArtwork(null, false);
        RENDERER.releaseCoverState();
        if (indi.mopelotus.musichud.interfaces.ClientConfig.getInstance().getGuiBackgroundFluidOpacity() < .999)
            RENDERER.release();
        MinecraftBackgroundTexture.clear();
    }

    private static void stop() {
        setArtwork(null, false);
        RENDERER.release();
        MinecraftBackgroundTexture.clear();
        indi.mopelotus.musichud.client.ui.hud.presentation.TrackArtworkStore.getInstance().removeHolder(RENDERER);
    }
}
