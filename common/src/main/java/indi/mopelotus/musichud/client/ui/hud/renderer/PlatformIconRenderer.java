package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.*;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import indi.mopelotus.musichud.client.ui.render.gpu.legacy.LegacyGuiTextures;
import java.util.function.Supplier;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


/** Draws the current TuneWeave source mark in the HUD title row. */
public final class PlatformIconRenderer implements RenderLayer {
    private static final Map<IconKey, ResourceLocation> TEXTURES = new HashMap<>();
    private static final Set<IconKey> FAILED = new HashSet<>();
    private SceneStyle layout;
    private volatile TuneWeavePlatform platform;

    public void configure(SceneStyle layout) {
        this.layout = layout;
    }

    public boolean isVisible() { return platform != null; }

    public SceneStyle getLayout() { return layout; }

    public void setPlatform(TuneWeavePlatform platform) {
        this.platform = platform;
    }

    @Override
    public void render(SceneRenderContext context) {
        if (layout == null || platform == null || layout.getWidth() < 1 || layout.getHeight() < 1) return;
        var position = layout.calcAbsolutePosition(context);
        float width = layout.getWidth(), height = layout.getHeight();
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int rasterSize = Math.clamp((int) Math.ceil(Math.max(width, height) * guiScale), 16, 128);
        ResourceLocation id = texture(platform, rasterSize);
        if (id == null) return;
        var texture = LegacyGuiTextures.resolve(id.toString(), 0, 0, rasterSize, rasterSize, width, height);
        if (texture == null) return;
        context.nextStratum();
        layout.pushClip(context);
        try {
            context.submitTexturedQuad(this, texture, context.currentPose(), position.x(), position.y(),
                    position.x() + width, position.y() + height, 0f, 0f, 1f, 1f,
                    (Math.round(Math.clamp(layout.calcAbsoluteAlpha(), 0f, 1f) * 255) << 24) | 0xFFFFFF);
        } finally {
            layout.popClip(context);
        }
    }

    private static synchronized ResourceLocation texture(TuneWeavePlatform platform, int rasterSize) {
        IconKey key = new IconKey(platform, rasterSize);
        ResourceLocation cached = TEXTURES.get(key);
        if (cached != null) return cached;
        if (FAILED.contains(key)) return null;
        try {
            byte[] png = indi.mopelotus.musichud.client.utils.image.PlatformIconData.png(platform, rasterSize);
            if (png == null) return null;
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            DynamicTexture texture = new FilteredDynamicTexture(
                    () -> "musichud_platform_" + platform.apiName() + '_' + rasterSize, image);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID,
                    "platform/" + platform.apiName() + '_' + rasterSize);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            TEXTURES.put(key, id);
            return id;
        } catch (Exception error) {
            FAILED.add(key);
            MusicHud.getLogger(PlatformIconRenderer.class).warn("Failed to load HUD platform icon {}", platform.apiName(), error);
            return null;
        }
    }

    private record IconKey(TuneWeavePlatform platform, int pixelSize) {
    }

    private static final class FilteredDynamicTexture extends DynamicTexture {
        private FilteredDynamicTexture(Supplier<String> name, NativeImage image) {
            super(image);
            setFilter(true, false);
            com.mojang.blaze3d.platform.GlStateManager._texParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,
                    org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            com.mojang.blaze3d.platform.GlStateManager._texParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,
                    org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
        }
    }
}
