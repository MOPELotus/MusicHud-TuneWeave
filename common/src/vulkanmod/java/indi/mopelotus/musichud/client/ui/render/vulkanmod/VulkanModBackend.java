package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import indi.mopelotus.musichud.client.ui.render.SceneBackend;
import indi.mopelotus.musichud.client.ui.render.ScenePipelineRenderer;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneGpuContext;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneRetirement;
import indi.mopelotus.musichud.client.ui.render.interop.SceneInterop;

/** Optional scene backend used only when VulkanMod is loading the game with Vulkan. */
public final class VulkanModBackend implements SceneBackend {
    private final VulkanModHudRenderer hud = new VulkanModHudRenderer();
    private VulkanModSceneGpuContext gpu;

    @Override
    public SceneGpuContext gpu() {
        if (gpu == null) {
            gpu = new VulkanModSceneGpuContext();
        }
        return gpu;
    }

    @Override
    public ScenePipelineRenderer pipelineRenderer() {
        return hud;
    }

    @Override
    public void recreateGpu() {
        VulkanModSceneGpuContext previous = gpu;
        gpu = null;
        if (previous != null) {
            SceneRetirement.retire(previous::close);
        }
    }

    @Override
    public void endFrame() {
        if (gpu != null) {
            gpu.endFrame();
        }
    }

    @Override
    public void close() {
        // Closing a retired GPU must not uninstall its replacement's interop bridge.
        SceneInterop.install(null);
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
        hud.close();
    }
}
