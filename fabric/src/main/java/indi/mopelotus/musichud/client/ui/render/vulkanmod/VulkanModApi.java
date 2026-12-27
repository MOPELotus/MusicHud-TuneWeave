package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.SPIRVUtils;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.vulkan.VK10;

import java.nio.ByteBuffer;

final class VulkanModApi {
    private VulkanModApi() {
    }

    static @Nullable VulkanImage texture(int id) {
        var texture = VkGlTexture.getTexture(id);
        return texture == null ? null : texture.getVulkanImage();
    }

    static int usage(VulkanImage image) {
        return image.usage;
    }

    static int layers(VulkanImage image) {
        return image.arrayLayers;
    }

    static void shaders(Pipeline.Builder builder, String name, String vertex, String fragment) {
        builder.setShaderSrc(SPIRVUtils.ShaderKind.VERTEX_SHADER, vertex);
        builder.setShaderSrc(SPIRVUtils.ShaderKind.FRAGMENT_SHADER, fragment);
    }

    static ImageDescriptor descriptor(VulkanShaderRewriter.Sampler sampler) {
        return new ImageDescriptor(sampler.binding(), "sampler2D", sampler.name(), sampler.imageIdx(),
                VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER);
    }

    static final class Bindings implements AutoCloseable {
        private final VulkanImage first = VTextureSelector.getBoundTexture(0);
        private final VulkanImage second = VTextureSelector.getBoundTexture(1);
        private VulkanImage primary;
        private VulkanImage secondary;
        private long primarySampler;
        private long secondarySampler;

        void sampling(Pipeline pipeline, int slot, VulkanImage image, boolean linear) {
            // Fabric reads the sampler from the image itself. Keep its original value even
            // when both shader inputs point to the same cover during a transition.
            long sampler = SamplerManager.getSampler(true, linear, 0);
            if (image.getSampler() == sampler) return;
            if (primary == null) {
                primary = image;
                primarySampler = image.getSampler();
            } else if (primary != image && secondary == null) {
                secondary = image;
                secondarySampler = image.getSampler();
            }
            image.setSampler(sampler);
        }

        @Override
        public void close() {
            if (primary != null) primary.setSampler(primarySampler);
            if (secondary != null) secondary.setSampler(secondarySampler);
            VTextureSelector.bindTexture(0, first);
            VTextureSelector.bindTexture(1, second);
        }
    }

    static void prepareUploads() {
        ImageUploadHelper.INSTANCE.submitCommands();
    }

    static final class Vertices implements AutoCloseable {
        final VertexBuffer buffer;

        Vertices(int bytes) {
            buffer = new VertexBuffer(bytes, MemoryTypes.GPU_MEM);
        }

        void update(ByteBuffer data) {
            buffer.copyBuffer(data, data.remaining(), 0);
        }

        @Override
        public void close() {
            buffer.scheduleFree();
        }
    }

    static final class Indices implements AutoCloseable {
        final IndexBuffer buffer;

        Indices(ByteBuffer data) {
            buffer = new IndexBuffer(data.remaining(), MemoryTypes.GPU_MEM, IndexBuffer.IndexType.UINT16);
            try {
                buffer.copyBuffer(data, data.remaining(), 0);
            } catch (Throwable failure) {
                buffer.scheduleFree();
                throw failure;
            }
        }

        @Override
        public void close() {
            buffer.scheduleFree();
        }
    }
}
