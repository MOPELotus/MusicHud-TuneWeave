package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

public class PlayerHeadRenderer implements HudRenderer {
    private static final int SKIN_TEXTURE_SIZE = 64;
    @Getter
    private Layout layout;
    @Getter
    private volatile Supplier<ResourceLocation> playerSkinSupplier;
    // Transition state belongs exclusively to the render thread.
    private final SkinTransition<ResourceLocation> transition = new SkinTransition<>(400_000_000L);

    public void setPlayerSkinSupplier(@Nullable Supplier<ResourceLocation> playerSkinSupplier) {
        this.playerSkinSupplier = playerSkinSupplier;
    }

    private List<SkinTransition.Layer<ResourceLocation>> layers = List.of();

    public boolean isVisible() { return !layers.isEmpty(); }

    public void configure(Layout layout) {
        this.layout = layout;
    }

    public void update() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            layers = List.of();
            return;
        }
        ResourceLocation skin = null;
        Supplier<ResourceLocation> supplier = playerSkinSupplier;
        if (supplier != null) {
            try {
                skin = supplier.get();
            } catch (Exception ignored) {
                // A stale player lookup must not abort extraction of the HUD frame.
            }
        }
        layers = transition.sample(skin, System.nanoTime());
    }

    @Override
    public void render(HudRenderContext context) {
        if (layout == null || layers.isEmpty() || layout.getWidth() < 1 || layout.getHeight() < 1) return;

        Layout.AbsolutePosition absolutePosition = layout.calcAbsolutePosition(context);
        float styleAlpha = layout.getEffectiveAlpha();
        float scale = Math.max(1f, (float) Minecraft.getInstance().getWindow().getGuiScale());
        HeadBox box = HeadBox.snap(absolutePosition.x(), absolutePosition.y(),
                layout.getWidth(), layout.getHeight(), scale);
        layout.pushClip(context);
        try {
            for (var layer : layers) {
                renderHead(context.getGraphics(), layer.skin(), box, layer.alpha() * styleAlpha);
            }
        } finally {
            layout.popClip(context);
        }
    }

    private static void renderHead(GuiGraphics gr, ResourceLocation skin,
                                   HeadBox box, float alpha) {
        if (alpha <= 0.003) {
            return;
        }
        float x = box.x(), y = box.y();
        float side = box.side();
        float inset = (side - side * HeadBox.FACE_SCALE) / 2;
        float scale = side * HeadBox.FACE_SCALE / 8f;
        gr.nextStratum();

        int alphaColor = ARGB.color(Math.min(alpha, 1), 0xFFFFFF);
        // Each layer restores the caller's pose even if a texture has just been invalidated.
        gr.pose().pushMatrix();
        try {
            gr.pose().translate(x + inset, y + inset);
            gr.pose().scale(scale);
            gr.blit(RenderPipelines.GUI_TEXTURED, skin,
                    0, 0, 8, 8, 8, 8, 8, 8, SKIN_TEXTURE_SIZE, SKIN_TEXTURE_SIZE, alphaColor);
        } finally {
            gr.pose().popMatrix();
        }

        gr.pose().pushMatrix();
        try {
            gr.pose().translate(x, y);
            gr.pose().scale(side / 8f);
            gr.blit(RenderPipelines.GUI_TEXTURED, skin,
                    0, 0, 40, 8, 8, 8, 8, 8, SKIN_TEXTURE_SIZE, SKIN_TEXTURE_SIZE, alphaColor);
        } finally {
            gr.pose().popMatrix();
        }
    }
}
