package indi.mopelotus.musichud.client.ui.screen;

import indi.mopelotus.musichud.client.ui.ModernUiSupport;
import com.mojang.blaze3d.Blaze3D;
import java.net.URI;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Vanilla-only fallback ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0). No ModernUI linkage. */
public class ModernUiRequiredScreen extends Screen {
    private static final Component TITLE = Component.translatable("musichud_tuneweave.modernuiRequired.title");
    private static final Component MESSAGE = Component.translatable("musichud_tuneweave.modernuiRequired.message");
    private static final Component DOWNLOAD = Component.translatable("musichud_tuneweave.modernuiRequired.download");
    private final @Nullable Screen parent;

    public ModernUiRequiredScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(DOWNLOAD, button -> Blaze3D.openUri(URI.create(ModernUiSupport.DOWNLOAD_URL)))
                .bounds(width / 2 - 100, height / 2 + 28, 200, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
                .bounds(width / 2 - 100, height / 2 + 54, 200, 20).build());
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int centerX = width / 2;
        int top = height / 2 - 52;
        graphics.centeredText(font, TITLE, centerX, top, 0xFFFFFFFF);
        graphics.centeredText(font, MESSAGE, centerX, top + 22, 0xFFB0B0B0);
        graphics.centeredText(font, Component.literal(ModernUiSupport.DOWNLOAD_URL),
                centerX, top + 42, 0xFF6EA8FF);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
