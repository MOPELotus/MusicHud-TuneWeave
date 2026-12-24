package indi.mopelotus.musichud.client.utils;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.ResourceLocation;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HeldKeyGuardTest {
    @Test void heldRepeatsAndQueuedReleaseClickCannotConfirmTwiceButANewPressCan() {
        var category = KeyMapping.Category.register(ResourceLocation.fromNamespaceAndPath("musichud_tuneweave", "held_guard_test"));
        var mapping = new KeyMapping("test.held_guard", InputConstants.Type.KEYSYM, InputConstants.KEY_M, category);
        var key = InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_M);
        var count = new AtomicInteger();
        var guard = new HeldKeyGuard();
        mapping.setDown(true);
        KeyMapping.click(key);
        guard.run(mapping, false, count::incrementAndGet);
        KeyMapping.click(key);
        KeyMapping.click(key);
        guard.run(mapping, false, count::incrementAndGet);
        assertEquals(1, count.get());
        mapping.setDown(false);
        KeyMapping.click(key);
        guard.run(mapping, true, count::incrementAndGet);
        assertEquals(1, count.get(), "The queued repeat must be drained before resetting the held marker");
        mapping.setDown(true);
        KeyMapping.click(key);
        guard.run(mapping, false, count::incrementAndGet);
        assertEquals(2, count.get());
        mapping.setDown(false);
        guard.run(mapping, true, count::incrementAndGet);
    }
}
