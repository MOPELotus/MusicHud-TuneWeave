package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.ColorSpaces;
import icyllis.arc3d.core.RefCounted;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.engine.ISurface;
import icyllis.arc3d.engine.ImageProxy;
import icyllis.arc3d.engine.ImageProxyView;
import icyllis.arc3d.granite.GraniteImage;
import icyllis.arc3d.vulkan.VulkanBackendImage;
import icyllis.arc3d.vulkan.VulkanDevice;
import icyllis.arc3d.vulkan.VulkanImageDesc;
import icyllis.arc3d.vulkan.VulkanImageMutableState;
import icyllis.modernui.core.Core;
import icyllis.modernui.mc.VulkanModIntegration;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.render.gpu.SceneGpuTexture;
import indi.mopelotus.musichud.client.ui.render.gpu.legacy.LegacyTextureIdRef;
import indi.mopelotus.musichud.client.ui.render.interop.InteropCapabilities;
import indi.mopelotus.musichud.client.ui.render.interop.InteropSource;
import indi.mopelotus.musichud.client.ui.render.interop.InteropTarget;
import indi.mopelotus.musichud.client.ui.render.interop.InteropUsage;
import indi.mopelotus.musichud.client.ui.render.interop.SceneInteropBackend;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.vulkan.VK10;

/** Bridges VulkanMod's texture handles and arc3d's Vulkan images. */
@SuppressWarnings("UnstableApiUsage")
final class VulkanInteropBackend implements SceneInteropBackend {
    static final VulkanInteropBackend INSTANCE = new VulkanInteropBackend();

    private VulkanInteropBackend() {
    }

    @Override
    public InteropCapabilities capabilities() {
        return InteropCapabilities.FULL;
    }

    /** Splitting the UI recording breaks VulkanMod's layer submission, so resolve the blur per frame. */
    @Override
    public boolean supportsMidFrameBlur() {
        return false;
    }

    @Override
    public @Nullable InteropSource importImage(@Nullable icyllis.arc3d.engine.Image image,
                                               InteropUsage usage) {
        if (!(image instanceof icyllis.arc3d.vulkan.VulkanImage vulkan)) {
            if (image != null) {
                image.unref();
            }
            return null;
        }
        VulkanModIntegration.Layer layer = null;
        try {
            // Layer retains its own reference. beginRead prepares it once per sampling pass.
            layer = new VulkanModIntegration.Layer(vulkan);
            var source = new Source(layer, new VulkanTextureRef(layer.getTextureId()),
                    image.getWidth(), image.getHeight());
            layer = null;
            return source;
        } catch (Throwable failure) {
            MusicHud.getLogger(VulkanInteropBackend.class)
                    .warn("While importing an arc3d image into VulkanMod", failure);
            return null;
        } finally {
            try {
                if (layer != null) layer.close();
            } finally {
                image.unref();
            }
        }
    }

    @Override
    public @Nullable InteropTarget exportTexture(@Nullable SceneGpuTexture texture,
                                                 InteropUsage usage) {
        if (!(texture instanceof VulkanModSceneTexture sceneTexture)) {
            return null;
        }
        // Each Arc3D wrapper takes ownership of its input reference.
        RefCounted owned = null;
        try {
            var source = sceneTexture.image();
            var context = Core.requireUiRecordingContext();
            VulkanDevice device = (VulkanDevice) context.getDevice();
            VulkanImageDesc desc = new VulkanImageDesc(
                    0,
                    VK10.VK_IMAGE_TYPE_2D,
                    source.format(),
                    VK10.VK_IMAGE_TILING_OPTIMAL,
                    source.usage(),
                    VK10.VK_SHARING_MODE_EXCLUSIVE,
                    Engine.ImageType.k2D,
                    ColorInfo.CT_RGBA_8888,
                    source.width(), source.height(), 1, source.layers(), source.mipLevels(), 1,
                    ISurface.FLAG_SAMPLED_IMAGE);
            VulkanImageMutableState state = new VulkanImageMutableState(
                    VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_QUEUE_FAMILY_IGNORED);
            VulkanBackendImage backend = new VulkanBackendImage(source.handle(), desc, state, null);
            icyllis.arc3d.vulkan.VulkanImage wrapped =
                    icyllis.arc3d.vulkan.VulkanImage.wrap(device, backend);
            if (wrapped == null) {
                return null;
            }
            owned = wrapped;
            ImageProxy proxy = ImageProxy.wrap(wrapped);
            owned = proxy;
            ImageProxyView view = new ImageProxyView(proxy);
            owned = view;
            GraniteImage granite = new GraniteImage(context, view,
                    ColorInfo.CT_RGBA_8888, ColorInfo.AT_PREMUL, ColorSpaces.SRGB);
            owned = granite;
            Target result = new Target(granite, source.width(), source.height());
            owned = null;
            return result;
        } catch (Throwable failure) {
            MusicHud.getLogger(VulkanInteropBackend.class)
                    .error("While exporting a scene texture to arc3d", failure);
            return null;
        } finally {
            if (owned != null) owned.unref();
        }
    }

    @Override
    public void beginRead(InteropSource source) {
        if (source instanceof Source imported) {
            imported.layer.prepareForSampling();
        }
    }

    private record Source(VulkanModIntegration.Layer layer, VulkanTextureRef texture,
                          int width, int height) implements InteropSource, LegacyTextureIdRef {
        @Override
        public int textureId() {
            return texture.id();
        }

        @Override
        public void close() {
            layer.close();
        }
    }

    private record Target(GraniteImage image, int width, int height) implements InteropTarget {
        @Override
        public icyllis.arc3d.sketch.Image arcImage() {
            return image;
        }

        @Override
        public void close() {
            image.unref();
        }
    }
}
