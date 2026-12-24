package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.*;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.Minecraft;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.BlazeGuiTextures;
import indi.mopelotus.musichud.client.utils.image.NativeImageTexture;
import net.minecraft.resources.Identifier;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


/** Draws the current TuneWeave source mark in the HUD title row. */
public final class PlatformIconRenderer implements RenderLayer {
    private static final Map<IconKey, Identifier> TEXTURES = new HashMap<>();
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
        Identifier id = texture(platform, rasterSize);
        if (id == null) return;
        var texture = BlazeGuiTextures.resolve(id.toString(), 0, 0, rasterSize, rasterSize, width, height);
        if (texture == null) return;
        context.nextStratum();
        layout.pushClip(context);
        try {
            context.submitTexturedQuad(this, texture, context.currentPose(), position.x(), position.y(),
                    position.x() + width, position.y() + height, 0f, 0f, 1f, 1f,
                    net.minecraft.util.ARGB.color(layout.calcAbsoluteAlpha(), 0xFFFFFF));
        } finally {
            layout.popClip(context);
        }
    }

    private static synchronized Identifier texture(TuneWeavePlatform platform, int rasterSize) {
        IconKey key = new IconKey(platform, rasterSize);
        Identifier cached = TEXTURES.get(key);
        if (cached != null) return cached;
        if (FAILED.contains(key)) return null;
        try {
            byte[] png = indi.mopelotus.musichud.client.utils.image.PlatformIconData.png(platform, rasterSize);
            if (png == null) return null;
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            Identifier id = Identifier.fromNamespaceAndPath(MusicHud.MOD_ID,
                    "platform/" + platform.apiName() + '_' + rasterSize);
            NativeImageTexture texture;
            try {
                texture = indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources.RENDER.create(() ->
                        new NativeImageTexture(() -> "musichud_platform_" + platform.apiName() + '_' + rasterSize,
                                image, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)));
            } catch (RuntimeException | Error failure) {
                image.close();
                throw failure;
            }
            try {
                Minecraft.getInstance().getTextureManager().registerProvider(id,
                        new net.minecraft.client.renderer.texture.ExternalTextureProvider(texture, texture::dumpContents));
            } catch (RuntimeException | Error failure) {
                indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources.RENDER.release(texture);
                throw failure;
            }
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

}
