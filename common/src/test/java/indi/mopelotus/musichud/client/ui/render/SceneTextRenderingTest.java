package indi.mopelotus.musichud.client.ui.render;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Real Scene renderers and transforms; only Minecraft/font/device dependencies are CPU fixtures. */
class SceneTextRenderingTest {
    private static final String ROOT = "indi.mopelotus.musichud.";
    private static final String RENDER = ROOT + "client.ui.render.";
    private static final String HUD = ROOT + "client.ui.hud.renderer.";
    @TempDir static Path fixtures;

    @BeforeAll static void prepare() throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("net.minecraft.client.gui.Font", "public class Font { public final int lineHeight=9; public int width(String s) { return s.length()*10; } }");
        sources.put("net.minecraft.client.Minecraft", """
                public class Minecraft {
                    private static final Minecraft INSTANCE=new Minecraft();
                    public final net.minecraft.client.gui.Font font=new net.minecraft.client.gui.Font();
                    public static Minecraft getInstance() { return INSTANCE; }
                    public <T> java.util.concurrent.CompletableFuture<T> submit(java.util.concurrent.Callable<T> task) {
                        try { return java.util.concurrent.CompletableFuture.completedFuture(task.call()); }
                        catch (Exception e) { return java.util.concurrent.CompletableFuture.failedFuture(e); }
                    }
                }
                """);
        sources.put("icyllis.modernui.mc.FontResourceManager", "public class FontResourceManager { public static FontResourceManager getInstance() { return icyllis.modernui.mc.text.TextLayoutEngine.getInstance(); } }");
        sources.put("icyllis.modernui.mc.text.TextLayoutEngine", """
                public class TextLayoutEngine extends icyllis.modernui.mc.FontResourceManager {
                    public static TextLayoutEngine getInstance() { return new TextLayoutEngine(); }
                    public ModernStringSplitter getStringSplitter() { return new ModernStringSplitter(); }
                }
                """);
        sources.put("icyllis.modernui.mc.text.ModernStringSplitter", """
                public class ModernStringSplitter {
                    public float stringWidth(String s) { return s.codePointCount(0, s.length())*10f; }
                    public float measureText(String s) { return stringWidth(s); }
                    public int indexByWidth(String s, float w, net.minecraft.network.chat.Style style) { return Math.min(s.length(), (int)(w/10)); }
                }
                """);
        sources.put("net.minecraft.network.chat.Style", "public class Style { public static final Style EMPTY=new Style(); }");
        sources.put(ROOT + "MusicHud", "public class MusicHud { public static org.apache.logging.log4j.Logger getLogger(Class<?> c) { return org.apache.logging.log4j.LogManager.getLogger(c); } }");
        sources.put(ROOT + "interfaces.ClientConfig", "public interface ClientConfig { static ClientConfig getInstance() { return new ClientConfig() {}; } default boolean getShowTranslatedCnLyrics() { return true; } }");
        sources.put(ROOT + "client.audio.NowPlayingInfo", "public class NowPlayingInfo { public static NowPlayingInfo getInstance() { return new NowPlayingInfo(); } public java.time.Duration getPlayedDuration() { return java.time.Duration.ofMillis(500); } }");
        sources.put(ROOT + "client.ui.dto.LyricLine", """
                public class LyricLine {
                    public boolean isWordByWord() { return false; }
                    public java.time.Duration getDuration() { return java.time.Duration.ofSeconds(1); }
                    public void parsePhrases() {}
                    public java.util.List<Phrase> getPhrases() { return java.util.List.of(); }
                    public java.time.Duration getStartTime() { return java.time.Duration.ZERO; }
                    public record Phrase(int endOffset, java.time.Duration endTime) {}
                }
                """);
        sources.put("fixtures.CpuScene", """
                import indi.mopelotus.musichud.client.ui.render.*;
                import java.util.*;
                import java.lang.reflect.Proxy;
                import org.joml.*;
                import com.mojang.blaze3d.vertex.PoseStack;
                public class CpuScene {
                    public final PoseStack pose=new PoseStack();
                    public final List<String> texts=new ArrayList<>();
                    public final List<Object> fades=new ArrayList<>();
                    public int clips=1, failAt, draws;
                    public final RuntimeException failure=new RuntimeException("draw failure");
                    public final SceneRenderContext context=(SceneRenderContext)Proxy.newProxyInstance(
                        getClass().getClassLoader(), new Class<?>[]{SceneRenderContext.class}, (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "guiWidth": return 200;
                                case "guiHeight": return 100;
                                case "currentPose": var m=pose.last().pose(); return new Matrix3x2f(m.m00(),m.m01(),m.m10(),m.m11(),0,0);
                                case "transform": return Transforming.on(pose);
                                case "pushScissor": clips++; return null;
                                case "popScissor": clips--; return null;
                                case "drawGradientString":
                                    texts.add((String)args[1]); fades.add(args[6]);
                                    if (++draws==failAt) throw failure;
                                    return null;
                                default: throw new AssertionError(method);
                            }
                        });
                    public CpuScene() { pose.pushPose(); pose.translate(7,11,0); }
                    public void balanced() {
                        if (clips!=1 || !pose.last().pose().equals(new Matrix4f().translation(7,11,0))) throw new AssertionError("caller state changed");
                        pose.popPose();
                        if (!pose.clear()) throw new AssertionError("pose leaked");
                        pose.pushPose(); pose.translate(7,11,0);
                    }
                }
                """);
        String classpath = System.getProperty("java.class.path");
        for (Class<?> type : List.of(SceneRenderContext.class, com.mojang.blaze3d.vertex.PoseStack.class,
                org.apache.logging.log4j.Logger.class, org.apache.logging.log4j.LogManager.class)) {
            classpath += File.pathSeparator + Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        }
        var args = new ArrayList<>(List.of("-proc:none", "-classpath", classpath, "-d", fixtures.toString()));
        for (var source : sources.entrySet()) {
            Path file = fixtures.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "package " + source.getKey().substring(0, source.getKey().lastIndexOf('.')) + ";\n" + source.getValue());
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
    }

    @Test void failedTextDrawRestoresCallerClipAndTransform() throws Exception {
        try (Scene s = new Scene()) {
            Object text = s.type(HUD + "TextRenderer").getConstructor().newInstance();
            Class<?> position = s.type(HUD + "TextRenderer$Position");
            s.call(text, "configure", new Class<?>[]{s.styleType, int.class, position},
                    s.style, -1, position.getField("LEFT").get(null));
            s.call(text, "setText", String.class, "long text");
            s.cpu.getClass().getField("failAt").setInt(s.cpu, 1);
            assertInstanceOf(RuntimeException.class, assertThrows(InvocationTargetException.class, () -> s.render(text)).getCause());
            s.balanced();
            s.cpu.getClass().getField("failAt").setInt(s.cpu, 0);
            s.render(text);
            s.balanced();
        }
    }

    @Test void failedMarqueeWrapCopyRestoresCallerState() throws Exception {
        try (Scene s = new Scene()) {
            Object text = s.type(HUD + "TextRenderer").getConstructor().newInstance();
            Class<?> position = s.type(HUD + "TextRenderer$Position");
            s.call(text, "configure", new Class<?>[]{s.styleType, int.class, position},
                    s.style, -1, position.getField("LEFT").get(null));
            s.call(text, "setText", String.class, "long text");
            s.call(text, "setMarqueeIntervalMillis", int.class, 0);
            s.call(text, "setMarqueeDuration", float.class, 100_000f);
            s.call(text, "setLastUpdateTime", long.class, System.currentTimeMillis() - 90_000);
            s.cpu.getClass().getField("failAt").setInt(s.cpu, 2);
            assertInstanceOf(RuntimeException.class, assertThrows(InvocationTargetException.class, () -> s.render(text)).getCause());
            assertEquals(2, s.texts().size());
            s.balanced();
        }
    }

    @Test void failedLyricAndTranslationDrawRestoreCallerState() throws Exception {
        for (int failAt : new int[]{1, 2}) {
            try (Scene s = new Scene()) {
                Object lyrics = s.lyrics();
                s.queue(lyrics, "lyric");
                s.call(lyrics, "update");
                s.cpu.getClass().getField("failAt").setInt(s.cpu, failAt);
                assertInstanceOf(RuntimeException.class, assertThrows(InvocationTargetException.class, () -> s.render(lyrics)).getCause());
                assertEquals(failAt, s.texts().size());
                s.balanced();
            }
        }
    }

    @Test void karaokeWidthInterpolatesAcrossTheWholeEmojiGrapheme() throws Exception {
        try (Scene s = new Scene()) {
            Object lyrics = s.lyrics();
            Class<?> lineType = s.type(HUD + "ScrollingLyricLineRenderer$Line");
            Class<?> lyricType = s.type(ROOT + "client.ui.dto.LyricLine");
            Object line = lineType.getConstructor(lyricType, String.class, long.class)
                    .newInstance(null, "A\uD83D\uDC69\u200D\uD83D\uDE80B", 0L);
            Class<?> stateType = s.type(HUD + "ScrollingLyricLineRenderer$LineState");
            var constructor = stateType.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object state = constructor.newInstance();
            var reset = stateType.getDeclaredMethod("reset", lineType);
            reset.setAccessible(true);
            reset.invoke(state, line);
            var width = lyrics.getClass().getDeclaredMethod("calcTextWidthAt", stateType, float.class, float.class);
            width.setAccessible(true);
            // UTF-16 [1,6] is one emoji cluster: interpolate from width 10 to 40,
            // never measure an incomplete surrogate/ZWJ prefix at offset 2.5.
            assertEquals(19f, (float) width.invoke(lyrics, state, 2.5f, 9f), .0001f);
        }
    }

    @Test void longLyricFadeTracksResizeAndRetirementClearsImmediately() throws Exception {
        try (Scene s = new Scene()) {
            Object lyrics = s.lyrics();
            s.queue(lyrics, "abcdefghij");
            s.call(lyrics, "update");
            s.render(lyrics);
            Object fade = s.fades().getFirst();
            assertEquals(0f, fade.getClass().getMethod("factorAt", float.class).invoke(fade, 50f));
            s.call(s.style, "setWidth", float.class, 80f);
            s.fades().clear();
            s.render(lyrics);
            assertEquals(1f, s.fades().getFirst().getClass().getMethod("factorAt", float.class).invoke(s.fades().getFirst(), 50f));
            s.call(lyrics, "hardClear");
            s.texts().clear();
            s.call(lyrics, "update");
            s.render(lyrics);
            assertTrue(s.texts().isEmpty());
            s.balanced();
        }
    }

    @Test void hiddenLyricBacklogResumesAtLatestLine() throws Exception {
        try (Scene s = new Scene()) {
            Object lyrics = s.lyrics();
            s.call(lyrics, "setHudStyle", s.styleType, null);
            s.queue(lyrics, "stale");
            s.queue(lyrics, "latest");
            s.call(lyrics, "update");
            s.call(lyrics, "setHudStyle", s.styleType, s.style);
            s.call(lyrics, "update");
            s.render(lyrics);
            assertEquals(List.of("latest", "latest"), s.texts());
            s.balanced();
        }
    }

    private static final class Scene extends URLClassLoader {
        final Object cpu, context, style;
        final Class<?> styleType;
        Scene() throws Exception {
            super(new URL[]{fixtures.toUri().toURL()}, SceneTextRenderingTest.class.getClassLoader());
            cpu = type("fixtures.CpuScene").getConstructor().newInstance();
            context = cpu.getClass().getField("context").get(cpu);
            styleType = type(RENDER + "SceneStyle");
            style = styleType.getConstructor(float.class, float.class, float.class, float.class, float.class)
                    .newInstance(0f, 0f, 50f, 20f, 0f);
            call(style, "setClip", new Class<?>[]{float.class, float.class, float.class, float.class}, 0f, 0f, 50f, 20f);
        }
        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
                if (Files.exists(fixtures.resolve(name.replace('.', '/') + ".class"))) type = findClass(name);
                else if (name.startsWith(RENDER) || name.startsWith(HUD)
                        || name.startsWith(ROOT + "client.ui.lyric.LyricHighlightCalculator")) {
                    try (var in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                        if (in == null) throw new ClassNotFoundException(name);
                        byte[] bytes = in.readAllBytes();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (java.io.IOException e) { throw new ClassNotFoundException(name, e); }
                } else type = super.loadClass(name, false);
            }
            if (resolve) resolveClass(type);
            return type;
        }
        Class<?> type(String name) throws Exception { return loadClass(name); }
        Object call(Object target, String name) throws Exception { return target.getClass().getMethod(name).invoke(target); }
        Object call(Object target, String name, Class<?> type, Object value) throws Exception {
            return call(target, name, new Class<?>[]{type}, value);
        }
        Object call(Object target, String name, Class<?>[] types, Object... values) throws Exception {
            return target.getClass().getMethod(name, types).invoke(target, values);
        }
        Object lyrics() throws Exception {
            Object renderer = type(HUD + "ScrollingLyricLineRenderer").getConstructor().newInstance();
            call(renderer, "setHudStyle", styleType, style);
            call(renderer, "setLine1Height", float.class, 10f);
            call(renderer, "setLine2Height", float.class, 10f);
            return renderer;
        }
        void queue(Object renderer, String text) throws Exception {
            Class<?> lyricType = type(ROOT + "client.ui.dto.LyricLine");
            Class<?> lineType = type(HUD + "ScrollingLyricLineRenderer$Line");
            Object line = lineType.getConstructor(lyricType, String.class, long.class)
                    .newInstance(lyricType.getConstructor().newInstance(), text, 0L);
            call(renderer, "setLines", new Class<?>[]{lineType, lineType, boolean.class}, line, line, false);
        }
        void render(Object renderer) throws Exception { call(renderer, "render", type(RENDER + "SceneRenderContext"), context); }
        void balanced() throws Exception { call(cpu, "balanced"); }
        @SuppressWarnings("unchecked") List<Object> fades() throws Exception { return (List<Object>) cpu.getClass().getField("fades").get(cpu); }
        @SuppressWarnings("unchecked") List<String> texts() throws Exception { return (List<String>) cpu.getClass().getField("texts").get(cpu); }
    }
}
