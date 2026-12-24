package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneSampling;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneTextureRef;

public record GpuTextureViewRef(GpuTextureView view, SceneSampling sampling) implements SceneTextureRef {
    public GpuTextureViewRef(GpuTextureView view) {
        this(view, SceneSampling.LINEAR);
    }
}
