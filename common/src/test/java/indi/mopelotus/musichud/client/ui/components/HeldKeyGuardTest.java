package indi.mopelotus.musichud.client.ui.components;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the production guard without bootstrapping Minecraft's input registry. */
class HeldKeyGuardTest {
    @TempDir Path fixtures;

    @Test void heldRepeatsAndARepeatQueuedOnReleaseCannotConfirmATwoPressAction() throws Exception {
        try (var input = new Input(fixtures)) {
            var count = new AtomicInteger();
            Object key = input.mapping();
            input.tick(key, 3, false, count);
            input.tick(key, 8, false, count);
            input.tick(key, 1, true, count);
            assertEquals(1, count.get());
            input.tick(key, 1, false, count);
            assertEquals(2, count.get());
        }
    }

    @Test void independentBindingsAndAQuickReleasedPressEachRunOnce() throws Exception {
        try (var input = new Input(fixtures)) {
            var count = new AtomicInteger();
            Object first = input.mapping(), second = input.mapping();
            input.tick(first, 2, false, count);
            input.tick(second, 2, false, count);
            assertEquals(2, count.get());
            input.tick(first, 0, true, count);
            input.tick(first, 1, true, count);
            input.tick(first, 1, true, count);
            assertEquals(4, count.get());
        }
    }

    private static final class Input extends URLClassLoader {
        private static final String KEY = "net.minecraft.client.KeyMapping";
        private static final String GUARD = "indi.mopelotus.musichud.client.utils.HeldKeyGuard";
        private final Class<?> mapping;
        private final Object guard;

        Input(Path directory) throws Exception {
            super(new java.net.URL[]{directory.toUri().toURL()}, HeldKeyGuardTest.class.getClassLoader());
            Path source = directory.resolve("net/minecraft/client/KeyMapping.java");
            Files.createDirectories(source.getParent());
            Files.writeString(source, """
                    package net.minecraft.client;
                    public final class KeyMapping {
                        public int clicks;
                        public boolean consumeClick() {
                            if (clicks == 0) return false;
                            clicks--;
                            return true;
                        }
                    }
                    """);
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                    "-proc:none", "-d", directory.toString(), source.toString()));
            mapping = loadClass(KEY);
            guard = loadClass(GUARD).getConstructor().newInstance();
        }

        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
                if (KEY.equals(name)) type = findClass(name);
                else if (GUARD.equals(name)) {
                    try (var input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                        byte[] bytes = java.util.Objects.requireNonNull(input).readAllBytes();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (java.io.IOException error) {
                        throw new ClassNotFoundException(name, error);
                    }
                } else type = super.loadClass(name, false);
            }
            if (resolve) resolveClass(type);
            return type;
        }

        Object mapping() throws Exception { return mapping.getConstructor().newInstance(); }

        void tick(Object key, int clicks, boolean releasing, AtomicInteger count) throws Exception {
            mapping.getField("clicks").setInt(key, clicks);
            guard.getClass().getMethod("run", mapping, boolean.class, Runnable.class)
                    .invoke(guard, key, releasing, (Runnable) count::incrementAndGet);
            assertEquals(0, mapping.getField("clicks").getInt(key), "all queued repeats must be consumed");
        }
    }
}
