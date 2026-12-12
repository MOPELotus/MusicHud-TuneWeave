package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import indi.mopelotus.musichud.client.utils.image.NativeImageTexture;
import net.minecraft.resources.Identifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;


/** Draws the current TuneWeave source mark in the HUD title row. */
public final class PlatformIconRenderer implements HudRenderer {
    private static final Map<IconKey, Identifier> TEXTURES = new HashMap<>();
    private static final Set<IconKey> FAILED = new HashSet<>();
    private Layout layout;
    private volatile TuneWeavePlatform platform;

    public void configure(Layout layout) {
        this.layout = layout;
    }

    public boolean isVisible() { return platform != null; }

    public Layout getLayout() { return layout; }

    public void setPlatform(TuneWeavePlatform platform) {
        this.platform = platform;
    }

    @Override
    public void render(HudRenderContext context) {
        if (layout == null || platform == null || layout.getWidth() < 1 || layout.getHeight() < 1) return;
        Layout.AbsolutePosition position = layout.calcAbsolutePosition(context);
        int x = (int) position.x();
        int y = (int) position.y();
        int width = Math.max(1, (int) layout.getWidth());
        int height = Math.max(1, (int) layout.getHeight());
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int rasterSize = Math.clamp((int) Math.ceil(Math.max(width, height) * guiScale), 16, 128);
        Identifier texture = texture(platform, rasterSize);
        if (texture == null) return;
        layout.pushClip(context);
        try {
            context.blit(GuiPipeline.TEXTURED, texture, x, y, 0, 0,
                    width, height, width, height, width, height,
                    net.minecraft.util.ARGB.color(layout.getEffectiveAlpha(), 0xFFFFFF));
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
