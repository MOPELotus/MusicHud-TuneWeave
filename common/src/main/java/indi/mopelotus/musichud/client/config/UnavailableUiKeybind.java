package indi.mopelotus.musichud.client.config;

import com.mojang.blaze3d.platform.InputConstants;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.interfaces.IKeyRegistryService;
import indi.mopelotus.musichud.client.ui.screen.ModernUiRequiredScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** The only client service started without a compatible UI; deliberately no ModernUI references. */
public final class UnavailableUiKeybind {
    private UnavailableUiKeybind() {}

    public static void register() {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MusicHud.MOD_ID, MusicHud.MOD_ID));
        var mapping = new KeyMapping(MusicHud.MOD_ID + ".open_main", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_M, category);
        IKeyRegistryService.getInstance().register(mapping, () -> {
            var minecraft = Minecraft.getInstance();
            minecraft.gui.setScreen(new ModernUiRequiredScreen(minecraft.gui.screen()));
        });
    }
}
