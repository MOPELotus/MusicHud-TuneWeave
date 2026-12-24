package indi.mopelotus.musichud.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import java.util.List;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Validate mandatory accessors against the actual game, including staticness and field type. */
class RenderBackendAccessorTest {
    @Test void companionBackendAccessorsMatchMinecraftFields() throws Exception {
        for (String name : List.of("GlDeviceCompanionAccessor", "GlGlobalStateCompanionAccessor",
                "FrontendGpuDeviceCompanionAccessor", "GuiRendererDrawAccessor")) {
            ClassNode mixin = read("indi/mopelotus/musichud/mixin/" + name);
            AnnotationNode target = annotations(mixin.visibleAnnotations, mixin.invisibleAnnotations)
                    .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
            Object owner = target.values.contains("targets")
                    ? ((List<?>) value(target, "targets")).getFirst()
                    : ((List<?>) value(target, "value")).getFirst();
            ClassNode game = read(owner instanceof Type type ? type.getInternalName() : owner.toString().replace('.', '/'));
            for (var method : mixin.methods) {
                var accessor = annotations(method.visibleAnnotations, method.invisibleAnnotations)
                        .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;")).findFirst();
                if (accessor.isEmpty()) continue;
                String fieldName = value(accessor.get(), "value").toString();
                var field = game.fields.stream().filter(f -> f.name.equals(fieldName)).findFirst()
                        .orElseThrow(() -> new AssertionError(name + " targets removed field " + fieldName));
                assertEquals(field.access & Opcodes.ACC_STATIC, method.access & Opcodes.ACC_STATIC, name + "." + fieldName);
                Type[] args = Type.getArgumentTypes(method.desc);
                assertEquals(Type.getType(field.desc), args.length == 0 ? Type.getReturnType(method.desc) : args[0]);
            }
        }
    }
    private static Stream<AnnotationNode> annotations(List<AnnotationNode> a, List<AnnotationNode> b) {
        return Stream.of(a, b).filter(x -> x != null).flatMap(List::stream);
    }
    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2)
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        throw new AssertionError("Missing annotation key " + key);
    }
    private static ClassNode read(String path) throws Exception {
        try (var input = RenderBackendAccessorTest.class.getResourceAsStream("/" + path + ".class")) {
            assertNotNull(input, path);
            var node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }
}
