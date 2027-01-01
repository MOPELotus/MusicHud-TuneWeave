package indi.mopelotus.musichud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import icyllis.arc3d.granite.Recording;
import icyllis.arc3d.granite.RecordingContext;
import indi.mopelotus.musichud.client.ui.render.gpu.MidFrameCommit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Seal before ModernUI publishes the task and wakes the render thread. */
@Mixin(targets = "icyllis.modernui.mc.UIManager$ViewRootImpl", remap = false)
public abstract class UiFrameSwapMixin {
    @WrapOperation(method = "endDrawLocked", at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/granite/RecordingContext;snap()Licyllis/arc3d/granite/Recording;"))
    private Recording musichud_tuneweave$sealFrame(RecordingContext context, Operation<Recording> original) {
        Recording main = null;
        try {
            main = original.call(context);
            return main;
        } finally {
            MidFrameCommit.seal(main);
        }
    }

    // A frame dropped or interrupted before swapFrameTask never reaches UIManager.render.
    @WrapOperation(method = {"endDrawLocked", "cancelPendingFrame"}, at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/granite/Recording;close()V"))
    private void musichud_tuneweave$cancelFrame(Recording main, Operation<Void> original) {
        try {
            MidFrameCommit.cancel(main);
        } finally {
            original.call(main);
        }
    }
}
