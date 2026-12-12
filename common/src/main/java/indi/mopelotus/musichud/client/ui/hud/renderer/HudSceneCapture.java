package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import static org.lwjgl.opengl.GL32C.*;

/** The legacy HUD draws immediately. Keep the sampled world entirely on the GPU. */
final class HudSceneCapture implements AutoCloseable {
    private static HudSceneCapture current;
    private final int texture = glGenTextures();
    private int width;
    private int height;

    static @Nullable Integer reserve(boolean desktop, boolean needsScene) {
        if (desktop || !needsScene) return null;
        return reserve(false);
    }

    static @Nullable Integer reserveEditor() {
        return reserve(true);
    }

    private static @Nullable Integer reserve(boolean editor) {
        // VulkanMod does not own a current OpenGL context. Keep its portable shader on artwork.
        if (!RenderSystem.isOnRenderThread()
                || GLFW.glfwGetCurrentContext() == 0L || ClientGraphicsResources.RENDER.isStopped()) return null;
        var minecraft = Minecraft.getInstance();
        if (!editor && minecraft.level == null) return null;
        var main = minecraft.getMainRenderTarget();
        if (main.width <= 0 || main.height <= 0 || main.frameBufferId < 0) return null;
        if (current == null) current = ClientGraphicsResources.RENDER.create(HudSceneCapture::new);
        if (current.texture == 0) return null;
        int previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        try {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, main.frameBufferId);
            glBindTexture(GL_TEXTURE_2D, current.texture);
            if (current.width != main.width || current.height != main.height) {
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                glCopyTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 0, 0, main.width, main.height, 0);
                current.width = main.width;
                current.height = main.height;
            } else {
                glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, main.width, main.height);
            }
            return current.texture;
        } finally {
            glBindTexture(GL_TEXTURE_2D, previousTexture);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
        }
    }

    @Override public void close() {
        if (current == this) current = null;
        if (GLFW.glfwGetCurrentContext() != 0L) glDeleteTextures(texture);
    }
}
