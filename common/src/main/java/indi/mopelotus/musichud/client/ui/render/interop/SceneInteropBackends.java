package indi.mopelotus.musichud.client.ui.render.interop;

import com.mojang.blaze3d.systems.GpuDevice;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.Blaze3dBackends;
import indi.mopelotus.musichud.client.ui.render.interop.gl.GlInteropBackend;

import java.util.concurrent.atomic.AtomicBoolean;

public final class SceneInteropBackends {
    private static final String BACKEND_PROPERTY = "musichud_tuneweave.debug.sceneBackend";
    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private SceneInteropBackends() {
    }

    public static SceneInteropBackend create(GpuDevice device) {
        SceneInteropBackend backend = select(device);
        if (LOGGED.compareAndSet(false, true)) {
            String name = backend == SceneInteropBackend.NOOP
                    ? "none" : backend.getClass().getSimpleName();
            // Capabilities are resolved lazily (arc3d's device appears after ModernUI starts).
            MusicHud.getLogger(SceneInteropBackends.class).info(
                    "Scene interop backend: {} (delayedExport={})",
                    name, backend.delaysExportedTextures());
        }
        return backend;
    }

    private static SceneInteropBackend select(GpuDevice device) {
        String requested = System.getProperty(BACKEND_PROPERTY, "auto");
        if ("none".equalsIgnoreCase(requested)) {
            return SceneInteropBackend.NOOP;
        }
        return ("auto".equalsIgnoreCase(requested) || "gl".equalsIgnoreCase(requested))
                && Blaze3dBackends.isOpenGl(device)
                ? GlInteropBackend.INSTANCE : SceneInteropBackend.NOOP;
    }
}
