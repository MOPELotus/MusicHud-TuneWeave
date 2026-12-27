package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import indi.mopelotus.musichud.client.ui.render.SceneBackend;
import indi.mopelotus.musichud.client.ui.render.SceneBackendFactory;

/** Neutral factory; loaded only when the loader detects VulkanMod. */
public final class VulkanModBackendFactory implements SceneBackendFactory {
    @Override
    public SceneBackend create() {
        return new VulkanModBackend();
    }
}
