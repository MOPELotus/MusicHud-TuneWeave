package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneGpuTexture;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneTextureFormat;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/** Offscreen color target backed by VulkanMod's GL-compatible {@link TextureTarget}. */
final class VulkanModSceneTexture implements SceneGpuTexture, AutoCloseable {
    private final TextureTarget target;
    private final SceneTextureFormat requestedFormat;
    private final int textureId;
    private final ImageInfo image;
    private boolean closed;

    // The UI thread must not look up handles in VulkanMod's render-thread texture registry.
    record ImageInfo(long handle, int format, int usage, int width, int height, int layers, int mipLevels) {
    }

    ImageInfo image() {
        return image;
    }

    VulkanModSceneTexture(int width, int height, SceneTextureFormat format) {
        this.target = new TextureTarget(width, height, false, false);
        try {
            textureId = target.getColorTextureId();
            target.setFilterMode(GL11.GL_LINEAR);
            GlStateManager._bindTexture(textureId);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            var source = VulkanModApi.texture(textureId);
            if (source == null || source.getId() == 0) {
                throw new IllegalStateException("Offscreen target has no Vulkan image");
            }
            image = new ImageInfo(source.getId(), source.format, VulkanModApi.usage(source),
                    source.width, source.height, VulkanModApi.layers(source), source.mipLevels);
        } catch (Throwable failure) {
            target.destroyBuffers();
            throw failure;
        }
        this.requestedFormat = format;
    }

    int textureId() {
        return textureId;
    }

    void bind() {
        target.bindWrite(true);
    }

    void unbind() {
        target.unbindWrite();
    }

    @Override
    public int width() {
        return target.width;
    }

    @Override
    public int height() {
        return target.height;
    }

    @Override
    public SceneTextureFormat format() {
        return requestedFormat;
    }

    @Override
    public SceneTextureFormat actualFormat() {
        return SceneTextureFormat.RGBA8;
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        target.destroyBuffers();
    }
}
