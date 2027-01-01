package indi.mopelotus.musichud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import icyllis.arc3d.opengl.GLDevice;
import icyllis.arc3d.vulkan.VulkanDevice;
import icyllis.arc3d.engine.ImmediateContext;
import icyllis.arc3d.engine.Task;
import icyllis.arc3d.granite.Recording;
import icyllis.modernui.mc.UIManager;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.gpu.MidFrameCommit;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneBlurSlot;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneRetirement;
import indi.mopelotus.musichud.client.ui.render.interop.SceneInterop;
import net.minecraft.client.gui.GuiGraphics;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Execute only the partial recordings belonging to the main task being added. */
@SuppressWarnings("UnstableApiUsage")
@Mixin(UIManager.class)
public abstract class UIManagerMixin {
    @Unique
    private static final Logger musichud_tuneweave$LOGGER = MusicHud.getLogger(UIManagerMixin.class);

    // Arc3D retains its current command buffer on failed submit. Do not record into it again.
    @Unique
    private ImmediateContext musichud_tuneweave$failedContext;

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/engine/ImmediateContext;addTask(Licyllis/arc3d/engine/Task;)Z"))
    private boolean musichud_tuneweave$runMidFrames(ImmediateContext context, Task task, Operation<Boolean> original,
                                           @Share("skipSubmit") LocalBooleanRef skipSubmit) {
        if (context == musichud_tuneweave$failedContext || context.isDeviceLost()) {
            if (task instanceof Recording main) MidFrameCommit.cancel(main);
            skipSubmit.set(true);
            return false;
        }
        musichud_tuneweave$failedContext = null;
        if (task instanceof Recording main && !MidFrameCommit.run(main, commit -> musichud_tuneweave$drawSegment(context, commit))) {
            // Let ModernUI close the main recording and release the layer through its normal path.
            skipSubmit.set(true);
            return false;
        }
        boolean added = !context.isDeviceLost() && original.call(context, task);
        if (!added) skipSubmit.set(true);
        return added;
    }

    @Unique
    private boolean musichud_tuneweave$drawSegment(ImmediateContext context, MidFrameCommit.Commit commit) {
        if (context.isDeviceLost() || !context.addTask(commit.recording())) {
            musichud_tuneweave$LOGGER.error("Failed to add a partial UI recording, batch={}", commit.batch());
            return false;
        }
        musichud_tuneweave$flushRenderCalls(context.getDevice());
        boolean submit = SceneInterop.requiresMidFrameSubmit();
        if (context.isDeviceLost() || (submit && (!context.submit() || context.isDeviceLost()))) {
            musichud_tuneweave$failedContext = context;
            musichud_tuneweave$LOGGER.error("Partial UI submit failed, batch={}, deviceLost={}. Suspending this UI context.",
                    commit.batch(), context.isDeviceLost());
            return false;
        }
        try {
            if (submit) SceneInterop.prepareGameGraphics();
            SceneBlurSlot.runAll(RenderRuntime.getInstance().gpu(), commit.batch());
        } catch (SceneInterop.SubmissionFailure failure) {
            musichud_tuneweave$failedContext = context;
            musichud_tuneweave$LOGGER.error("UI interop submission failed, batch={}. Suspending this UI context.",
                    commit.batch(), failure);
            return false;
        } finally {
            SceneInterop.restoreArc3d();
        }
        return true;
    }

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/engine/ImmediateContext;submit()Z"))
    private boolean musichud_tuneweave$submitFrame(ImmediateContext context, Operation<Boolean> original,
                                         @Share("skipSubmit") LocalBooleanRef skipSubmit) {
        if (skipSubmit.get() || context == musichud_tuneweave$failedContext || context.isDeviceLost()) return false;
        if (original.call(context) && !context.isDeviceLost()) return true;
        musichud_tuneweave$failedContext = context;
        musichud_tuneweave$LOGGER.error("Main UI submit failed, deviceLost={}. Suspending this UI context.",
                context.isDeviceLost());
        return false;
    }

    /** Retired textures are released only after this frame's recordings have been submitted. */
    @Inject(method = "render", at = @At("RETURN"))
    private void musichud_tuneweave$endFrame(GuiGraphics graphics, int mouseX, int mouseY,
                                    float deltaTick, CallbackInfo ci) {
        if (!SceneInterop.supportsMidFrameBlur()) {
            // No partial recordings: the blur sources only reach the GPU with this frame's main
            // recording, so resolve the queued blurs now, before the retirement clock advances.
            SceneBlurSlot.runAll(RenderRuntime.getInstance().gpu(), MidFrameCommit.currentBatch());
        }
        SceneRetirement.endFrame();
    }

    @Unique
    private static void musichud_tuneweave$flushRenderCalls(Object device) {
        if (device instanceof GLDevice gl) {
            gl.flushRenderCalls();
        } else if (device instanceof VulkanDevice vulkan) {
            vulkan.flushRenderCalls();
        }
    }
}
