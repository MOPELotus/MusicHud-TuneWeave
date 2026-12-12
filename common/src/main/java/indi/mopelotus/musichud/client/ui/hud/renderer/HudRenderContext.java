package indi.mopelotus.musichud.client.ui.hud.renderer;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudRenderState;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudUniform;
import indi.mopelotus.musichud.client.ui.hud.pipelines.HudUniformSnapshot;
import indi.mopelotus.musichud.client.ui.hud.pipelines.RenderStateUtil;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

import java.util.HashMap;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.*;
import java.util.Map;
import java.util.function.Consumer;

public class HudRenderContext {
    private static final RenderStateUtil UNIFORM_WRITER = new RenderStateUtil();
    @Getter
    private static HudRenderContext current;

    private final Deque<ScreenRectangle> scissorStack = new ArrayDeque<>();

    private final Map<StorageKey, DynamicGpuDataStorageMapped<HudUniformSnapshot>> storageMap = new HashMap<>();
    private final Map<StorageKey, HudUniformSnapshot> pendingUniforms = new HashMap<>();
    private final Map<StorageKey, GpuBufferSlice> uniformSlices = new HashMap<>();

    @Getter
    private GuiGraphicsExtractor graphics;
    @Getter @Setter
    private boolean desktopOrigin;

    public void setGraphics(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
        activate();
    }

    public void activate() { current = this; }

    public HudRenderContext() {
        current = this;
    }

    public void clearContext() {
        for (DynamicGpuDataStorageMapped<?> storage : storageMap.values()) {
            storage.endFrame();
        }
        pendingUniforms.clear();
        uniformSlices.clear();
        graphics = null;
        scissorStack.clear();
        ModernTextGeometry.endFrame();
    }

    public void prepareUniforms() {
        for (Map.Entry<StorageKey, HudUniformSnapshot> entry : pendingUniforms.entrySet()) {
            StorageKey key = entry.getKey();
            HudUniformSnapshot uniform = entry.getValue();
            // endFrame rotates storage and retires old buffers. Never retain slices across frames.
            DynamicGpuDataStorageMapped<HudUniformSnapshot> storage = storageMap.computeIfAbsent(key, k ->
                    indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources.RENDER.create(() ->
                            new DynamicGpuDataStorageMapped<>(key.uboName(), uniform.size(), GpuBuffer.USAGE_UNIFORM, 256)));
            uniformSlices.put(key, storage.writeData(uniform));
        }
    }

    public @NonNull Matrix3x2f currentPose() {
        return new Matrix3x2f(graphics.pose());
    }

    public ScreenRectangle activeScissor() {
        return scissorStack.isEmpty() ? null : HudTextScissor.visibleArea(scissorStack.peek(), guiWidth(), guiHeight());
    }

    public void submitHudRenderState(HudRenderState hudRenderState) {
        ScreenRectangle clip = hudRenderState.scissorArea();
        if (clip != null && (clip.width() <= 0 || clip.height() <= 0)) return;
        UNIFORM_WRITER.submitGuiElementRenderState(graphics, hudRenderState);

        HudUniform[] uniforms = hudRenderState.uniforms();
        if (uniforms != null) {
            for (HudUniform uniform : uniforms) {
                StorageKey key = new StorageKey(hudRenderState.pipeline(), uniform.getUBOName());
                pendingUniforms.put(key, HudUniformSnapshot.capture(uniform));
            }
        }
    }

    public void bindAllUniforms(RenderPass pass) {
        if (pass == null) return;
        for (Map.Entry<StorageKey, GpuBufferSlice> entry : uniformSlices.entrySet()) {
            StorageKey key = entry.getKey();
            pass.setUniform(key.uboName(), entry.getValue());
        }
    }

    public void nextStratum() {
        graphics.nextStratum();
    }

    public Transforming transform() {
        return new Transforming(graphics);
    }

    public void blit(RenderPipeline renderPipeline, Identifier identifier,
                     int targetX, int targetY, int sourceX, int sourceY,
                     int targetWidth, int targetHeight, int sourceWidth, int sourceHeight,
                     int textureWidth, int textureHeight) {
        graphics.blit(renderPipeline, identifier,
                targetX, targetY, sourceX, sourceY,
                targetWidth, targetHeight, sourceWidth, sourceHeight,
                textureWidth, textureHeight);
    }

