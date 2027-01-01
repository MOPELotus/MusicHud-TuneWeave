package indi.mopelotus.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.RefCnt;
import icyllis.arc3d.engine.Device;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.engine.Image;
import icyllis.arc3d.opengl.GLDevice;
import icyllis.arc3d.opengl.GLImageDesc;
import indi.mopelotus.musichud.client.ui.render.interop.InteropCapabilities;
import indi.mopelotus.musichud.client.ui.render.interop.InteropSource;
import indi.mopelotus.musichud.client.ui.render.interop.InteropUsage;
import indi.mopelotus.musichud.client.ui.render.interop.SceneInterop;
import indi.mopelotus.musichud.client.ui.render.interop.SceneInteropBackend;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL11;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Ownership/validation only: the device sentinel never executes a graphics operation. */
class SceneBlurOwnershipTest {
    private SceneInteropBackend previous;

    @BeforeEach void enableInterop() {
        previous = SceneInterop.backend();
        SceneInterop.install(new SceneInteropBackend() {
            @Override public InteropCapabilities capabilities() { return new InteropCapabilities(true, true); }
        });
    }

    @AfterEach void restoreInterop() { SceneInterop.install(previous); }

    @Test void requestsAfterDetachOrShutdownReleaseTheirSnapshotsWithoutSubmittingWork() {
        var slot = new SceneBlurSlot();
        try {
            slot.register();
            slot.unregister();
            assertDropped(slot, 32, 32, 4);
            slot.register();
            assertFalse(slot.isDisabled());
            slot.shutdown();
            slot.register();
            assertTrue(slot.isDisabled());
            assertDropped(slot, 32, 32, 4);
        } finally { slot.unregister(); }
    }

    @Test void invalidBoundsAndNonfiniteRadiusNeverReachTheGpuOrLeakASnapshot() {
        var slot = new SceneBlurSlot();
        slot.register();
        try {
            assertDropped(slot, 8193, 1, 3);
            assertDropped(slot, 1, 0, 3);
            assertDropped(slot, 1, 1, Float.NaN);
            assertDropped(slot, 1, 1, Float.POSITIVE_INFINITY);
        } finally { slot.unregister(); }
    }

    @Test void queuedBlurDoesNotRequireARecordingForTheNextBatch() {
        var slot = new SceneBlurSlot();
        slot.register();
        try {
            var source = new Snapshot();
            int batch = MidFrameCommit.currentBatch();
            slot.request(source, 0, 0, 1, 1, 32, 32, 4);
            // The UI can start the next batch before the renderer consumes this one.
            assertFalse(SceneBlurSlot.hasPending(batch + 1));
            SceneBlurSlot.runAll(new RecordingSceneGpu(), batch + 1);
            assertTrue(SceneBlurSlot.hasPending(batch));
            assertFalse(source.released);
            SceneBlurSlot.discardBatch(batch);
            assertTrue(source.released);
            assertFalse(SceneBlurSlot.hasPending(batch));
        } finally { slot.unregister(); }
    }

    @Test void cancellingOneBatchDoesNotReleaseAnotherFramesSnapshot() {
        var slot = new SceneBlurSlot();
        slot.register();
        try {
            var source = new Snapshot();
            int batch = MidFrameCommit.currentBatch();
            slot.request(source, 0, 0, 1, 1, 32, 32, 4);
            SceneBlurSlot.discardBatch(batch - 1);
            assertFalse(source.released);
            assertTrue(SceneBlurSlot.hasPending());
            SceneBlurSlot.discardBatch(batch);
            assertTrue(source.released);
            assertFalse(SceneBlurSlot.hasPending());
        } finally { slot.unregister(); }
    }

    @Test void detachDuringImportCannotPublishOrReuseThePreviousAttachmentsBlur() {
        var slot = new SceneBlurSlot();
        var imports = new AtomicInteger();
        var snapshot = new Snapshot();
        SceneInterop.install(new SceneInteropBackend() {
            @Override public InteropCapabilities capabilities() { return new InteropCapabilities(true, true); }

            @Override public InteropSource importImage(Image image, InteropUsage usage) {
                if (imports.incrementAndGet() == 1) {
                    // The render thread already dequeued the old request. The UI reuses the row
                    // and its backing image before that import returns.
                    slot.unregister();
                    slot.register();
                    slot.request(RefCnt.create(image), 0, 0, 1, 1, 32, 32, 4, true);
                }
                image.unref();
                return new InteropSource() {
                    @Override public int width() { return 32; }
                    @Override public int height() { return 32; }
                    @Override public void close() {}
                };
            }
        });
        var gpu = new RecordingSceneGpu();
        slot.register();
        try {
            slot.request(snapshot, 0, 0, 1, 1, 32, 32, 9, true);
            SceneBlurSlot.runAll(gpu, MidFrameCommit.currentBatch());
            assertEquals(1, slot.publishedScale(), "Detached 4x blur must not be published");
            assertTrue(SceneBlurSlot.hasPending(), "The new attachment still owns its request");
            SceneBlurSlot.runAll(gpu, MidFrameCommit.currentBatch());
            assertEquals(2, imports.get(), "The old attachment must retire its imported source");
            assertEquals(2, slot.publishedScale());
            assertTrue(snapshot.released);
            assertFalse(slot.isDisabled());
        } finally { slot.unregister(); }
    }

    private static void assertDropped(SceneBlurSlot slot, int width, int height, float sigma) {
        var source = new Snapshot();
        slot.request(source, 0, 0, 1, 1, width, height, sigma);
        assertTrue(source.released);
        assertNull(slot.image());
        assertFalse(SceneBlurSlot.hasPending());
    }

    private static final class Snapshot extends Image {
        private static final Device DEVICE = deviceSentinel();
        boolean released;

        Snapshot() {
            super(DEVICE, true, new GLImageDesc(GL11.GL_TEXTURE_2D, GL11.GL_RGBA8,
                    Engine.ImageType.k2D, ColorInfo.CT_RGBA_8888, 32, 32, 1, 1, 1, 1, 0), null);
        }

        @Override protected void onRelease() { released = true; }

        private static Device deviceSentinel() {
            try {
                var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                field.setAccessible(true);
                var unsafe = (sun.misc.Unsafe) field.get(null);
                return (Device) unsafe.allocateInstance(GLDevice.class);
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
    }
}
