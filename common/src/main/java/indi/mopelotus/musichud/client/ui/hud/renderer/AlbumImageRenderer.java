package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundData;
import indi.mopelotus.musichud.client.ui.hud.metadata.DynamicStatusUniform;
import indi.mopelotus.musichud.client.ui.hud.metadata.HudRenderData;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderPipelines;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import net.minecraft.client.gui.render.TextureSetup;
import indi.mopelotus.musichud.client.utils.image.NativeImageTexture;
import indi.mopelotus.musichud.client.utils.ui.Transitionable;

public class AlbumImageRenderer implements HudRenderer {
    private static volatile AlbumImageRenderer instance;
    private HudRenderData currentData;
    private ImageTextureData icon;

    public static AlbumImageRenderer getInstance() {
        if (instance == null) {
            synchronized (AlbumImageRenderer.class) {
                if (instance == null)
                    instance = new AlbumImageRenderer();
            }
        }
        return instance;
    }

    public void configure(HudRenderData data) {
        this.currentData = data;
    }

    @Override
    public void render(HudRenderContext context) {
        if (currentData == null || currentData.getLayout() == null || currentData.getTransitionableBackground() == null) return;
        Layout layout = currentData.getLayout();
        if (layout.getWidth() <= 0 || layout.getHeight() <= 0 || layout.getEffectiveAlpha() <= 0) return;
        DynamicStatusUniform.getInstance().setTransitionable(currentData.getTransitionableBackground());

        TextureSetup textureSetup = getMixedTextureSetup();

        layout.pushClip(context);
        try {
            HudRenderState hudRenderState = new HudRenderState(
                    HudRenderPipelines.ROUNDED_ALBUM,
                    textureSetup,
                    context.currentPose(),
                    layout,
                    layout,
                    DynamicStatusUniform.getInstance()
            );
            context.submitHudRenderState(hudRenderState);
        } finally {
            layout.popClip(context);
        }
    }

    record Artwork(NativeImageTexture current, NativeImageTexture next, boolean available) {}

    Artwork artwork(Transitionable<BackgroundData> background) {
        NativeImageTexture current = texture(background.getCurrent());
        NativeImageTexture next = background.isTransitioning() ? texture(background.getNext()) : current;
        boolean available = current != null || next != null;
        if (current == null) current = getIconTexture();
        if (next == null) next = getIconTexture();
        return new Artwork(current, next, available);
    }

    private static NativeImageTexture texture(BackgroundData data) {
        if (data == null || data.image() == null) return null;
        ImageTextureData image = data.image().current;
        return image == null ? null : image.getTexture();
    }

    private TextureSetup getMixedTextureSetup() {
        var art = artwork(currentData.getTransitionableBackground());
        return TextureSetup.doubleTexture(art.current().getTextureView(), art.current().getSampler(),
                art.next().getTextureView(), art.next().getSampler());
    }

    private NativeImageTexture getIconTexture() {
        if (icon == null) {
            icon = ImageUtils.loadBase64(MusicHud.ICON_BASE64);
        }
        return icon.getTexture();
    }
}
