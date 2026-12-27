package indi.mopelotus.musichud.client.ui.render.gpu;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SceneRetirementTest {
    @Test
    void shutdownReleasesEvenTheLastFrameAndNestedResourcesOnce() {
        List<String> order = new ArrayList<>();
        List<Throwable> failures = new ArrayList<>();
        RuntimeException expected = new RuntimeException("release");
        SceneRetirement.retire(() -> {
            order.add("layer");
            SceneRetirement.retire(() -> order.add("texture"));
        });
        SceneRetirement.retire(() -> { throw expected; });
        SceneRetirement.retire(() -> order.add("pipeline"));
        SceneRetirement.endFrame();
        assertEquals(List.of(), order);
        SceneRetirement.drainOnShutdown(failures::add);
        SceneRetirement.drainOnShutdown(failures::add);
        SceneRetirement.endFrame();
        assertEquals(List.of("layer", "pipeline", "texture"), order);
        assertEquals(List.of(expected), failures);
    }
}
