package indi.mopelotus.musichud.client.ui.render.gpu;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Defers GPU resource release until no recording that could still sample the resource can execute.
 * <p>
 * The clock advances at the end of a rendered frame, after every partial recording of that frame and
 * the main one have been submitted: the UI thread records about one frame ahead, so a texture retired
 * during frame N can still be sampled by a recording that executes in frame N + 1.
 * <p>
 * A wall-clock floor covers VulkanMod's frames in flight: a few frames at a high frame rate can
 * span less wall time than the GPU needs.
 */
public final class SceneRetirement {
    private static final int FRAMES = 3;
    private static final long MIN_MILLIS = 50L;
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static long frame;

    private SceneRetirement() {
    }

    /** Advances the retirement clock; called once per rendered frame. */
    public static void endFrame() {
        List<Runnable> due = null;
        long now = System.currentTimeMillis();
        synchronized (ENTRIES) {
            frame++;
            for (Iterator<Entry> iterator = ENTRIES.iterator(); iterator.hasNext(); ) {
                Entry entry = iterator.next();
                if (frame - entry.frame >= FRAMES && now - entry.millis >= MIN_MILLIS) {
                    iterator.remove();
                    if (due == null) {
                        due = new ArrayList<>();
                    }
                    due.add(entry.release);
                }
            }
        }
        if (due != null) {
            for (Runnable release : due) {
                release.run();
            }
        }
    }

    /** The UI and render owners have stopped. No subsequent frame will advance this queue. */
    public static void drainOnShutdown(Consumer<Throwable> failureHandler) {
        while (true) {
            List<Entry> pending;
            synchronized (ENTRIES) {
                if (ENTRIES.isEmpty()) return;
                pending = List.copyOf(ENTRIES);
                ENTRIES.clear();
            }
            for (Entry entry : pending) {
                try {
                    entry.release.run();
                } catch (Throwable failure) {
                    failureHandler.accept(failure);
                }
            }
        }
    }

    public static void retire(Runnable release) {
        long now = System.currentTimeMillis();
        synchronized (ENTRIES) {
            ENTRIES.add(new Entry(frame, now, release));
        }
    }

    public static void retire(SceneGpuContext owner, SceneGpuTexture texture) {
        retire(() -> owner.release(texture));
    }

    public static void retire(SceneGpuContext owner, SceneMesh mesh) {
        retire(() -> owner.release(mesh));
    }

    private record Entry(long frame, long millis, Runnable release) {
    }
}
