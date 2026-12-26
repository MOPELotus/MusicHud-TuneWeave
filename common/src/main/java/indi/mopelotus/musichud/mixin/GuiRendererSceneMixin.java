package indi.mopelotus.musichud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderPass;
import indi.mopelotus.musichud.client.ui.render.HudEditorCapture;
import indi.mopelotus.musichud.client.companion.CompanionBridge;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.SceneRenderContext;
import indi.mopelotus.musichud.client.ui.render.SceneRenderContextImpl;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.HudMeshBinding;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Only the main GUI frame drives the singleton scene context; other {@link GuiRenderer} instances
 * render their own state into offscreen targets.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererSceneMixin {
    @Shadow @Final private GuiRenderState renderState;

    @Unique
    private boolean music_hud$ownsFrame() {
        return SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && impl.ownsState(renderState);
    }

    @Inject(method = "prepare", at = @At("HEAD"))
    private void music_hud$beginGuiFrame(CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        RenderRuntime.getInstance().beginFrameStamp();
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private void music_hud$drawDeferredBackdrop(GpuBufferSlice fog, CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        RenderRuntime.getInstance().drawDeferredBackdrop();
    }

    @Redirect(method = "draw",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;processBlurEffect()V"))
    private void music_hud$captureBeforeUi(GameRenderer gameRenderer) {
        if (HudEditorCapture.captureNow(renderState)) return;
        gameRenderer.processBlurEffect();
    }

    @Inject(method = "draw", at = @At("RETURN"))
    private void music_hud$captureWithoutUi(GpuBufferSlice fog, CallbackInfo ci) {
        HudEditorCapture.captureNow(renderState);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void music_hud$endGuiFrame(GpuBufferSlice fog, CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        ((SceneRenderContextImpl) SceneRenderContext.getCurrent()).endGuiFrame();
    }

    @Inject(method = "executeDraw", at = @At("HEAD"))
    private void music_hud$bindDrawUniforms(@Coerce Object draw, RenderPass pass, GpuBuffer indexBuffer,
                                          VertexFormat.IndexType indexType, CallbackInfo ci) {
        if (!(SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl)) return;
        if (!impl.ownsState(renderState) && !CompanionBridge.ownsDrawState(renderState)) return;
        GuiRendererDrawAccessor accessor = (GuiRendererDrawAccessor) draw;
        impl.bindDrawUniforms(pass, accessor.music_hud$textureSetup(), accessor.music_hud$pipeline());
    }

    /** Keep vanilla's draw order, pipeline, scissor and samplers. Only replace the identity quad. */
    @WrapOperation(method = "executeDraw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderPass;drawIndexed(IIII)V"))
    private void music_hud$drawResidentMesh(RenderPass pass, int baseVertex, int firstIndex,
                                          int indexCount, int instances, Operation<Void> original,
                                          @Coerce Object draw, RenderPass guiPass, GpuBuffer indexBuffer,
                                          VertexFormat.IndexType indexType) {
        if (indexCount == 6 && SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && (impl.ownsState(renderState) || CompanionBridge.ownsDrawState(renderState))) {
            GuiRendererDrawAccessor accessor = (GuiRendererDrawAccessor) draw;
            HudMeshBinding mesh = impl.hudMesh(accessor.music_hud$textureSetup());
            if (mesh != null && mesh.tryDraw(pass, accessor.music_hud$vertexBuffer(), indexBuffer, indexType,
                    instances, () -> original.call(pass, 0, 0, mesh.indexCount(), instances))) {
                return;
            }
        }
        original.call(pass, baseVertex, firstIndex, indexCount, instances);
    }
}
