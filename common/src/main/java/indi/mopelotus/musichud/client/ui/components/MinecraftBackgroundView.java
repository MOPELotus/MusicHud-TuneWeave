package indi.mopelotus.musichud.client.ui.components;

import icyllis.arc3d.core.Rect2f;
import icyllis.arc3d.core.SamplingOptions;
import icyllis.arc3d.sketch.Image;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.pipeline.ArcCanvas;
import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.ui.render.gpu.MinecraftBackgroundTexture;
import indi.mopelotus.musichud.client.ui.render.gpu.PublishedSceneTexture;
import indi.mopelotus.musichud.client.ui.render.background.GuiBackground;
import indi.mopelotus.musichud.client.utils.image.ImageTextureData;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import net.minecraft.client.Minecraft;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNull;

/**
 * Draws the baked Minecraft background as the bottom-most view of the ModernUI layer.
 */
public final class MinecraftBackgroundView extends View {
    // The bake target is written by a Blaze3D pass; arc3d may see it with the opposite Y origin.
    private static final boolean FLIP_Y = false;

    private final PublishedSceneTexture background;
    private final boolean drawBackground;
    private static volatile MinecraftBackgroundView active;
    private final ArtworkOverrides overrides = new ArtworkOverrides();
    private volatile long generation;
    private String requested;

    public static void refreshOpacity() {
        if (active != null) active.invalidate();
    }

    public static void setArtworkOverride(Object owner, String url) {
        var target = active;
        if (target != null && target.overrides.set(owner, url)) target.refresh();
    }

    public static void clearArtworkOverride(Object owner) {
        var target = active;
        if (target != null && target.overrides.remove(owner)) target.refresh();
    }

    private void refresh() {
        String url = overrides.currentOr(null);
        if (Objects.equals(requested, url)) return;
        requested = url;
        long ticket = ++generation;
        if (url == null || url.isBlank()) {
            Minecraft.getInstance().execute(() -> {
                if (generation == ticket && active == this) GuiBackground.setArtwork(null, false);
            });
            return;
        }
        int edge = indi.mopelotus.musichud.client.ui.render.FluidBackgroundSettings.COVER_TARGET_MAX_LONG_EDGE;
        boolean owned = url.startsWith("data:");
        CompletableFuture<ImageTextureData> future = owned
                ? CompletableFuture.supplyAsync(() -> ImageUtils.loadBase64(url), indi.mopelotus.musichud.MusicHud.EXECUTOR)
                : ImageUtils.downloadSquareScaledAsync(url, edge, edge);
        future.whenComplete((data, error) -> {
            try {
                Minecraft.getInstance().execute(() -> {
                    if (generation != ticket || active != this) {
                        if (owned && data != null) data.close();
                        return;
                    }
                    GuiBackground.setArtwork(error == null ? data : null, owned && error == null);
                    if (error != null && owned && data != null) data.close();
                });
            } catch (RuntimeException rejected) {
                if (owned && data != null) data.close();
            }
        });
    }

    public MinecraftBackgroundView(Context context) {
        this(context, MinecraftBackgroundTexture.background());
    }

    public MinecraftBackgroundView(Context context, PublishedSceneTexture background) {
        this(context, background, true);
    }

    public MinecraftBackgroundView(Context context, PublishedSceneTexture background, boolean drawBackground) {
        super(context);
        this.background = background;
        this.drawBackground = drawBackground;
        setWillNotDraw(false);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        background.registerConsumer();
        if (background == MinecraftBackgroundTexture.background()) {
            active = this;
            refresh();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        generation++;
        requested = null;
        overrides.clear();
        if (active == this) {
            active = null;
            Minecraft.getInstance().execute(() -> {
                if (active == null) GuiBackground.clear();
            });
        }
        background.unregisterConsumer();
        super.onDetachedFromWindow();
    }

    @SuppressWarnings("UnstableApiUsage")
    @Override
    protected void onDraw(@NotNull Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (drawBackground && width > 0 && height > 0 && canvas instanceof ArcCanvas arc) {
            Image image = background.image();
            if (image != null) {
                var nativeCanvas = arc.getCanvas();
                nativeCanvas.save();
                if (FLIP_Y) {
                    nativeCanvas.translate(0, height);
                    nativeCanvas.scale(1, -1);
                }
                nativeCanvas.drawImageRect(image,
                        new Rect2f(0, 0, image.getWidth(), image.getHeight()),
                        new Rect2f(0, 0, width, height),
                        SamplingOptions.LINEAR, null,
                        icyllis.arc3d.sketch.Canvas.SRC_RECT_CONSTRAINT_FAST);
                nativeCanvas.restore();
            }
        }
        // Keep the animated background updating even when the rest of the UI is idle.
        invalidate();
    }
}
