package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.opengl.GlDevice;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.gl.NeoForgeValidationBridge;

public final class Blaze3dBackends {
    private static final String VULKAN_DEVICE = "net.vulkanmod.render.engine.VkGpuDevice";

    private Blaze3dBackends() {
    }

    public static boolean isOpenGl(GpuDevice device) {
        if (device == null) return false;
        return NeoForgeValidationBridge.unwrapDevice(device) instanceof GlDevice
                || "OpenGL".equals(device.getBackendName());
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
        return isVulkan(device) && VULKAN_DEVICE.equals(device.getClass().getName());
    }

}