    public void blit(RenderPipeline renderPipeline, Identifier identifier,
                     int targetX, int targetY, int sourceX, int sourceY,
                     int targetWidth, int targetHeight, int sourceWidth, int sourceHeight) {
        graphics.blit(renderPipeline, identifier,
                targetX, targetY, sourceX, sourceY,
                targetWidth, targetHeight, sourceWidth, sourceHeight);
    }

    public void blit(RenderPipeline pipeline, Identifier texture,
                     int x, int y, int sourceX, int sourceY,
                     int width, int height, int sourceWidth, int sourceHeight,
                     int textureWidth, int textureHeight, int tint) {
        graphics.blit(pipeline, texture, x, y, sourceX, sourceY,
                width, height, sourceWidth, sourceHeight, textureWidth, textureHeight, tint);
    }

    public int guiWidth() {
        return graphics.guiWidth();
    }

    public int guiHeight() {
        return graphics.guiHeight();
    }

    public void pushScissor(int fromX, int fromY, int toX, int toY) {
        ScreenRectangle rectangle = new ScreenRectangle(fromX, fromY, Math.max(0, toX - fromX), Math.max(0, toY - fromY))
                .transformAxisAligned(graphics.pose());
        ScreenRectangle parent = scissorStack.peek();
        if (parent != null) {
            ScreenRectangle intersection = parent.intersection(rectangle);
            rectangle = intersection == null ? ScreenRectangle.empty() : intersection;
        }
        scissorStack.push(rectangle);
        graphics.enableScissor(fromX, fromY, toX, toY);
    }

    public void popScissor() {
        if (!scissorStack.isEmpty()) scissorStack.pop();
        graphics.disableScissor();
    }

    public void drawString(Font font, String text, int x, int y, int color, boolean dropShadow) {
        if (dropShadow) graphics.text(font, text, x, y, color, true);
        else drawGradientString(font, text, x, y, GradientSpec.flat(color), 1f);
    }

    public void drawGradientString(Font font, String text, int x, int y, GradientSpec gradient, float alpha) {
        if (font == null || text == null || text.isEmpty() || gradient == null || !(alpha > 0f)) return;
        // Direct glyph submissions have no bounds for Minecraft's usual visibility culling.
        // Its renderer clamps scissors to the window, but RenderPearl rejects an empty result.
        ScreenRectangle scissor = HudTextScissor.visibleArea(scissorStack.peek(), guiWidth(), guiHeight());
        if (scissor.width() <= 0 || scissor.height() <= 0) return;
        List<GradientTextRenderState> states;
        try {
            states = GradientTextRenderer.build(font, text, x, y, gradient, alpha,
                    scissor, currentPose());
        } catch (RuntimeException | LinkageError error) {
            indi.mopelotus.musichud.MusicHud.getLogger(HudRenderContext.class)
                    .debug("Gradient text geometry failed", error);
            graphics.text(font, text, x, y, gradient.sample(0.5f, alpha), false);
            return;
        }
        for (GradientTextRenderState state : states) UNIFORM_WRITER.submitGlyphRenderState(graphics, state);
    }

    public void fill(int fromX, int fromY, int toX, int toY, int color) {
        graphics.fill(fromX, fromY, toX, toY, color);
    }

    private record StorageKey(RenderPipeline pipeline, String uboName) {
    }

    public static class Transforming {
        private final Matrix3x2fStack pose;

        private Transforming(GuiGraphicsExtractor guiGraphics) {
            this.pose = guiGraphics.pose();
            pose.pushMatrix();
        }

        public Transforming translate(float x, float y) {
            pose.translate(x, y);
            return this;
        }

        public Transforming rotate(float angle) {
            pose.rotate(angle);
            return this;
        }

        public Transforming scale(float scale) {
            pose.scale(scale);
            return this;
        }

        public Transforming then(Consumer<Transforming> task) {
            task.accept(this);
            return this;
        }

        public void end(Consumer<Transforming> task) {
            try {
                task.accept(this);
            } finally {
                pose.popMatrix();
            }
        }

        public void end() {
            pose.popMatrix();
        }

        public Transforming subTransform(Consumer<Transforming> consumer) {
            pose.pushMatrix();
            try {
                consumer.accept(this);
            } finally {
                pose.popMatrix();
            }
            return this;
        }
    }
}
