
package indi.mopelotus.musichud.mixin;

import indi.mopelotus.musichud.client.ui.hud.scene.HudScene;
import indi.mopelotus.musichud.client.ui.render.RenderRuntime;
import indi.mopelotus.musichud.client.ui.render.VanillaSceneGraphics;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
public class ScreenMixin {
    @Inject(method = "extractRenderState",
            at = @At("RETURN"))
    private void musichud_tuneweave$onRender(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float deltaTick, CallbackInfo ci) {
        //noinspection ConstantValue (incorrect warning)
        if (((Object) this instanceof ServerReconfigScreen) || ((Object) this instanceof LevelLoadingScreen)) {
            guiGraphics.nextStratum();
            RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(guiGraphics), HudScene.getInstance());
        }
    }
}
