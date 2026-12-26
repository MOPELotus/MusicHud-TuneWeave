package indi.mopelotus.musichud.mixin;

import icyllis.arc3d.granite.Recording;
import indi.mopelotus.musichud.client.ui.render.gpu.MidFrameCommit;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "icyllis.modernui.mc.UIManager$ViewRootImpl", remap = false)
public abstract class UiFrameSwapMixin {
    @Shadow Recording mLastFrameTask;

    // This read holds mRenderLock. By the time UIManager.render calls addTask the UI thread
    // has been notified and can already have recorded the next frame's background clear.
    @Inject(method = "swapFrameTask", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Licyllis/modernui/mc/UIManager$ViewRootImpl;mLastFrameTask:Licyllis/arc3d/granite/Recording;"))
    private void musichud_tuneweave$swapSegments(CallbackInfoReturnable<?> ci) {
        MidFrameCommit.onFrameSwap(mLastFrameTask != null);
    }

    @Inject(method = "endDrawLocked", at = @At("RETURN"))
    private void musichud_tuneweave$finishDraw(CallbackInfo ci) {
        MidFrameCommit.onDrawFinished();
    }
}
