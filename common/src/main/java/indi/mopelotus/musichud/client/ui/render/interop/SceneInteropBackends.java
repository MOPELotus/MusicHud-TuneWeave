package indi.mopelotus.musichud.client.ui.render.interop;

import com.mojang.blaze3d.systems.GpuDevice;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.Blaze3dBackends;
import indi.mopelotus.musichud.client.ui.render.interop.gl.GlInteropBackend;

import java.util.concurrent.atomic.AtomicBoolean;

public final class SceneInteropBackends {
    private static final String BACKEND_PROPERTY = "musichud_tuneweave.debug.sceneBackend";
    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private SceneInteropBackends() {
    }

    public static SceneInteropBackend create(GpuDevice device) {
        SceneInteropBackend backend = select(device);
        if (LOGGED.compareAndSet(false, true)) {
            String name = backend == SceneInteropBackend.NOOP
                    ? "none" : backend.getClass().getSimpleName();
            // Capabilities are resolved lazily (arc3d's device appears after ModernUI starts).
            MusicHud.getLogger(SceneInteropBackends.class).info(
                    "Scene interop backend: {} (delayedExport={})",
                    name, backend.delaysExportedTextures());
        }
        return backend;
    }

    private static SceneInteropBackend select(GpuDevice device) {
        String requested = System.getProperty(BACKEND_PROPERTY, "auto");
        if ("none".equalsIgnoreCase(requested)) {
            return SceneInteropBackend.NOOP;
        }
        boolean openGl = Blaze3dBackends.isOpenGl(device);
        boolean vulkan = Blaze3dBackends.isVulkanModLoaded() && Blaze3dBackends.isVulkanModDevice(device);
        if ("gl".equalsIgnoreCase(requested)) {
            return openGl ? GlInteropBackend.INSTANCE : SceneInteropBackend.NOOP;
        }
        if ("vk".equalsIgnoreCase(requested)) {
            return vulkan ? createVulkan() : SceneInteropBackend.NOOP;
        }
        if (openGl) {
            return GlInteropBackend.INSTANCE;
        }
        if (vulkan) {
            return createVulkan();
        }
        if (Blaze3dBackends.isVulkan(device)) {
            MusicHud.getLogger(SceneInteropBackends.class).warn(
                    "Vulkan renderer without a supported interop bridge; UI-layer scene effects are disabled");
        }
        return SceneInteropBackend.NOOP;
    }

    private static SceneInteropBackend createVulkan() {
        // Do not link optional VulkanMod types until its renderer is actually active.
        try {
            Class<?> type = Class.forName(
                    "indi.mopelotus.musichud.client.ui.render.interop.vk.VkInteropBackend",
                    true, SceneInteropBackends.class.getClassLoader());
            Object backend = type.getMethod("create").invoke(null);
            return backend instanceof SceneInteropBackend result ? result : SceneInteropBackend.NOOP;
        } catch (Throwable failure) {
            MusicHud.getLogger(SceneInteropBackends.class).warn("VulkanMod interop could not be created", failure);
            return SceneInteropBackend.NOOP;
        }
    }
}
