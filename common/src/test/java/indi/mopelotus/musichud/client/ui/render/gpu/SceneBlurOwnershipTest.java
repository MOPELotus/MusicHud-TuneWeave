package indi.mopelotus.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.ImageInfo;
import icyllis.arc3d.sketch.Image;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneBlurOwnershipTest {
    @Test void requestsAfterDetachOrShutdownReleaseTheirSnapshotsWithoutSubmittingWork() {
        var slot = new SceneBlurSlot();
        slot.register();
        slot.unregister();
        assertDropped(slot, 32, 32, 4);
        slot.register();
        assertFalse(slot.isDisabled());
        slot.shutdown();
        slot.register();
        assertTrue(slot.isDisabled());
        assertDropped(slot, 32, 32, 4);
        slot.unregister();
    }

    @Test void invalidBoundsAndNonfiniteRadiusNeverReachTheGpuOrLeakASnapshot() {
        var slot = new SceneBlurSlot();
        slot.register();
        assertDropped(slot, 8193, 1, 3);
        assertDropped(slot, 1, 0, 3);
        assertDropped(slot, 1, 1, Float.NaN);
        assertDropped(slot, 1, 1, Float.POSITIVE_INFINITY);
        slot.unregister();
    }

    private static void assertDropped(SceneBlurSlot slot, int width, int height, float sigma) {
        var source = new Snapshot();
        slot.request(source, 0, 0, 1, 1, width, height, sigma);
        assertTrue(source.released);
        assertNull(slot.image());
    }

    private static final class Snapshot extends Image {
        boolean released;
        Snapshot() {
            super(ImageInfo.make(32, 32, ColorInfo.CT_RGBA_8888, ColorInfo.AT_PREMUL, null));
        }
        @Override protected void deallocate() {
            released = true;
        }
    }
}
