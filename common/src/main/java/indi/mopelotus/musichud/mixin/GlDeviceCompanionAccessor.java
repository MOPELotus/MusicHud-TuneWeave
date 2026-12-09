package indi.mopelotus.musichud.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlDevice", remap = false)
public interface GlDeviceCompanionAccessor {
    @Accessor("stateManager") com.mojang.renderpearl.backend.opengl.GlStateManager musichud_tuneweave$stateManager();
    @Accessor("glContext") long musichud_tuneweave$context();
    @Accessor("initialWindowHandle") long musichud_tuneweave$utilityWindow();
}
