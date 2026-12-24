package indi.mopelotus.musichud.platform.mod.neoforge.registry;

import indi.mopelotus.musichud.client.interfaces.IClientEventService;
import indi.mopelotus.musichud.client.interfaces.IKeyRegistryService;
import indi.mopelotus.musichud.client.utils.HeldKeyGuard;
import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

import java.util.LinkedHashMap;

@SuppressWarnings("unused")
public class NeoForgeKeyRegistryService implements IKeyRegistryService {
    private static volatile NeoForgeKeyRegistryService instance;
    private final LinkedHashMap<KeyMapping, Runnable> bindings = new LinkedHashMap<>();
    private final HeldKeyGuard heldKeyGuard = new HeldKeyGuard();
    private final java.util.function.BiConsumer<KeyMapping, Runnable> consumeBinding =
            (mapping, action) -> heldKeyGuard.run(mapping, !mapping.isDown(), action);

    private NeoForgeKeyRegistryService() {
        IClientEventService.getInstance().registerClientTickPost(() -> {
            bindings.forEach(consumeBinding);
        });
    }

    @Override
    public void register(KeyMapping keyMapping, Runnable action) {
        bindings.put(keyMapping, action);
    }

    @SubscribeEvent
    public void registerBindings(RegisterKeyMappingsEvent event) {
        bindings.keySet().forEach(event::register);
    }

    public static NeoForgeKeyRegistryService getInstance() {
        if (instance == null) {
            synchronized (NeoForgeKeyRegistryService.class) {
                if (instance == null) {
                    instance = new NeoForgeKeyRegistryService();
                }
            }
        }
        return instance;
    }
}
