package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import indi.mopelotus.musichud.client.ui.render.pipeline.ScenePipeline;

public record VanillaScenePipeline(String name, RenderPipeline renderPipeline) implements ScenePipeline {
}
