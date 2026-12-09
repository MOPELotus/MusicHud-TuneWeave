package indi.mopelotus.musichud.client.utils.image;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;
import java.util.function.Supplier;

/** Owned CPU pixels and GPU upload; Minecraft 26.4 texture handles no longer retain pixels. */
public final class NativeImageTexture implements TextureHandle, AutoCloseable {
    private final NativeImage pixels;
    private final TextureResources resources;
    private boolean closed;

    public NativeImageTexture(Supplier<String> name, NativeImage pixels) {
        this(name, pixels, com.mojang.blaze3d.systems.RenderSystem.getSamplerCache()
                .getRepeat(com.mojang.renderpearl.api.textures.FilterMode.NEAREST));
    }
    public NativeImageTexture(Supplier<String> name, NativeImage pixels, GpuSampler sampler) {
        this.pixels = pixels;
        this.resources = TextureResources.from2dImage(name, pixels, sampler);
    }
    public void dumpContents(net.minecraft.resources.Identifier id, java.nio.file.Path directory) {
        resources.dumpContents(id, directory);
    }
    public NativeImage getPixels() { return closed ? null : pixels; }
    public GpuTextureView getTextureView() { return resources.textureView(); }
    public GpuSampler getSampler() { return resources.sampler(); }
    @Override public GpuTextureView textureView() { return resources.textureView(); }
    @Override public GpuSampler sampler() { return resources.sampler(); }
    @Override public void close() {
        if (closed) return;
        closed = true;
        try { resources.close(); } finally { pixels.close(); }
    }
}
