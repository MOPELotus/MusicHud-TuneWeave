package indi.mopelotus.musichud.mixin;

import net.minecraft.client.renderer.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.io.File;

/** Reads the game's existing skin cache; never starts a second skin download. */
@Mixin(HttpTexture.class)
public interface HttpTextureAccessor {
    @Accessor("file")
    File music_hud$cacheFile();
}
