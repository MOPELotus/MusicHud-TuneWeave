package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneRenderPipelines;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneShaderSource;
import indi.mopelotus.musichud.client.ui.render.gpu.ScenePipelineKey;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneSamplerBinding;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneSampling;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneUniformBinding;
import indi.mopelotus.musichud.client.ui.render.pipeline.HudPipelineSpec;
import indi.mopelotus.musichud.client.ui.render.pipeline.ScenePipeline;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneUniform;
import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.ManualUBO;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A scene/HUD pipeline compiled from the same GLSL sources the GL backend uses. */
final class VulkanModScenePipeline implements ScenePipeline {
    private final String name;
    @Getter
    private final GraphicsPipeline pipeline;
    private final Map<String, ManualUBO> ubos;
    private final Map<String, ByteBuffer> uniformBuffers = new HashMap<>();
    private final @Nullable VulkanShaderRewriter.PlainUbo plainUbo;
    private ByteBuffer plainBuffer;

    private VulkanModScenePipeline(String name, GraphicsPipeline pipeline,
                                   Map<String, ManualUBO> ubos,
                                   @Nullable VulkanShaderRewriter.PlainUbo plainUbo) {
        this.name = name;
        this.pipeline = pipeline;
        this.ubos = ubos;
        this.plainUbo = plainUbo;
    }

    static VulkanModScenePipeline create(ScenePipelineKey key) {
        String name = "scene_" + key.name().substring("SCENE_".length()).toLowerCase();
        boolean mesh = key == ScenePipelineKey.SCENE_BACKGROUND_BAKE_WARP;
        String vertexName = mesh ? "scene_background_bake.vsh" : "fullscreen.vsh";
        String fragmentName = mesh ? "scene_background_bake.fsh" : name + ".fsh";
        VertexFormat format = mesh ? DefaultVertexFormat.POSITION_TEX : DefaultVertexFormat.POSITION;
        Map<String, Integer> attributes = mesh
                ? Map.of("Position", 0, "UV0", 1)
                : Map.of();
        return create(name, vertexName, fragmentName, format, attributes);
    }

    static VulkanModScenePipeline create(HudPipelineSpec spec) {
        if (spec == SceneRenderPipelines.FLUID_BACKGROUND) {
            return create(spec.name(), path(spec.vertexShader()), path(spec.fragmentShader()),
                    DefaultVertexFormat.POSITION_TEX, Map.of("Position", 0, "UV0", 1));
        }
        return create(spec.name(), path(spec.vertexShader()), path(spec.fragmentShader()),
                DefaultVertexFormat.POSITION_COLOR, Map.of("Position", 0, "Color", 1));
    }

    private static VulkanModScenePipeline create(String name, String vertexFile,
                                                 String fragmentFile, VertexFormat format,
                                                 Map<String, Integer> attributes) {
        String vertex = readShader(vertexFile);
        String fragment = readShader(fragmentFile);
        // VulkanMod uses an inverted viewport. Flip offscreen geometry so both
        // interpolated UVs stay in the same coordinate system.
        if ("fullscreen.vsh".equals(vertexFile) || "scene_background_bake.vsh".equals(vertexFile)) {
            vertex = vertex.replace("#version 150", "#version 150\n#define MH_INVERT_VIEWPORT");
        }
        VulkanShaderRewriter.Result rewritten = VulkanShaderRewriter.rewrite(vertex, fragment,
                attributes);

        Pipeline.Builder builder = new Pipeline.Builder(format, "musichud_" + name);
        VulkanModApi.shaders(builder, name, rewritten.vertexSource(), rewritten.fragmentSource());

        Map<String, ManualUBO> ubos = new HashMap<>();
        List<net.vulkanmod.vulkan.shader.descriptor.UBO> descriptors = new ArrayList<>();
        for (VulkanShaderRewriter.Ubo ubo : rewritten.ubos()) {
            ManualUBO descriptor = new ManualUBO(ubo.binding(),
                    VK10.VK_SHADER_STAGE_ALL_GRAPHICS, (ubo.size() + 3) / 4);
            descriptors.add(descriptor);
            ubos.put(ubo.name(), descriptor);
        }

        if (rewritten.plainUbo() != null) {
            VulkanShaderRewriter.PlainUbo plain = rewritten.plainUbo();
            ManualUBO descriptor = new ManualUBO(plain.binding(),
                    VK10.VK_SHADER_STAGE_ALL_GRAPHICS, (plain.size() + 3) / 4);
            descriptors.add(descriptor);
            ubos.put(plain.name(), descriptor);
        }

        List<ImageDescriptor> samplers = new ArrayList<>();
        for (VulkanShaderRewriter.Sampler sampler : rewritten.samplers()) {
            if (sampler.imageIdx() < 0) {
                throw new IllegalArgumentException("Unsupported sampler name: " + sampler.name());
            }
            samplers.add(VulkanModApi.descriptor(sampler));
        }

        builder.setUniforms(descriptors, samplers);
        GraphicsPipeline graphicsPipeline = builder.createGraphicsPipeline();
        MusicHud.getLogger(VulkanModScenePipeline.class)
                .debug("Compiled Vulkan scene pipeline {}", name);
        return new VulkanModScenePipeline(name, graphicsPipeline, ubos, rewritten.plainUbo());
    }

