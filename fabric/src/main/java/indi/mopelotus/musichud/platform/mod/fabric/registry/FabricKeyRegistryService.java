package indi.mopelotus.musichud.platform.mod.fabric.registry;

import indi.mopelotus.musichud.client.interfaces.IClientEventService;
import indi.mopelotus.musichud.client.interfaces.IKeyRegistryService;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import indi.mopelotus.musichud.client.utils.HeldKeyGuard;
import net.minecraft.client.KeyMapping;

import java.util.LinkedHashMap;

@SuppressWarnings("unused")
public class FabricKeyRegistryService implements IKeyRegistryService {
    private static volatile FabricKeyRegistryService instance;
    private final LinkedHashMap<KeyMapping, Runnable> bindings = new LinkedHashMap<>();
    private final HeldKeyGuard heldKeyGuard = new HeldKeyGuard();
    private final java.util.function.BiConsumer<KeyMapping, Runnable> consumeBinding =
            (mapping, action) -> heldKeyGuard.run(mapping, !mapping.isDown(), action);

    private FabricKeyRegistryService() {
        IClientEventService.getInstance().registerClientTickPost(() -> {
            bindings.forEach(consumeBinding);
        });
    }

    @Override
    public void register(KeyMapping keyMapping, Runnable action) {
        bindings.put(keyMapping, action);
        KeyBindingHelper.registerKeyBinding(keyMapping);
    }

    public static FabricKeyRegistryService getInstance() {
        if (instance == null) {
            synchronized (FabricKeyRegistryService.class) {
                if (instance == null) {
                    instance = new FabricKeyRegistryService();
                }
            }
        }
        return instance;
    }
}
