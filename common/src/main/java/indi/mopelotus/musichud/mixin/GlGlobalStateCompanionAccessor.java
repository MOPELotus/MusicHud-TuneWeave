package indi.mopelotus.musichud.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** RenderPearl 26.4 shares current drawable/context state across OpenGL devices. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlGlobalState", remap = false)
public interface GlGlobalStateCompanionAccessor {
    @Accessor("currentWindow") static long musichud_tuneweave$currentWindow() { throw new AssertionError(); }
    @Accessor("currentWindow") static void musichud_tuneweave$currentWindow(long value) { throw new AssertionError(); }
    @Accessor("currentContext") static void musichud_tuneweave$currentContext(long value) { throw new AssertionError(); }
}