    @Override
    public String name() {
        return name;
    }

    void bind(VulkanModApi.Bindings bindings, List<SceneSamplerBinding> samplers, List<SceneUniformBinding> uniforms,
              @Nullable MatrixSupplier plainMatrices) {
        bindSamplers(bindings, samplers);
        bindUniforms(uniforms);
        if (plainMatrices != null) {
            bindPlainUniforms(plainMatrices);
        }
    }

    private void bindSamplers(VulkanModApi.Bindings bindings, List<SceneSamplerBinding> samplers) {
        for (SceneSamplerBinding binding : samplers) {
            int textureId = VulkanModSceneGpuContext.textureId(binding.texture());
            var image = VulkanModApi.texture(textureId);
            if (image == null) {
                MusicHud.getLogger(VulkanModScenePipeline.class).warn(
                        "Scene sampler {} has no Vulkan image (texture id {})",
                        binding.name(), textureId);
                throw new IllegalStateException("Scene sampler has no Vulkan image: " + textureId);
            }
            int imageIdx = net.vulkanmod.vulkan.texture.VTextureSelector
                    .getTextureIdx(binding.name());
            if (imageIdx < 0) {
                throw new IllegalArgumentException("Unsupported sampler: " + binding.name());
            }
            bindings.sampling(pipeline, imageIdx, image, binding.sampling() == SceneSampling.LINEAR);
            net.vulkanmod.vulkan.texture.VTextureSelector.bindTexture(imageIdx, image);
        }
    }

    void bindUniforms(List<SceneUniformBinding> uniforms) {
        for (SceneUniformBinding binding : uniforms) {
            ManualUBO ubo = ubos.get(binding.name());
            if (ubo == null) {
                continue;
            }
            SceneUniform uniform = binding.uniform();
            int size = uniform.getUBOSize();
            ByteBuffer buffer = uniformBuffers.get(binding.name());
            if (buffer == null || buffer.capacity() < size) {
                buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
                uniformBuffers.put(binding.name(), buffer);
            }
            buffer.clear();
            uniform.write(buffer);
            buffer.flip();
            ubo.setSrc(MemoryUtil.memAddress(buffer), size);
            ubo.setUpdate(true);
        }
    }

    private void bindPlainUniforms(MatrixSupplier supplier) {
        if (plainUbo == null) {
            return;
        }
        int size = plainUbo.size();
        if (plainBuffer == null || plainBuffer.capacity() < size) {
            plainBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
        }
        plainBuffer.clear();
        float[] scratch = new float[16];
        for (VulkanShaderRewriter.Field field : plainUbo.fields()) {
            switch (field.name()) {
                case "ProjMat" -> writeMatrix(plainBuffer, supplier.projection(), scratch);
                case "ModelViewMat" -> writeMatrix(plainBuffer, supplier.modelView(), scratch);
                default -> throw new IllegalArgumentException(
                        "Unsupported generated plain uniform: " + field.name());
            }
        }
        plainBuffer.flip();
        ManualUBO ubo = ubos.get(plainUbo.name());
        if (ubo != null) {
            ubo.setSrc(MemoryUtil.memAddress(plainBuffer), size);
            ubo.setUpdate(true);
        }
    }

    private static void writeMatrix(ByteBuffer buffer, org.joml.Matrix4fc matrix, float[] scratch) {
        matrix.get(scratch);
        for (float value : scratch) {
            buffer.putFloat(value);
        }
    }

    void bindPipeline() {
        Renderer.getInstance().bindGraphicsPipeline(pipeline);
        pipeline.bindDescriptorSets(Renderer.getCommandBuffer(), Renderer.getCurrentFrame());
    }

    void drawFullscreen(VulkanModApi.Vertices vertices) {
        Renderer.getDrawer().draw(vertices.buffer, 3);
    }

    void drawIndexed(VulkanModSceneMesh mesh) {
        Renderer.getDrawer().drawIndexed(mesh.vertices().buffer, mesh.indices().buffer, mesh.indexCount());
    }

    void close() {
        // Resource reload can still have draws in flight.
        pipeline.scheduleCleanUp();
    }

    private static String readShader(String file) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID,
                "shaders/core/" + file);
        return SceneShaderSource.read(location);
    }

    private static String path(ResourceLocation location) {
        String path = location.getPath();
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    interface MatrixSupplier {
        org.joml.Matrix4fc projection();

        org.joml.Matrix4fc modelView();
    }
}
