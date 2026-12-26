package indi.mopelotus.musichud.neoforge;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.Event;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HudRenderEventsTest {
    @Test void switchesBetweenPreAndOnlyTheCameraOverlayOnTheInstalledLoader() throws Exception {
        var bus = BusBuilder.builder().build();
        var onTop = new AtomicBoolean();
        List<String> draws = new ArrayList<>();
        HudRenderEvents.register(bus, onTop::get, graphics -> draws.add("before"), graphics -> draws.add("camera"));

        String api = "26.4".equals(System.getProperty("musichud.test.minecraftVersion")) ? "Gui" : "Hud";
        String event = "net.neoforged.neoforge.client.event.Render" + api;
        var pre = Class.forName(event + "Event$Pre").getConstructor(GuiGraphicsExtractor.class);
        var layer = Class.forName("net.neoforged.neoforge.client.gui." + api + "Layer");
        var post = Class.forName(event + "LayerEvent$Post")
                .getConstructor(GuiGraphicsExtractor.class, Identifier.class, layer);
        for (boolean top : List.of(false, true)) {
            onTop.set(top);
            bus.post((Event) pre.newInstance((Object) null));
            bus.post((Event) post.newInstance(null, Identifier.withDefaultNamespace("hotbar"), null));
            bus.post((Event) post.newInstance(null, Identifier.withDefaultNamespace("camera_overlays"), null));
            assertEquals(top ? List.of("camera") : List.of("before"), draws);
            draws.clear();
        }
    }
}
