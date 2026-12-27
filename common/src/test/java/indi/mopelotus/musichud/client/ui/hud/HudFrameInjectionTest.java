package indi.mopelotus.musichud.client.ui.hud;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Reads the actual Minecraft dependency without booting Minecraft or an OpenGL context. */
class HudFrameInjectionTest {
    private static final String UI = "indi/mopelotus/musichud/client/ui/";

    @Test
    void modernUiFrameIsSubmittedOnceAfterTheBackground() throws IOException {
        for (String name : List.of("HudConfigScreen", "MusicHudScreen")) {
            ClassNode screen = readClass(UI + "screen/" + name);
            var drains = screen.methods.stream().flatMap(method -> calls(method).stream())
                    .filter(call -> call.owner.equals("icyllis/modernui/mc/UIManager") && call.name.equals("render"))
                    .toList();
            assertEquals(1, drains.size(), name);
            var render = calls(method(screen, "render"));
            assertTrue(index(render, screen.name, "renderBackground") < render.indexOf(drains.getFirst()));
        }
    }

    @Test
    void legacyPreviewFlushesDimBeforeHudAndCapturesTheResult() throws IOException {
        var editor = readClass(UI + "screen/HudConfigScreen");
        var preview = calls(method(editor, "renderEditorPreview"));
        int flush = index(preview, UI + "render/gpu/legacy/LegacyGuiTextures", "flush");
        assertTrue(index(preview, "net/minecraft/client/gui/GuiGraphics", "fill") < flush);
        assertTrue(flush < index(preview, UI + "render/RenderRuntime", "renderFrame"));
        var background = calls(method(editor, "renderBackground"));
        assertTrue(index(background, editor.name, "renderEditorPreview")
                < index(background, editor.name, "captureBackground"));
    }

    @Test
    void desktopPassUsesTheSameContextAsStyleUniformsEvenWhenTheGameIsMinimized() throws IOException {
        var scene = readClass(UI + "hud/scene/HudScene");
        assertFalse(scene.methods.stream().flatMap(method -> calls(method).stream()).anyMatch(call ->
                call.owner.equals(UI + "render/SceneRenderContextImpl") && call.name.equals("<init>")));
        var desktop = calls(method(scene, "renderDesktopFrame"));
        assertTrue(index(desktop, scene.name, "updateFrameState")
                < index(desktop, UI + "hud/presentation/HudPresentationModel", "getHudAlpha"));
        index(desktop, UI + "render/RenderRuntime", "renderFrame");
    }

    @Test
    void fluidHudSuppliesItsTransformBeforeSubmittingToEitherRenderer() throws IOException {
        var renderer = readClass(UI + "hud/renderer/BackgroundRenderer");
        var draw = calls(method(renderer, "buildFluidBackground"));
        assertTrue(index(draw, UI + "render/SceneElementRenderState$HudTransform", "<init>")
                < index(draw, UI + "render/SceneRenderContext", "submit"));
    }

    private static MethodNode method(ClassNode owner, String name) {
        return owner.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static int index(List<MethodInsnNode> calls, String owner, String name) {
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            if (call.owner.equals(owner) && call.name.equals(name)) return i;
        }
        return fail("Missing call to " + owner + "." + name);
    }

    @Test
    void shaderReloadAndShutdownHooksMatchActualMinecraftLifecycleMethods() throws IOException {
        ClassNode mixin = readClass("indi/mopelotus/musichud/mixin/HudShaderLifecycleMixin");
        ClassNode renderer = readClass("net/minecraft/client/renderer/GameRenderer");
        for (MethodNode handler : mixin.methods) {
            if (!handler.name.startsWith("musichud_tuneweave$")) continue;
            AnnotationNode inject = annotation(handler.visibleAnnotations, handler.invisibleAnnotations,
                    "Lorg/spongepowered/asm/mixin/injection/Inject;");
            String name = (String) ((List<?>) value(inject, "method")).getFirst();
            List<MethodNode> targets = renderer.methods.stream().filter(method -> method.name.equals(name)).toList();
            assertEquals(1, targets.size());
            var expected = new ArrayList<>(Arrays.asList(Type.getArgumentTypes(targets.getFirst().desc)));
            expected.add(Type.getObjectType("org/spongepowered/asm/mixin/injection/callback/CallbackInfo"));
            assertEquals(expected, Arrays.asList(Type.getArgumentTypes(handler.desc)));
            assertEquals("HEAD", value((AnnotationNode) ((List<?>) value(inject, "at")).getFirst(), "value"));
            assertTrue(calls(handler).stream().anyMatch(call -> call.owner.endsWith("/HudShaderManager")
                    && call.name.equals("invalidate")));
        }
    }

    private static ClassNode readClass(String internalName) throws IOException {
        try (var input = HudFrameInjectionTest.class.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(input, "Missing actual class: " + internalName);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private static AnnotationNode annotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String descriptor) {
        return Stream.of(visible, invisible).filter(list -> list != null).flatMap(List::stream)
                .filter(annotation -> annotation.desc.equals(descriptor)).findFirst().orElseThrow();
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        throw new AssertionError("Missing annotation value: " + key);
    }

    private static Stream<AbstractInsnNode> instructions(MethodNode method) {
        return Arrays.stream(method.instructions.toArray());
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return instructions(method).filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).toList();
    }
}
