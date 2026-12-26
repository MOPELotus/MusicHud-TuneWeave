package indi.mopelotus.musichud.client.ui.hud.presentation;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import javax.tools.ToolProvider;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Executes production scheduling/publication bytecode without initializing Minecraft or a GPU. */
class HudLyricPublicationTest {
    private static final String ROOT = "indi.mopelotus.musichud.";
    private static final String PRESENTER = ROOT + "client.ui.hud.presentation.HudPresenter";
    private static final String LINE = ROOT + "client.ui.hud.renderer.ScrollingLyricLineRenderer$Line";
    @TempDir static Path fixtures;

    @BeforeAll static void prepare() throws Exception {
        Map<String, String> sources = Map.of(
                ROOT + "MusicHud", """
                public class MusicHud {
                    public static final java.util.Queue<Runnable> TASKS=new java.util.concurrent.ConcurrentLinkedQueue<>();
                    public static final java.util.concurrent.ExecutorService EXECUTOR=new java.util.concurrent.AbstractExecutorService() {
                        public void execute(Runnable task) { TASKS.add(task); }
                        public void shutdown() { throw new UnsupportedOperationException(); }
                        public java.util.List<Runnable> shutdownNow() { throw new UnsupportedOperationException(); }
                        public boolean isShutdown() { return false; }
                        public boolean isTerminated() { return false; }
                        public boolean awaitTermination(long t, java.util.concurrent.TimeUnit u) { return false; }
                    };
                }
                """,
                ROOT + "beans.music.MusicDetail", "public class MusicDetail {}",
                ROOT + "client.audio.NowPlayingInfo", """
                public class NowPlayingInfo {
                    public volatile PlaybackSnapshot current=new PlaybackSnapshot(new indi.mopelotus.musichud.beans.music.MusicDetail(), java.time.ZonedDateTime.now());
                    public PlaybackSnapshot snapshot() { return current; }
                    public record PlaybackSnapshot(indi.mopelotus.musichud.beans.music.MusicDetail musicDetail, java.time.ZonedDateTime startedAt) {}
                }
                """,
                ROOT + "client.ui.hud.renderer.ScrollingLyricLineRenderer", "public class ScrollingLyricLineRenderer { public record Line(String text) {} }",
                PRESENTER, """
                import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
                import indi.mopelotus.musichud.client.ui.hud.renderer.ScrollingLyricLineRenderer.Line;
                import java.util.concurrent.*;
                import java.util.concurrent.atomic.*;
                public final class HudPresenter {
                    public final NowPlayingInfo nowPlayingInfo=new NowPlayingInfo();
                    public final ConcurrentLinkedQueue<QueuedLyric> lyricQueue=new ConcurrentLinkedQueue<>();
                    public final AtomicBoolean lyricWorkerRunning=new AtomicBoolean();
                    public final AtomicLong lyricGeneration=new AtomicLong();
                    public final Object lyricLock=new Object();
                    public Thread lyricWorker;
                    public volatile boolean closed;
                    public volatile int publications, clears;
                    public volatile String last;
                    public LyricSink lyricSink=new LyricSink() {
                        public void submit(Line first, Line second) { last=first.text(); publications++; }
                        public void clear() { clears++; }
                    };
                    public interface LyricSink { void submit(Line first, Line second); void clear(); }
                    private record QueuedLyric(Line line1, Line line2, long enqueueNanos, long generation, NowPlayingInfo.PlaybackSnapshot source) {}
                }
                """);
        var args = new ArrayList<>(List.of("-proc:none", "-d", fixtures.toString()));
        for (var source : sources.entrySet()) {
            Path file = fixtures.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "package " + source.getKey().substring(0, source.getKey().lastIndexOf('.')) + ";\n" + source.getValue());
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        ClassNode production = new ClassNode();
        try (var input = HudLyricPublicationTest.class.getClassLoader().getResourceAsStream(PRESENTER.replace('.', '/') + ".class")) {
            assertNotNull(input);
            new ClassReader(input).accept(production, 0);
        }
        Path shellFile = fixtures.resolve(PRESENTER.replace('.', '/') + ".class");
        ClassNode shell = new ClassNode();
        new ClassReader(Files.readAllBytes(shellFile)).accept(shell, 0);
        Set<String> methods = Set.of("sameSession", "scheduleLyricLines", "drainLyricQueue", "invalidateLyrics");
        production.methods.stream().filter(method -> methods.contains(method.name)).forEach(shell.methods::add);
        ClassWriter writer = new ClassWriter(0);
        shell.accept(writer);
        Files.write(shellFile, writer.toByteArray());
    }

