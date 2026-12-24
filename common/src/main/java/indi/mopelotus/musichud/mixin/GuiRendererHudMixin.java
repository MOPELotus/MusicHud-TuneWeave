package indi.mopelotus.musichud.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


@Mixin(GuiRenderer.class)
public class GuiRendererHudMixin {

    @ModifyVariable(method = "executeDrawRange", at = @At("HEAD"), argsOnly = true)
    private RenderTarget musichud_tuneweave$desktopTarget(RenderTarget original) {
        return indi.mopelotus.musichud.client.companion.CompanionBridge.destination((GuiRenderer) (Object) this, original);
    }

    @Inject(method = "executeDrawRange", at = @At("RETURN"))
    private void musichud_tuneweave$replayCompanion(CallbackInfo ci) {
        indi.mopelotus.musichud.client.companion.CompanionBridge.replay((GuiRenderer) (Object) this, null, null, null, 0, 0);
    }

}
