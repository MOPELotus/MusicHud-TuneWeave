package indi.mopelotus.musichud.client.utils.image;

import com.mojang.blaze3d.systems.RenderSystem;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneRetirement;
import icyllis.modernui.core.Core;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.Drawable;
import icyllis.modernui.graphics.drawable.RoundedImageDrawable;
import icyllis.modernui.resources.Resources;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import indi.mopelotus.musichud.client.utils.OwnedResources;
import net.minecraft.client.Minecraft;

/** Only resources created by TuneWeave belong here; Minecraft's texture manager retains its own ownership. */
public final class ClientGraphicsResources {
    public static final OwnedResources RENDER = new OwnedResources(
            error -> MusicHud.LOGGER.warn("Failed to release a TuneWeave render resource", error));
    private static final OwnedResources UI = new OwnedResources(
            error -> MusicHud.LOGGER.warn("Failed to release a TuneWeave UI image", error));

    private static boolean uiLifecycleBound;
    private static volatile Runnable uiShutdown = () -> {};
    private static volatile boolean renderContextUsable = true;

    private ClientGraphicsResources() {}

    public static void registerUiShutdown(Runnable shutdown) {
        uiShutdown = shutdown;
    }

    /** Called only on the ModernUI owner thread; resources remain owned until release or shutdown. */
    public static <T extends AutoCloseable> T createUiResource(java.util.function.Supplier<T> factory) {
        Core.checkUiThread();
        if (!uiLifecycleBound && indi.mopelotus.musichud.client.compat.ModernUiHost.isLumen()) {
            UiResourceLifecycle.bind(icyllis.modernui.mc.UIManager.getInstance().getLifecycle(),
                    ClientGraphicsResources::finishUiShutdown);
            uiLifecycleBound = true;
        }
        return UI.create(factory);
    }

    public static void releaseUiResource(AutoCloseable resource) {
        Core.checkUiThread();
        UI.release(resource);
    }

    public static boolean isUiStopped() { return UI.isStopped(); }

    /** Short allocation by a UI resource already registered here; children retain their owner's lifetime. */
    public static <T> T accessUiResources(java.util.function.Supplier<T> allocation) {
        Core.checkUiThread();
        return UI.access(allocation);
    }

    public static Image createImage(Bitmap bitmap) {
        if (UI.isStopped()) return null;
        if (Core.isOnUiThread()) return createUiResource(() -> Image.createTextureFromBitmap(bitmap));
        if (Core.isOnRenderThread()) throw new IllegalStateException("UI images cannot be created on the render thread");
        // Volume-key notifications can originate on a worker. Queue before acquiring the resource lock.
        return UI.submit(task -> {
            if (!Core.getUiHandlerAsync().post(task)) {
                throw new java.util.concurrent.RejectedExecutionException("UI thread has stopped");
            }
        }, () -> createUiResource(() -> Image.createTextureFromBitmap(bitmap))).join();
    }

    public static RoundedImageDrawable createRoundedDrawable(Resources resources, Image image) {
        return createUiResource(() -> new OwnedRoundedDrawable(resources, image));
    }

    public static icyllis.modernui.graphics.drawable.ImageDrawable createPlainDrawable(Resources resources, Image image) {
        return createUiResource(() -> new OwnedImageDrawable(resources, image));
    }

    private static final class OwnedImageDrawable extends icyllis.modernui.graphics.drawable.ImageDrawable implements AutoCloseable {
        OwnedImageDrawable(Resources resources, Image image) { super(resources, image); }
        @Override public void close() { getPaint().setShader(null); }
    }

    public static void releaseDrawable(Drawable drawable) {
        if (drawable instanceof OwnedRoundedDrawable owned) UI.release(owned);
        else if (drawable instanceof OwnedImageDrawable owned) UI.release(owned);
    }

    // RoundedImageDrawable caches a shader that owns an additional native image reference.
    private static final class OwnedRoundedDrawable extends RoundedImageDrawable implements AutoCloseable {
        OwnedRoundedDrawable(Resources resources, Image image) {
            super(resources, image);
        }

        @Override public void close() {
            getPaint().setShader(null);
        }
    }

    public static void releaseImage(Image image) {
        UI.release(image);
    }

    public static void releaseTexture(AutoCloseable texture) {
        if (!renderContextUsable) return;
        if (RenderSystem.isOnRenderThread()) {
            RENDER.release(texture);
        } else if (!RENDER.isStopped()) {
            // Retain ownership until the queued release runs. Shutdown may reach it first.
            Minecraft.getInstance().execute(() -> RENDER.release(texture));
        }
    }

    /** Minecraft.close HEAD, before its textures, renderer and GPU device are destroyed. */
    public static void beginShutdown() {
        renderContextUsable = indi.mopelotus.musichud.client.companion.CompanionBridge.shutdown();
        UI.stop();
        RENDER.stop();
        HudScene.shutdown();
        ImageUtils.cleanup();
        // Some older ModernUI builds do not invoke UIManager.destroy on every Minecraft exit path.
        uiShutdown.run();
        if (renderContextUsable) {
            RENDER.close();
            SceneRetirement.drainOnShutdown(error ->
                    MusicHud.LOGGER.warn("Failed to retire a TuneWeave scene resource", error));
            MusicHud.LOGGER.info("Released TuneWeave render resources");
        } else {
            MusicHud.LOGGER.warn("Skipped TuneWeave GPU disposal because the render context could not be restored");
        }
    }

    /** UI owner destruction, before the host releases its recording context. */
    public static void finishUiShutdown() {
        UiImageCache.clear();
        UI.close();
        ImageUtils.clearIconCache();
        PlatformIconUtils.clearCache();
        MusicHud.LOGGER.info("Released TuneWeave UI images");
    }
}
