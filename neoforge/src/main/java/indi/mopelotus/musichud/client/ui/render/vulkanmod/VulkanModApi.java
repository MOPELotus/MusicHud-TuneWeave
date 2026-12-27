package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import net.vulkanmod.gl.GlTexture;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.IndexBuffer;
import net.vulkanmod.vulkan.memory.VertexBuffer;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;

final class VulkanModApi {
    private VulkanModApi() {
    }

    static @Nullable VulkanImage texture(int id) {
        var texture = GlTexture.getTexture(id);
        return texture == null ? null : texture.getVulkanImage();
    }

    static int usage(VulkanImage image) {
        return image.getUsage();
    }

    static int layers(VulkanImage image) {
        return 1;
    }

    static void shaders(Pipeline.Builder builder, String name, String vertex, String fragment) {
        builder.compileShaders(name, vertex, fragment);
    }

    static ImageDescriptor descriptor(VulkanShaderRewriter.Sampler sampler) {
        return new SceneSampler(sampler);
    }

    // Reforged lets the descriptor choose a sampler without mutating the borrowed image.
    private static final class SceneSampler extends ImageDescriptor {
        private final int slot;
        private boolean linear;

        SceneSampler(VulkanShaderRewriter.Sampler sampler) {
            super(sampler.binding(), "sampler2D", sampler.name(), sampler.imageIdx());
            slot = sampler.imageIdx();
        }

        @Override
        public long getSampler(VulkanImage image) {
            int flags = SamplerManager.CLAMP_BIT;
            if (linear) flags |= SamplerManager.LINEAR_FILTERING_BIT;
            return SamplerManager.getTextureSampler((byte) 0, (byte) flags);
        }
    }

    static final class Bindings implements AutoCloseable {
        // Preserve owners and mip levels alongside the two scene texture slots.
        private final VTextureSelector.BindingSnapshot previous = VTextureSelector.captureBindings(3L);

        void sampling(Pipeline pipeline, int slot, VulkanImage image, boolean linear) {
            for (var descriptor : pipeline.getImageDescriptors()) {
                if (descriptor instanceof SceneSampler sampler && sampler.slot == slot) {
                    sampler.linear = linear;
                    return;
                }
            }
        }

        @Override
        public void close() {
            previous.restore();
        }
    }

    static void prepareUploads() {
        // Reforged submits individual uploads and owns the TextureManager tick batch.
    }

    static final class Vertices implements AutoCloseable {
        final VertexBuffer buffer;

        Vertices(int bytes) {
            buffer = new VertexBuffer(bytes, MemoryTypes.GPU_MEM);
        }

        void update(ByteBuffer data) {
            // Reforged appends to the buffer. Replace the previous frame's vertices.
            buffer.reset();
            buffer.copyToVertexBuffer(1, data.remaining(), data);
        }

        @Override
        public void close() {
            buffer.freeBuffer();
        }
    }

    static final class Indices implements AutoCloseable {
        final IndexBuffer buffer;

        Indices(ByteBuffer data) {
            buffer = new IndexBuffer(data.remaining(), MemoryTypes.GPU_MEM, IndexBuffer.IndexType.SHORT);
            try {
                buffer.copyBuffer(data);
            } catch (Throwable failure) {
                buffer.freeBuffer();
                throw failure;
            }
        }

        @Override
        public void close() {
            buffer.freeBuffer();
        }
    }
}
