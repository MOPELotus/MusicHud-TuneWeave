package indi.mopelotus.musichud.client.ui.components;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.drawable.ImageDrawable;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.util.function.Supplier;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

public class PlayerHeadView extends FrameLayout {
    private static final int HEAD_SIZE = 8;
    private static final int SKIN_FACE_U = 8;
    private static final int SKIN_FACE_V = 8;
    private static final int SKIN_HAT_U = 40;
    private static final int SKIN_HAT_V = 8;
    private static final float FACE_SCALE = 0.87f;
    private static final Logger logger = MusicHud.getLogger(PlayerHeadView.class);
    private final ImageView faceView;
    private final ImageView hatView;
    @Getter
    private Supplier<Identifier> playerSkinSupplier;
    @Setter
    @Getter
    private Identifier skin;
    private Identifier lastRenderedSkin;
    private Image faceImage;
    private Image hatImage;
    private Runnable onAvatarStateChanged;
    private long bindingGeneration;

    public void setOnAvatarStateChangedListener(Runnable listener) {
        onAvatarStateChanged = listener;
    }

    public boolean isAvatarReady() {
        return faceImage != null;
    }

    private final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
//        if (RenderSystem.isOnRenderThread()) {
        updateHeadImage();
//        } else {
//            Minecraft.getInstance().submit(this::updateHeadImage);
//        }
        return true;
    };

    public PlayerHeadView(Context context) {
        super(context);
        faceView = new ImageView(context);
        faceView.setScaleType(ImageView.ScaleType.FIT_XY);
        hatView = new ImageView(context);
        hatView.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(faceView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        addView(hatView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int w = right - left;
        int h = bottom - top;
        if (w > 0 && h > 0) {
            faceView.setPivotX(w / 2f);
            faceView.setPivotY(h / 2f);
            faceView.setScaleX(FACE_SCALE);
            faceView.setScaleY(FACE_SCALE);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        bindingGeneration++;
        lastRenderedSkin = null;
        getViewTreeObserver().addOnPreDrawListener(preDrawListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        bindingGeneration++;
        super.onDetachedFromWindow();
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
        clearImages();
        lastRenderedSkin = null;
    }

    public void setPlayerSkinSupplier(@Nullable Supplier<Identifier> playerSkinSupplier) {
        boolean changed = playerSkinSupplier == null || this.playerSkinSupplier != playerSkinSupplier;
        long generation = ++bindingGeneration;
        this.playerSkinSupplier = playerSkinSupplier;
        if (changed) {
            skin = null;
            clearImages();
        }
        if (generation == bindingGeneration) updateHeadImage();
    }

    private void updateHeadImage() {
        if (ClientGraphicsResources.RENDER.isStopped()) return;
        long generation = bindingGeneration;
        Supplier<Identifier> supplier = playerSkinSupplier;
        Identifier resolved = supplier == null ? null : supplier.get();
        // A supplier may synchronously trigger a clear/rebind while resolving.
        if (generation != bindingGeneration || supplier != playerSkinSupplier) return;
        if (supplier == null || resolved != null) skin = resolved;
        if (skin == null) {
            clearImages();
            return;
        }
        if (skin.equals(lastRenderedSkin)) return;
        Identifier requestedSkin = skin;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;

        NativeImage skinImage = null;
        boolean readFromStream = false;
        try {
            SkinImageResult skinImageResult;
            if (RenderSystem.isOnRenderThread()) {
                skinImageResult = loadSkinImage(requestedSkin);
            } else {
                skinImageResult = ClientGraphicsResources.RENDER.submit(minecraft::execute,
                        () -> loadSkinImage(requestedSkin)).get();
            }
            skinImage = skinImageResult.skinImage;
            readFromStream = skinImageResult.readFromStream;
            if (skinImage == null || generation != bindingGeneration || !requestedSkin.equals(skin)) return;

            try (NativeImage faceNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false);
                 NativeImage hatNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false)) {
                skinImage.copyRect(faceNat, SKIN_FACE_U, SKIN_FACE_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);
                skinImage.copyRect(hatNat, SKIN_HAT_U, SKIN_HAT_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);

                Image nextFace = null;
                Image nextHat = null;
                try (Bitmap faceBitmap = ImageUtils.convertNativeImageToBitmap(faceNat);
                     Bitmap hatBitmap = ImageUtils.convertNativeImageToBitmap(hatNat)) {
                    nextFace = ClientGraphicsResources.createImage(faceBitmap);
                    nextHat = ClientGraphicsResources.createImage(hatBitmap);
                    if (nextFace == null || nextHat == null || generation != bindingGeneration
                            || !requestedSkin.equals(skin) || ClientGraphicsResources.RENDER.isStopped()) return;
                    var resources = getContext().getResources();
                    var faceDrawable = new ImageDrawable(resources, nextFace);
                    var hatDrawable = new ImageDrawable(resources, nextHat);
                    faceDrawable.setFilter(false);
                    hatDrawable.setFilter(false);
                    Image previousFace = faceImage;
                    Image previousHat = hatImage;
                    faceView.setImageDrawable(faceDrawable);
                    hatView.setImageDrawable(hatDrawable);
                    faceImage = nextFace;
                    hatImage = nextHat;
                    nextFace = nextHat = null;
                    lastRenderedSkin = requestedSkin;
                    ClientGraphicsResources.releaseImage(previousFace);
                    ClientGraphicsResources.releaseImage(previousHat);
                    if (onAvatarStateChanged != null) onAvatarStateChanged.run();
                } finally {
                    ClientGraphicsResources.releaseImage(nextFace);
                    ClientGraphicsResources.releaseImage(nextHat);
                }
            } catch (Exception e) {
                if (!ClientGraphicsResources.RENDER.isStopped()) logger.warn(e);
            }
        } catch (Exception e) {
            if (!ClientGraphicsResources.RENDER.isStopped()) logger.warn(e);
        } finally {
            if (readFromStream && skinImage != null) {
                skinImage.close();
            }
        }
    }

    private void clearImages() {
        Image previousFace = faceImage;
        Image previousHat = hatImage;
        boolean wasReady = previousFace != null;
        faceImage = hatImage = null;
        lastRenderedSkin = null;
        faceView.setImageDrawable(null);
        hatView.setImageDrawable(null);
        ClientGraphicsResources.releaseImage(previousFace);
        ClientGraphicsResources.releaseImage(previousHat);
        if (wasReady && onAvatarStateChanged != null) onAvatarStateChanged.run();
    }

    private @NotNull PlayerHeadView.SkinImageResult loadSkinImage(Identifier requestedSkin) {
        NativeImage skinImage = null;
        Minecraft minecraft = Minecraft.getInstance();
        boolean readFromStream = false;
        try {
            var resource = minecraft.getResourceManager().getResource(requestedSkin).orElse(null);
            if (resource != null) {
                try (InputStream stream = resource.open()) {
                    skinImage = NativeImage.read(stream);
                    readFromStream = true;
                }
            } else {
                // 26.4 GPU texture handles no longer own CPU pixels. Read Minecraft's existing
                // downloaded skin cache, preserving its configured asset directory and ownership.
                var path = indi.mopelotus.musichud.client.utils.image.SkinCachePixels.path(
                        minecraft.getSkinManager(), requestedSkin);
                if (path != null && java.nio.file.Files.isRegularFile(path)) {
                    try (InputStream stream = java.nio.file.Files.newInputStream(path)) {
                        skinImage = NativeImage.read(stream);
                        readFromStream = true;
                    }
                }
            }
        } catch (Exception error) {
            logger.debug("Failed to read player skin pixels {}", requestedSkin, error);
        }
        return new SkinImageResult(skinImage, readFromStream);
    }

    private record SkinImageResult(NativeImage skinImage, boolean readFromStream) {
    }
}
