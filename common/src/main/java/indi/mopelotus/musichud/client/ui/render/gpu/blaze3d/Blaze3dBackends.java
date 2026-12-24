package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.GpuDevice;
import indi.mopelotus.musichud.MusicHud;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;

public final class Blaze3dBackends {
    private static final String VULKAN_DEVICE = "net.vulkanmod.render.engine.VkGpuDevice";
    private static final Field BACKEND = backendField();

    private Blaze3dBackends() {
    }

    public static boolean isOpenGl(GpuDevice device) {
        return device != null && "OpenGL".equals(device.getBackendName());
    }

    public static boolean isVulkan(GpuDevice device) {
        return device != null && "Vulkan".equals(device.getBackendName());
    }

    public static boolean isVulkanModLoaded() {
        try {
            Class.forName("net.vulkanmod.vulkan.Renderer", false, Blaze3dBackends.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** ModernUI's Vulkan bridge cannot use an incompatible device or validation wrapper. */
    public static boolean isVulkanModDevice(GpuDevice device) {
        if (!isVulkan(device)) return false;
        if (VULKAN_DEVICE.equals(device.getClass().getName())) return true;
        Object backend = backend(device);
        return backend != null && VULKAN_DEVICE.equals(backend.getClass().getName());
    }

    private static @Nullable Object backend(GpuDevice device) {
        if (device == null || BACKEND == null) {
            return null;
        }
        try {
            Object backend = BACKEND.get(device);
            return backend == device ? null : backend;
        } catch (IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private static @Nullable Field backendField() {
        if (GpuDevice.class.isInterface()) return null;
        try {
            Field field = GpuDevice.class.getDeclaredField("backend");
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException | RuntimeException failure) {
            MusicHud.getLogger(Blaze3dBackends.class)
                    .warn("Scene interop: cannot reach the game render backend");
            return null;
        }
    }
}
