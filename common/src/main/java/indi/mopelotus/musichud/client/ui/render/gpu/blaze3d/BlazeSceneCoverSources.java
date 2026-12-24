package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.platform.NativeImage;
import indi.mopelotus.musichud.client.ui.hud.metadata.BackgroundImages;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneCoverSource;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import net.minecraft.client.renderer.texture.TextureHandle;
import org.jetbrains.annotations.Nullable;

public final class BlazeSceneCoverSources {
    private BlazeSceneCoverSources() {
    }

    public static @Nullable SceneCoverSource of(@Nullable BackgroundImages images) {
        if (images == null) return null;
        ImageTextureData data = images.original != null ? images.original : images.current;
        if (data == null) return null;
        TextureHandle texture = data.getTexture();
        if (texture == null) return null;
        TextureSampling.ensureLinear(texture);
        NativeImage pixels = data.getTexture().getPixels();
        if (pixels == null || pixels.isClosed()) return null;
        return new SceneCoverSource(BlazeTextureRefs.of(texture),
                pixels.getWidth(), pixels.getHeight(), data);
    }
}
