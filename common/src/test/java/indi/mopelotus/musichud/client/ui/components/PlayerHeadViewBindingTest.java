package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;

/** Real view binding with no world and no graphics uploads. */
class PlayerHeadViewBindingTest {
    @TempDir Path fixtures;
    private static final String VIEW = "indi.mopelotus.musichud.client.ui.components.PlayerHeadView";
    private static final Map<String, String> STUBS = Map.of(
                "net.minecraft.resources.ResourceLocation", "public record ResourceLocation(String value) {}",
                "net.minecraft.client.Minecraft", "public class Minecraft { static final Minecraft INSTANCE=new Minecraft(); public net.minecraft.client.multiplayer.ClientLevel level; public static Minecraft getInstance(){ return INSTANCE; } }",
                "indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources", "public class ClientGraphicsResources { public static final indi.mopelotus.musichud.client.utils.OwnedResources RENDER=new indi.mopelotus.musichud.client.utils.OwnedResources(e -> {}); public static void releaseUiResource(AutoCloseable r) {} public static void releaseImage(icyllis.modernui.graphics.Image i) {} }");

    @Test void temporaryNullPreservesSkinButClearAndDifferentBindingCannotReuseIt() throws Exception {
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), STUBS)) {
            Class<?> type = e.productionClass(VIEW);
            Object view = type.getConstructor(Context.class).newInstance(new LayoutTestContext());
            Object first = e.loadClass("net.minecraft.resources.ResourceLocation").getConstructor(String.class).newInstance("first");
            AtomicReference<Object> result = new AtomicReference<>(first);
            AtomicInteger calls = new AtomicInteger();
            Supplier<Object> supplier = () -> { calls.incrementAndGet(); return result.get(); };
            var bind = type.getMethod("setPlayerSkinSupplier", Supplier.class);
            var skin = type.getMethod("getSkin");
            bind.invoke(view, supplier);
            assertEquals(1, calls.get(), "Only one lookup per binding update");
            assertEquals(first, skin.invoke(view));
            result.set(null);
            bind.invoke(view, supplier);
            assertEquals(first, skin.invoke(view));
            bind.invoke(view, (Supplier<Object>) () -> null);
            assertNull(skin.invoke(view), "A different player cannot inherit the old skin");
            result.set(first); bind.invoke(view, supplier);
            bind.invoke(view, new Object[]{null});
            assertNull(skin.invoke(view));
            Object current = e.loadClass("net.minecraft.resources.ResourceLocation").getConstructor(String.class).newInstance("current");
            AtomicInteger resolutions = new AtomicInteger();
            AtomicReference<Supplier<Object>> reentrant = new AtomicReference<>();
            reentrant.set(() -> {
                if (resolutions.incrementAndGet() == 1) {
                    try { bind.invoke(view, reentrant.get()); }
                    catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                    return first;
                }
                return current;
            });
            bind.invoke(view, reentrant.get());
            assertEquals(current, skin.invoke(view), "Same supplier reentry must keep the newer resolution");
            assertEquals(2, resolutions.get());
        }
    }

    @Test void queuedSkinSurvivesAttachAndSamePlayerRefreshButNotReplacementOrDetach() throws Exception {
        var extras = new HashMap<>(STUBS);
        String images = "indi.mopelotus.musichud.client.utils.image.ImageUtils";
        String nativeImage = "com.mojang.blaze3d.platform.NativeImage";
        extras.put(images, """
                public class ImageUtils {
                    public static int downloads;
                    public static java.util.concurrent.CompletableFuture<byte[]> downloadAsync(
                            String url, java.util.function.Function<?, ?> processor, boolean computable) {
                        downloads++;
                        return java.util.concurrent.CompletableFuture.completedFuture(new byte[0]);
                    }
                }
                """);
        extras.put(nativeImage, """
                public class NativeImage implements AutoCloseable {
                    public static int reads;
                    public static NativeImage read(java.io.InputStream stream) throws java.io.IOException {
                        reads++;
                        throw new java.io.IOException("Stop before graphics upload");
                    }
                    public void close() {}
                }
                """);
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), extras, Set.of(VIEW))) {
            Class<?> type = e.productionClass(VIEW);
            Object view = type.getConstructor(Context.class).newInstance(new LayoutTestContext());
            var location = e.loadClass("net.minecraft.resources.ResourceLocation");
            var first = location.getConstructor(String.class).newInstance("first");
            var other = location.getConstructor(String.class).newInstance("other");
            var result = new AtomicReference<>(first);
            Supplier<Object> supplier = result::get;
            var bind = type.getMethod("setPlayerSkinSupplier", Supplier.class);
            var download = type.getDeclaredMethod("downloadAndRenderSkin", String.class, location);
            var attach = type.getDeclaredMethod("onAttachedToWindow");
            var detach = type.getDeclaredMethod("onDetachedFromWindow");
            download.setAccessible(true);
            attach.setAccessible(true);
            detach.setAccessible(true);
            var reads = e.loadClass(nativeImage).getField("reads");
            var downloads = e.loadClass(images).getField("downloads");
            String url = "https://example.invalid/skin";
            bind.invoke(view, supplier);
            download.invoke(view, url, first);
            attach.invoke(view);
            result.set(null);
            bind.invoke(view, supplier);
            download.invoke(view, url, first);
            assertEquals(1, downloads.getInt(null));
            e.drainHighlights();
            assertEquals(1, reads.getInt(null), "The original skin is still current");

            result.set(other);
            bind.invoke(view, supplier);
            download.invoke(view, url, other);
            assertEquals(2, downloads.getInt(null), "A different skin can reuse the URL");
            bind.invoke(view, new Object[]{null});
            bind.invoke(view, supplier);
            download.invoke(view, url, other);
            e.drainHighlights();
            assertEquals(2, reads.getInt(null), "Only the new binding can decode the same URL");

            result.set(first);
            bind.invoke(view, supplier);
            download.invoke(view, url, first);
            assertEquals(4, downloads.getInt(null));
            detach.invoke(view);
            e.drainHighlights();
            assertEquals(2, reads.getInt(null), "Detached views ignore queued skin callbacks");
        }
    }

    @Test void delayedLookupCoalescesFramesAndIgnoresReplacedOrDetachedRequests() throws Exception {
        String root = "indi.mopelotus.musichud.";
        String view = root + "client.ui.components.PlayerHeadView";
        String testView = root + "client.ui.components.TestHead";
        var stubs = Map.of(
                "net.minecraft.resources.ResourceLocation", "public record ResourceLocation(String value) {}",
                "net.minecraft.client.multiplayer.ClientLevel", "public class ClientLevel {}",
                "net.minecraft.client.Minecraft", """
                    public class Minecraft implements java.util.concurrent.Executor {
                        static final Minecraft INSTANCE = new Minecraft();
                        public net.minecraft.client.multiplayer.ClientLevel level = new net.minecraft.client.multiplayer.ClientLevel();
                        public static Minecraft getInstance() { return INSTANCE; }
                        public void execute(Runnable r) { indi.mopelotus.musichud.MusicHud.requests++; }
                    }
                    """,
                root + "MusicHud", """
                    import java.util.concurrent.*;
                    public class MusicHud {
                        public static int requests;
                        public static final ExecutorService EXECUTOR = new ThreadPoolExecutor(
                                0, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>()) {
                            public void execute(Runnable r) { requests++; }
                        };
                        public static org.apache.logging.log4j.Logger getLogger(Class<?> t) {
                            return org.apache.logging.log4j.LogManager.getLogger(t);
                        }
                    }
                    """,
                root + "client.utils.image.ClientGraphicsResources", """
                    import indi.mopelotus.musichud.client.utils.OwnedResources;
                    public class ClientGraphicsResources {
                        public static final OwnedResources RENDER = new OwnedResources(e -> {});
                        public static void releaseImage(icyllis.modernui.graphics.Image i) {}
                    }
                    """,
                testView, """
                    public class TestHead extends PlayerHeadView {
                        public TestHead(icyllis.modernui.core.Context c) { super(c); }
                        public boolean isAttachedToWindow() { return true; }
                        public void detach() { onDetachedFromWindow(); }
                    }
                    """);
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), stubs, java.util.Set.of(view))) {
            var type = e.loadClass(view);
            var head = e.loadClass(testView).getConstructor(Context.class).newInstance(new LayoutTestContext());
            var id = e.loadClass("net.minecraft.resources.ResourceLocation").getConstructor(String.class);
            var first = id.newInstance("first");
            var current = new AtomicReference<Object>();
            Supplier<Object> supplier = current::get;
            var bind = type.getMethod("setPlayerSkinSupplier", Supplier.class);
            var update = type.getDeclaredMethod("updateHeadImage");
            var pending = type.getDeclaredField("pendingSkin");
            var failure = type.getDeclaredField("lastFailureNanos");
            var requests = e.loadClass(root + "MusicHud").getField("requests");
            update.setAccessible(true);
            pending.setAccessible(true);
            failure.setAccessible(true);
            bind.invoke(head, supplier);
            assertEquals(0, requests.getInt(null));
            current.set(first);
            update.invoke(head);
            var initial = (java.util.concurrent.CompletableFuture<?>) pending.get(head);
            for (int i = 0; i < 120; i++) update.invoke(head);
            bind.invoke(head, supplier);
            assertSame(initial, pending.get(head));
            assertEquals(1, requests.getInt(null));

            initial.complete(null);
            e.drainHighlights();
            assertNull(pending.get(head));
            for (int i = 0; i < 120; i++) update.invoke(head);
            assertEquals(1, requests.getInt(null), "A cache miss must not retry every frame");
            failure.setLong(head, System.nanoTime() - 2_000_000_000L);
            update.invoke(head);
            var retry = (java.util.concurrent.CompletableFuture<?>) pending.get(head);
            assertEquals(2, requests.getInt(null));
            retry.complete(null);
            current.set(id.newInstance("second"));
            update.invoke(head);
            current.set(first);
            update.invoke(head);
            var latest = (java.util.concurrent.CompletableFuture<?>) pending.get(head);
            e.drainHighlights();
            assertSame(latest, pending.get(head), "Late A must not consume the new A after A-B-A");
            assertEquals(4, requests.getInt(null));
            latest.completeExceptionally(new IllegalStateException("late"));
            head.getClass().getMethod("detach").invoke(head);
            e.drainHighlights();
            assertNull(pending.get(head));
            assertEquals(0L, failure.getLong(head));
        }
    }
}
