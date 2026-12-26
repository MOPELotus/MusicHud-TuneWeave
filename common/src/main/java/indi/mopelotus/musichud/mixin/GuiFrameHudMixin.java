package indi.mopelotus.musichud.mixin;

import indi.mopelotus.musichud.client.companion.CompanionBridge;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GuiFrameHudMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void musichud_tuneweave$beginFrameStamp(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        RenderRuntime.getInstance().beginFrameStamp();
    }

    // Vanilla has flushed the in-game HUD and all screens. Only the desktop export runs here.
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;", remap = false))
    private void musichud_tuneweave$exportDesktopFrame(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        if (Minecraft.getInstance().isGameLoadFinished()) CompanionBridge.render();
    }
}
