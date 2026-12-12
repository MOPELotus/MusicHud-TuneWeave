package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.client.ui.hud.pipelines.HudGlState;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudShaderManager;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudShaderProgram;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudUniform;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.GradientSpec;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.GradientTextRenderer;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.LegacyTextGeometry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

public class HudRenderContext {
    @Getter
    private static HudRenderContext current;

    @Getter
    private GuiGraphics graphics;
    @Getter @Setter
    private boolean desktopOrigin;

    public void setGraphics(GuiGraphics graphics) {
        this.graphics = graphics;
        activate();
    }
    public void activate() { current = this; }
    private final Map<String, HudShaderProgram.UniformBufferHandle> uboHandles = new HashMap<>();
    private final Map<String, ByteBuffer> uboBuffers = new HashMap<>();

    public HudRenderContext() {
        current = this;
    }

    public void releaseBuffers() {
        LegacyTextGeometry.release();
        uboHandles.values().forEach(HudShaderProgram.UniformBufferHandle::delete);
        uboHandles.clear();
        uboBuffers.clear();
        graphics = null;
    }

    public void clearContext() {
        LegacyTextGeometry.endFrame();
        graphics = null;
    }

    public void submitHudRenderState(HudRenderState hudRenderState) {
        HudShaderProgram program = hudRenderState.pipeline();
        if (program.getPortableShader() != null) {
            renderPortable(hudRenderState, program.getPortableShader());
            return;
        }
        if (program.getProgramId() <= 0) {
            renderFallback(hudRenderState);
            return;
        }

        graphics.flush();
        HudUniform[] uniforms = hudRenderState.uniforms();
        Integer[] textures = hudRenderState.textures();
        java.util.List<Integer> bindings = uniforms == null ? java.util.List.of() : java.util.Arrays.stream(uniforms)
                .map(uniform -> HudShaderManager.getBindingPoint(uniform.getUBOName()))
                .filter(java.util.Objects::nonNull).distinct().toList();
        try (HudGlState ignored = HudGlState.capture(textures == null ? 0 : textures.length, bindings)) {
            glUseProgram(program.getProgramId());
            glDisable(GL_DEPTH_TEST);
            glEnable(GL_BLEND);
            glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);

            setBuiltinUniforms(program);

            if (uniforms != null) {
                for (HudUniform uniform : uniforms) {
                    uploadUniform(program, uniform);
                }
            }

            if (textures != null) {
                for (int i = 0; i < textures.length; i++) {
                    if (textures[i] != null) {
                        glActiveTexture(GL_TEXTURE0 + i);
                        glBindTexture(GL_TEXTURE_2D, textures[i]);
                        int samplerLoc = program.getUniformOrSamplerLocation("Sampler" + i);
                        if (samplerLoc >= 0) {
                            glUniform1i(samplerLoc, i);
                        }
                    }
                }
            }

            drawQuad(hudRenderState, false);
        }
    }

    /** Use Minecraft's shader boundary so VulkanMod can compile and bind a native pipeline. */
    private void renderPortable(HudRenderState state, net.minecraft.client.renderer.ShaderInstance shader) {
        graphics.flush();
        var previous = RenderSystem.getShader();
        float[] color = RenderSystem.getShaderColor().clone();
        Integer[] textures = state.textures();
        int[] previousTextures = new int[textures == null ? 0 : textures.length];
        for (int i = 0; i < previousTextures.length; i++) previousTextures[i] = RenderSystem.getShaderTexture(i);
        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShader(() -> shader);
            if (state.uniforms() != null) for (HudUniform uniform : state.uniforms()) {
                indi.mopelotus.musichud.client.ui.hud.pipelines.HudPortableUniforms.upload(uniform,
                        (name, values) -> shader.safeGetUniform(name).set(values));
            }
            if (state.textures() != null) for (int i = 0; i < state.textures().length; i++) {
                if (state.textures()[i] != null) {
                    // Native shader backends consume Minecraft's texture slots at draw time.
                    RenderSystem.setShaderTexture(i, state.textures()[i]);
                    shader.setSampler("Sampler" + i, state.textures()[i]);
                }
            }
            drawQuad(state, true);
        } finally {
            for (int i = 0; i < previousTextures.length; i++) RenderSystem.setShaderTexture(i, previousTextures[i]);
            RenderSystem.setShader(() -> previous);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    private void renderFallback(HudRenderState hudRenderState) {
        float left = graphics.guiWidth() / 2f + hudRenderState.pose().m20;
        float top = graphics.guiHeight() / 2f + hudRenderState.pose().m21;
        int x0 = (int)(left - hudRenderState.width() / 2f);
        int y0 = (int)(top - hudRenderState.height() / 2f);
        int x1 = (int)(left + hudRenderState.width() / 2f);
        int y1 = (int)(top + hudRenderState.height() / 2f);

        float opacity = 1f;
        if (hudRenderState.uniforms() != null) {
            for (HudUniform uniform : hudRenderState.uniforms()) {
                if (uniform instanceof indi.mopelotus.musichud.client.ui.hud.metadata.Layout layout) {
                    opacity = layout.getEffectiveAlpha();
                    break;
                }
            }
        }
        graphics.fill(x0, y0, x1, y1, ((int) (0x33 * opacity) << 24) | 0xFFFFFF);
    }

    private void setBuiltinUniforms(HudShaderProgram program) {
        Matrix4f proj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f mv = new Matrix4f(RenderSystem.getModelViewMatrix());
        int projLoc = program.getUniformOrSamplerLocation("ProjMat");
        if (projLoc >= 0) {
            float[] buf = new float[16];
            proj.get(buf);
            glUniformMatrix4fv(projLoc, false, buf);
        }
        int mvLoc = program.getUniformOrSamplerLocation("ModelViewMat");
        if (mvLoc >= 0) {
            float[] buf = new float[16];
            mv.get(buf);
            glUniformMatrix4fv(mvLoc, false, buf);
        }
    }

    private void uploadUniform(HudShaderProgram program, HudUniform uniform) {
        String uboName = uniform.getUBOName();
        Integer bindingPoint = HudShaderManager.getBindingPoint(uboName);
        if (bindingPoint == null) return;

        int uboSize = uniform.getUBOSize();
        String cacheKey = program.getProgramId() + "/" + uboName;

        // Reuse buffer per UBO name to avoid allocation each frame
        ByteBuffer buffer = uboBuffers.computeIfAbsent(cacheKey,
                k -> ByteBuffer.allocateDirect(uboSize).order(ByteOrder.nativeOrder()));
        buffer.clear();
        uniform.write(buffer);
        buffer.flip();

        HudShaderProgram.UniformBufferHandle handle = uboHandles.computeIfAbsent(cacheKey,
                k -> HudShaderProgram.UniformBufferHandle.createAndUpload(bindingPoint, buffer));
        // upload updates buffer data + binds — no separate bind() needed
        handle.upload(buffer);
    }

    private static final Matrix4f IDENTITY = new Matrix4f();

    private void drawQuad(HudRenderState state, boolean portable) {
        Matrix3x2f pose = state.pose();
        float width = state.width();
        float height = state.height();
        var style = state.style();
        float left = -width / 2f;
        float right = width / 2f;
        float top = -height / 2f;
        float bottom = height / 2f;

        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                style.background() ? DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP : DefaultVertexFormat.POSITION_COLOR);

        float x1 = pose.m00 * left + pose.m10 * bottom;
        float y1 = pose.m01 * left + pose.m11 * bottom;
        float x2 = pose.m00 * right + pose.m10 * bottom;
        float y2 = pose.m01 * right + pose.m11 * bottom;
        float x3 = pose.m00 * right + pose.m10 * top;
        float y3 = pose.m01 * right + pose.m11 * top;
        float x4 = pose.m00 * left + pose.m10 * top;
        float y4 = pose.m01 * left + pose.m11 * top;

        // Use identity matrix — u_Translation UBO handles element position,
        // ProjMat * ModelViewMat in the shader handles orthographic projection.
        // Do NOT apply graphics.pose() here to avoid double-transforming.
        style.write(builder.addVertex(IDENTITY, x1 + pose.m20, y1 + pose.m21, 0), left, bottom);
        style.write(builder.addVertex(IDENTITY, x2 + pose.m20, y2 + pose.m21, 0), right, bottom);
        style.write(builder.addVertex(IDENTITY, x3 + pose.m20, y3 + pose.m21, 0), right, top);
        style.write(builder.addVertex(IDENTITY, x1 + pose.m20, y1 + pose.m21, 0), left, bottom);
        style.write(builder.addVertex(IDENTITY, x3 + pose.m20, y3 + pose.m21, 0), right, top);
        style.write(builder.addVertex(IDENTITY, x4 + pose.m20, y4 + pose.m21, 0), left, top);

        // BufferUploader.draw() uploads + draws without touching the shader —
        // our glUseProgram() sticks.
        if (portable) BufferUploader.drawWithShader(builder.buildOrThrow());
        else BufferUploader.draw(builder.buildOrThrow());
    }

    /**
     * Returns the current pose matrix without translation — element position is
     * handled by the u_Translation uniform in the vertex shader (set via Layout UBO).
     */
    public @NonNull Matrix3x2f currentPose() {
        PoseStack.Pose last = graphics.pose().last();
        Matrix4f pose = last.pose();
        return new Matrix3x2f(
                pose.m00(), pose.m01(),
                pose.m10(), pose.m11(),
                0, 0
        );
    }

    public void prepareUniforms() { graphics.flush(); }

    public void nextStratum() { graphics.flush(); }

    public Transforming transform() {
        return new Transforming(graphics);
    }

    /** Legacy 12-int blit (texel coords) — passes raw texels, GuiGraphics does UV conversion internally */
    public void blit(ResourceLocation resourceLocation,
                     int targetX, int targetY,
                     int sourceX, int sourceY,
                     int targetWidth, int targetHeight,
                     int sourceWidth, int sourceHeight,
                     int textureWidth, int textureHeight) {
        // Pass raw texel coords — GuiGraphics.blit converts to UV via (texel/texSize)
        graphics.blit(resourceLocation, targetX, targetY, targetWidth, targetHeight,
                (float)sourceX, (float)sourceY, sourceWidth, sourceHeight, textureWidth, textureHeight);
    }

    /** Legacy 8-int blit (target=source size) — passes raw texels */
    public void blit(ResourceLocation resourceLocation,
                     int targetX, int targetY,
                     int sourceX, int sourceY,
                     int targetWidth, int targetHeight,
                     int sourceWidth, int sourceHeight) {
        graphics.blit(resourceLocation, targetX, targetY, targetWidth, targetHeight,
                (float)sourceX, (float)sourceY, sourceWidth, sourceHeight, sourceWidth, sourceHeight);
    }

    public int guiWidth() {
        return graphics.guiWidth();
    }

    public int guiHeight() {
        return graphics.guiHeight();
    }

    public void pushScissor(int fromX, int fromY, int toX, int toY) {
        graphics.enableScissor(fromX, fromY, toX, toY);
    }

    public void popScissor() {
        graphics.disableScissor();
    }

    public void drawString(Font font, String text, int x, int y, int color, boolean dropShadow) {
        int alpha = color >>> 24;
        if (alpha == 0) return;
        if (!dropShadow) {
            drawGradientString(font, text, x, y, GradientSpec.flat(color), 1f);
            return;
        }
        // Flush previous batches before altering the shared shader multiplier. Vanilla Font
        // forces tiny vertex alphas opaque; carry shadow opacity in ColorModulator instead.
        graphics.flush();
        float[] previousColor = RenderSystem.getShaderColor().clone();
        try {
            RenderSystem.setShaderColor(1, 1, 1, alpha / 255f);
            graphics.drawString(font, text, x, y, color | 0xFF000000, true);
            graphics.flush();
        } finally {
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
        }
    }

    public void drawGradientString(Font font, String text, int x, int y, GradientSpec gradient, float alpha) {
        if (font == null || text == null || text.isEmpty() || gradient == null || !(alpha > 0f)) return;
        graphics.flush();
        float[] previousColor = RenderSystem.getShaderColor().clone();
        try {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            GradientTextRenderer.draw(font, text, x, y, gradient, alpha,
                    graphics.pose().last().pose(), graphics.bufferSource(), LightTexture.FULL_BRIGHT);
        } finally {
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
        }
    }

    public void blit(ResourceLocation texture, int x, int y, int sourceX, int sourceY,
                     int width, int height, int sourceWidth, int sourceHeight,
                     int textureWidth, int textureHeight, float alpha) {
        graphics.flush();
        float[] previousColor = RenderSystem.getShaderColor().clone();
        try {
            graphics.setColor(1, 1, 1, alpha);
            blit(texture, x, y, sourceX, sourceY, width, height,
                    sourceWidth, sourceHeight, textureWidth, textureHeight);
            graphics.flush();
        } finally {
            graphics.setColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
        }
    }

    public void fill(int fromX, int fromY, int toX, int toY, int color) {
        graphics.fill(fromX, fromY, toX, toY, color);
    }

    public static class Transforming {
        private final PoseStack pose;

        private Transforming(GuiGraphics guiGraphics) {
            this(guiGraphics.pose());
        }

        Transforming(PoseStack pose) {
            this.pose = pose;
            pose.pushPose();
        }

        public Transforming translate(float x, float y) {
            pose.translate(x, y, 0);
            return this;
        }

        public Transforming rotate(float angle) {
            pose.mulPose(Axis.ZP.rotation(angle));
            return this;
        }

        public Transforming scale(float scale) {
            pose.scale(scale, scale, 1);
            return this;
        }

        public Transforming then(Consumer<Transforming> task) {
            task.accept(this);
            return this;
        }

        public void end(Consumer<Transforming> task) {
            try { task.accept(this); } finally { pose.popPose(); }
        }

        public void end() {
            pose.popPose();
        }

        public Transforming subTransform(Consumer<Transforming> consumer) {
            pose.pushPose();
            try { consumer.accept(this); } finally { pose.popPose(); }
            return this;
        }
    }
}
