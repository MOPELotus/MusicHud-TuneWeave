package indi.mopelotus.musichud.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import indi.mopelotus.musichud.client.utils.image.PlayerHeadPixels;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(SkinTextureDownloader.class)
public abstract class SkinTextureDownloaderMixin {
    @Unique private final PlayerHeadPixels musichud_tuneweave$heads = new PlayerHeadPixels();

    // Vanilla has normalized legacy layouts here and closes the image in the queued upload.
    @Inject(method = "registerTextureInManager", at = @At("HEAD"))
    private void musichud_tuneweave$captureHead(ClientAsset.Texture texture, NativeImage contents,
                                                CallbackInfoReturnable<CompletableFuture<ClientAsset.Texture>> cir) {
        musichud_tuneweave$heads.capture(texture.texturePath(), contents);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void musichud_tuneweave$releaseHeads(CallbackInfo ci) {
        musichud_tuneweave$heads.close();
    }
}