    @Test void queuedPublicationRejectsChangedSessionAndClose() throws Exception {
        for (boolean close : new boolean[]{false, true}) {
            try (Scene scene = new Scene()) {
                scene.schedule("old", 0);
                if (close) scene.presenter.getClass().getField("closed").setBoolean(scene.presenter, true);
                else scene.switchSession();
                scene.tasks().remove().run();
                assertEquals(0, scene.count("publications"));
            }
        }
    }

    @Test void retirementRejectsQueuedLineEvenWhenTrackIdentityIsUnchanged() throws Exception {
        try (Scene scene = new Scene()) {
            scene.schedule("old", 0);
            scene.invalidate();
            scene.schedule("new", 0);
            scene.tasks().remove().run();
            assertEquals(1, scene.count("clears"));
            assertEquals(1, scene.count("publications"));
            assertEquals("new", scene.presenter.getClass().getField("last").get(scene.presenter));
        }
    }

    @Test void retirementWakesAnObsoleteDeadlineBeforePublishingNewTrack() throws Exception {
        try (Scene scene = new Scene()) {
            scene.schedule("old", TimeUnit.MINUTES.toMillis(1));
            Thread worker = Thread.ofPlatform().daemon().start(scene.tasks().remove());
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                while (worker.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) Thread.onSpinWait();
                assertEquals(Thread.State.TIMED_WAITING, worker.getState());
                scene.invalidate();
                scene.switchSession();
                scene.schedule("new", 0);
                worker.join(1000);
                assertFalse(worker.isAlive(), "The old track's deadline blocked the new track");
                while (!scene.tasks().isEmpty()) scene.tasks().remove().run();
                assertEquals(1, scene.count("publications"));
                assertEquals("new", scene.presenter.getClass().getField("last").get(scene.presenter));
            } finally {
                worker.interrupt();
                worker.join(1000);
            }
        }
    }

    private static final class Scene extends URLClassLoader {
        final Object presenter, info;
        Scene() throws Exception {
            super(new URL[]{fixtures.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
            presenter = loadClass(PRESENTER).getConstructor().newInstance();
            info = presenter.getClass().getField("nowPlayingInfo").get(presenter);
        }
        void schedule(String text, long delay) throws Exception {
            Class<?> line = loadClass(LINE);
            Object value = line.getConstructor(String.class).newInstance(text);
            Object snapshot = info.getClass().getMethod("snapshot").invoke(info);
            var method = presenter.getClass().getDeclaredMethod("scheduleLyricLines", line, line, snapshot.getClass(), long.class);
            method.setAccessible(true);
            method.invoke(presenter, value, value, snapshot, delay);
        }
        void invalidate() throws Exception { presenter.getClass().getMethod("invalidateLyrics").invoke(presenter); }
        void switchSession() throws Exception {
            var field = info.getClass().getField("current");
            Class<?> detail = loadClass(ROOT + "beans.music.MusicDetail");
            field.set(info, field.getType().getConstructor(detail, ZonedDateTime.class)
                    .newInstance(detail.getConstructor().newInstance(), ZonedDateTime.now()));
        }
        int count(String name) throws Exception { return presenter.getClass().getField(name).getInt(presenter); }
        @SuppressWarnings("unchecked") Queue<Runnable> tasks() throws Exception {
            return (Queue<Runnable>) loadClass(ROOT + "MusicHud").getField("TASKS").get(null);
        }
    }
}
