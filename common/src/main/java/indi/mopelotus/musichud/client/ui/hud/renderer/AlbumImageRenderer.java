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
import org.jetbrains.annotations.NotNull;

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
        if (currentData == null) return;

        TextureSetup textureSetup = getMixedTextureSetup();
        Layout layout = currentData.getLayout();

        HudRenderState hudRenderState = new HudRenderState(
                HudRenderPipelines.ROUNDED_ALBUM,
                textureSetup,
                context.currentPose(),
                layout,
                layout,
                DynamicStatusUniform.getInstance()
        );
        context.submitHudRenderState(hudRenderState);
    }

    private @NotNull TextureSetup getMixedTextureSetup() {
        var background = currentData.getTransitionableBackground();
        BackgroundData next = background.getNext();
        BackgroundData current = background.getCurrent();
        NativeImageTexture currentTexture = current == null || current.image() == null || current.image().current == null ? getIconTexture() : current.image().current.getTexture();
        NativeImageTexture nextTexture = next == null || next.image() == null || next.image().current == null ? getIconTexture() : next.image().current.getTexture();
        NativeImageTexture transitionTexture = background.isTransitioning() ? nextTexture : currentTexture;
        TextureSetup textureSetup;
        if (currentTexture != null) {
            textureSetup = transitionTexture != null ?
                    TextureSetup.doubleTexture(
                            currentTexture.getTextureView(), currentTexture.getSampler(),
                            transitionTexture.getTextureView(), transitionTexture.getSampler()
                    ) : TextureSetup.singleTexture(currentTexture.getTextureView(), currentTexture.getSampler());
        } else {
            textureSetup = TextureSetup.noTexture();
        }
        return textureSetup;
    }

    private NativeImageTexture getIconTexture() {
        if (icon == null) {
            icon = ImageUtils.loadBase64(MusicHud.ICON_BASE64);
        }
        return icon.getTexture();
    }
}
