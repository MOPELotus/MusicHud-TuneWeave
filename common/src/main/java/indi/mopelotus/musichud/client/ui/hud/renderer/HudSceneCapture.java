package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * Reserve the sampler during GUI extraction, but copy the world only after its color pass.
 * The GUI must never sample the same attachment it is writing. Companion draws have their
 * own texture setup and never receive a handle to this target.
 */
public final class HudSceneCapture implements AutoCloseable {
    private static HudSceneCapture current;
    private static boolean requested;
    private static boolean failed;
    private final TextureTarget snapshot;

    private HudSceneCapture(RenderTarget source) {
        snapshot = new TextureTarget("TuneWeave HUD backdrop", source.width, source.height, false);
        snapshot.setFilterMode(com.mojang.blaze3d.textures.FilterMode.LINEAR);
    }

    static @Nullable GpuTextureView reserve(boolean desktop, boolean needsScene) {
        if (desktop || !needsScene) return null;
        return reserve(false);
    }

    static @Nullable GpuTextureView reserveEditor() {
        return reserve(true);
    }

    private static @Nullable GpuTextureView reserve(boolean editor) {
        if (failed || !RenderSystem.isOnRenderThread()
                || ClientGraphicsResources.RENDER.isStopped()) return null;
        Minecraft minecraft = Minecraft.getInstance();
        if (!editor && minecraft.level == null) return null;
        RenderTarget source = minecraft.getMainRenderTarget();
        if (!readable(source) || source.getColorTexture().getFormat() != com.mojang.blaze3d.textures.TextureFormat.RGBA8) return null;
        try {
            if (current == null || !current.matches(source)) {
                if (current != null) ClientGraphicsResources.RENDER.release(current);
                current = ClientGraphicsResources.RENDER.create(() -> new HudSceneCapture(source));
            }
            if (!editor) requested = true;
            return current.snapshot.getColorTextureView();
        } catch (RuntimeException error) {
            disable(error);
            return null;
        }
    }

    private static boolean readable(RenderTarget target) {
        var color = target.getColorTexture();
        return target.width > 0 && target.height > 0 && color != null && !color.isClosed()
                && (color.usage() & GpuTexture.USAGE_COPY_SRC) != 0;
    }

    private boolean matches(RenderTarget source) {
        return snapshot.width == source.width && snapshot.height == source.height
                && snapshot.getColorTexture().getFormat() == source.getColorTexture().getFormat();
    }

    /** Called before the main GUI pass, never by the desktop renderer. */
    public static void beforeGui(RenderTarget source) {
        if (!requested || current == null) return;
        requested = false;
        copy(source);
    }

    static void copy(RenderTarget source) {
        if (current == null || failed) return;
        TextureTarget target = current.snapshot;
        try {
            var commands = RenderSystem.getDevice().createCommandEncoder();
            if (readable(source) && current.matches(source)) {
                commands.copyTextureToTexture(source.getColorTexture(), target.getColorTexture(),
                        0, 0, 0, 0, 0, target.width, target.height);
            } else {
                // Extraction may have raced a resize. Never sample a previous frame's pixels.
                commands.clearColorTexture(target.getColorTexture(), 0xFF000000);
            }
        } catch (RuntimeException error) {
            disable(error);
        }
    }

    private static void disable(RuntimeException error) {
        failed = true;
        requested = false;
        MusicHud.LOGGER.warn("Unable to capture the HUD backdrop, using artwork only", error);
    }

    @Override
    public void close() {
        if (current == this) {
            current = null;
            requested = false;
        }
        snapshot.destroyBuffers();
    }
}
