package indi.mopelotus.musichud.neoforge;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** NeoForge renamed Gui to Hud in 26.4.1. The same distribution runs on both event APIs. */
final class HudRenderEvents {
    private static final String EVENTS = "net.neoforged.neoforge.client.event.Render";
    private static final Identifier CAMERA_OVERLAYS = Identifier.withDefaultNamespace("camera_overlays");

    private HudRenderEvents() {}

    static void register(IEventBus bus, BooleanSupplier onTop, Consumer<GuiGraphicsExtractor> before,
                         Consumer<GuiGraphicsExtractor> afterCamera) {
        try {
            var pre = eventType("Event$Pre");
            var post = eventType("LayerEvent$Post");
            var preGraphics = getter(pre, "getGuiGraphics", GuiGraphicsExtractor.class);
            var layerGraphics = getter(post, "getGuiGraphics", GuiGraphicsExtractor.class);
            var layerName = getter(post, "getName", Identifier.class);

            bus.addListener(pre, event -> {
                if (!onTop.getAsBoolean()) before.accept(preGraphics.apply(event));
            });
            bus.addListener(post, event -> {
                if (onTop.getAsBoolean() && CAMERA_OVERLAYS.equals(layerName.apply(event))) {
                    afterCamera.accept(layerGraphics.apply(event));
                }
            });
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalStateException("Unsupported NeoForge HUD event API", incompatible);
        }
    }

    private static Class<? extends Event> eventType(String suffix) throws ClassNotFoundException {
        try {
            return Class.forName(EVENTS + "Hud" + suffix).asSubclass(Event.class);
        } catch (ClassNotFoundException olderVersion) {
            return Class.forName(EVENTS + "Gui" + suffix).asSubclass(Event.class);
        }
    }

    // Resolve and type-check each accessor once, before installing either listener.
    private static <T> Function<Event, T> getter(Class<? extends Event> eventType, String name, Class<T> type)
            throws ReflectiveOperationException {
        var handle = MethodHandles.publicLookup().findVirtual(eventType, name, MethodType.methodType(type))
                .asType(MethodType.methodType(Object.class, Event.class));
        return event -> {
            try {
                return type.cast((Object) handle.invokeExact(event));
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Throwable failure) {
                throw new IllegalStateException("Cannot read " + eventType.getName() + "." + name, failure);
            }
        };
    }
}
