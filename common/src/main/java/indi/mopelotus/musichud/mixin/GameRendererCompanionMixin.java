package indi.mopelotus.musichud.mixin;

import indi.mopelotus.musichud.client.companion.CompanionBridge;
import indi.mopelotus.musichud.client.ui.hud.renderer.HudSceneCapture;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererCompanionMixin {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void musichud_tuneweave$captureBackdrop(CallbackInfo ci) {
        HudSceneCapture.beforeGui(net.minecraft.client.Minecraft.getInstance().getMainRenderTarget());
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V", shift = At.Shift.AFTER))
    private void musichud_tuneweave$drawCompanion(CallbackInfo ci) { CompanionBridge.render(); }
}
