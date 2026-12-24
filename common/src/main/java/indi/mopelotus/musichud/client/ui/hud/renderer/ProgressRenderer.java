package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.client.ui.render.*;
import indi.mopelotus.musichud.client.ui.render.pipeline.*;
import indi.mopelotus.musichud.client.ui.render.text.*;

import indi.mopelotus.musichud.client.ui.hud.metadata.DynamicStatusUniform;
import indi.mopelotus.musichud.client.ui.render.SceneStyle;
import indi.mopelotus.musichud.client.ui.hud.metadata.ProgressBarData;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneRenderPipelines;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneTextureSetup;
import lombok.Getter;
import lombok.Setter;
import org.joml.Matrix3x2f;

public class ProgressRenderer implements RenderLayer {
    private final DynamicStatusUniform hudDynamicStatus = DynamicStatusUniform.getInstance();
    @Setter
    @Getter
    private ProgressBarData progressData;

    public void configure(ProgressBarData data) {
        this.progressData = data;
    }

    @Override
    public void render(SceneRenderContext hudRenderContext) {
        if (progressData == null || progressData.getHudStyle().getHeight() <= 0) return;

        SceneStyle hudStyle = progressData.getHudStyle();
        hudStyle.pushClip(hudRenderContext);
        try {
            hudRenderContext.submit(this,
                    new SceneElementRenderState(
                            SceneRenderPipelines.PROGRESS_BAR,
                            SceneTextureSetup.NONE,
                            new Matrix3x2f(hudRenderContext.currentPose()),
                            hudStyle,
                            hudStyle,
                            progressData,
                            hudDynamicStatus
                    )
            );
        } finally {
            hudStyle.popClip(hudRenderContext);
        }
    }
}
