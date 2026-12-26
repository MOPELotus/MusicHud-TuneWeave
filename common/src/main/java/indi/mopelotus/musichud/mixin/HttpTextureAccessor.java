package indi.mopelotus.musichud.mixin;

import net.minecraft.client.renderer.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.io.File;

/** Reads the game's skin cache first and exposes the upstream asynchronous URL fallback. */
@Mixin(HttpTexture.class)
public interface HttpTextureAccessor {
    @Accessor("file")
    File music_hud$cacheFile();

    @Accessor("urlString")
    String music_hud$url();
}
