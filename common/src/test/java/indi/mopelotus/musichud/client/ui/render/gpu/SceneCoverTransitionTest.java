package indi.mopelotus.musichud.client.ui.render.gpu;

import indi.mopelotus.musichud.client.ui.render.pipeline.SceneTextureRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneCoverTransitionTest {
    private final RecordingSceneGpu gpu = new RecordingSceneGpu();
    private final SceneCoverTransition transition = new SceneCoverTransition();

    @AfterEach void release() { transition.release(); }

    @Test void initialResolveFailureRetriesTheSameSourceNextFrame() {
        var source = cover("A");
        gpu.failNextDraw = true;
        assertNull(transition.update(gpu, source, 0, 64, 1f).cover());
        assertNotNull(transition.update(gpu, source, 0, 64, 1.01f).cover());
        assertTrue(transition.holds("A"));
    }

    @Test void failedResizeDoesNotPinTheOldRetiredTexture() {
        var source = cover("A");
        assertEquals(64, transition.update(gpu, source, 0, 64, 1f).cover().width());
        gpu.failNextDraw = true;
        assertNull(transition.update(gpu, source, 0, 128, 1.01f).cover());
        assertEquals(128, transition.update(gpu, source, 0, 128, 1.02f).cover().width());
    }

    @Test void clearingTheCoverDuringAFailedResizeDoesNotRestoreItOnRetry() {
        transition.update(gpu, cover("A"), 0, 64, 1f);
        gpu.failNextDraw = true;
        assertNull(transition.update(gpu, null, 1010, 128, 1.01f).cover());
        assertFalse(transition.holds("A"));
        assertNull(transition.update(gpu, null, 1010, 128, 1.02f).cover());
        assertEquals(1, gpu.draws.size());
    }

    @Test void earlyRetargetPreservesTheVisibleCoverInsteadOfOverwritingBothSamplers() {
        var first = transition.update(gpu, cover("A"), 0, 64, 1f).cover();
        transition.update(gpu, cover("B"), 1010, 64, 1.01f);
        transition.update(gpu, cover("C"), 1020, 64, 1.02f);
        SceneDraw blend = gpu.draws.getLast();
        assertEquals(ScenePipelineKey.SCENE_COVER_BLEND.name(), blend.pipeline().name());
        assertSame(first, blend.samplers().getFirst().texture());
        assertNotSame(first, blend.samplers().getLast().texture());
        assertTrue(transition.holds("A"));
        assertFalse(transition.holds("B"));
        assertTrue(transition.holds("C"));
    }

    @Test void laterRetargetStillFreezesTheLastBlend() {
        transition.update(gpu, cover("A"), 0, 64, 1f);
        transition.update(gpu, cover("B"), 1010, 64, 1.01f);
        var mixed = transition.update(gpu, cover("B"), 1010, 64, 1.2f).cover();
        transition.update(gpu, cover("C"), 1210, 64, 1.21f);
        SceneDraw copy = gpu.draws.get(gpu.draws.size() - 2);
        SceneDraw blend = gpu.draws.getLast();
        assertSame(mixed, copy.samplers().getFirst().texture());
        assertSame(copy.target(), blend.samplers().getFirst().texture());
        assertFalse(transition.holds("A"));
        assertFalse(transition.holds("B"));
        assertTrue(transition.holds("C"));
    }

    @Test void restoringAnOlderCoverDuringFadeOutDropsTheRetiredArtwork() {
        transition.update(gpu, cover("A"), 0, 64, 1f);
        transition.update(gpu, null, 1010, 64, 1.01f);
        assertTrue(transition.holds("A"));
        var restored = transition.update(gpu, cover("B"), 0, 64, 1.02f);
        assertFalse(restored.animated());
        assertFalse(transition.holds("A"));
        assertTrue(transition.holds("B"));
    }

    private static SceneCoverSource cover(String id) {
        return new SceneCoverSource(new SceneTextureRef() {}, 64, 64, id);
    }
}
