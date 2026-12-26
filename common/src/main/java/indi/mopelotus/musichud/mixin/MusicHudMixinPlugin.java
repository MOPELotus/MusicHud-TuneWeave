package indi.mopelotus.musichud.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class MusicHudMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {
        // Dedicated servers have no UI host. Client validation runs before target transformation.
        if (getClass().getClassLoader().getResource("icyllis/modernui/mc/UIManager.class") != null) {
            indi.mopelotus.musichud.client.ui.ModernUiSupport.ensureProbed();
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".ModernUiGuardMixin")) return true;
        if (!indi.mopelotus.musichud.client.ui.ModernUiSupport.available()) return false;
        // Fabric remapping can encode string targets as internal JVM names.
        targetClassName = targetClassName.replace('/', '.');
        // These implement this mod's Scene runtime, not a replacement for host internals.
        if (mixinClassName.endsWith(".UIManagerMixin")
                || mixinClassName.endsWith(".UiFrameSwapMixin")
                || mixinClassName.endsWith(".VulkanSampledCopyMixin")) return true;
        if (targetClassName.startsWith("icyllis.modernui.")
                || targetClassName.startsWith("icyllis.arc3d.")) {
            // Lumen owns its implementation. Compatibility injections are only for official hosts.
            return !indi.mopelotus.musichud.client.compat.ModernUiHost.isLumen();
        }
        if (mixinClassName.endsWith(".DynamicFpsCompanionMixin")) {
            // Inspect availability without loading an optional target before Mixin transforms it.
            return getClass().getClassLoader().getResource("dynamic_fps/impl/DynamicFPSMod.class") != null;
        }
        if (mixinClassName.contains("ReactiveMusicCompatMixin")) {
            try {
                Class.forName("circuitlord.reactivemusic.ReactiveMusic", false, getClass().getClassLoader());
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
