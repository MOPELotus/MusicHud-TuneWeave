package indi.mopelotus.musichud.mixin;

import indi.mopelotus.musichud.client.ui.ModernUiSupport;
import indi.mopelotus.musichud.client.ui.screen.ModernUiRequiredScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Once-per-start vanilla warning, ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0). */
@Mixin(TitleScreen.class)
public class ModernUiGuardMixin {
    @Unique private static boolean musichud_tuneweave$warned;

    @Inject(method = "init", at = @At("RETURN"))
    private void musichud_tuneweave$warnIfUnsupported(CallbackInfo ci) {
        if (ModernUiSupport.available() || musichud_tuneweave$warned) return;
        musichud_tuneweave$warned = true;
        TitleScreen self = (TitleScreen) (Object) this;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.gui.screen() == self)
                minecraft.gui.setScreen(new ModernUiRequiredScreen(new TitleScreen()));
        });
    }
}
