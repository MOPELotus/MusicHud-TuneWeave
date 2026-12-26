package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;

/** Real view binding with no world and no graphics uploads. */
class PlayerHeadViewBindingTest {
    @TempDir Path fixtures;
    private static final String VIEW = "indi.mopelotus.musichud.client.ui.components.PlayerHeadView";
    private static final String PIXELS = "indi.mopelotus.musichud.client.utils.image.PlayerHeadPixels";
    private static final Set<String> PRODUCTION = Set.of(VIEW, PIXELS);
    private static final String TEST_VIEW = "indi.mopelotus.musichud.client.ui.components.TestHead";
    @Test void temporaryNullPreservesSkinButClearAndDifferentBindingCannotReuseIt() throws Exception {
        var extras = Map.of(
                "net.minecraft.resources.Identifier", "public record Identifier(String value) { public String getPath() { return value; } }",
                "net.minecraft.client.Minecraft", "public class Minecraft { static final Minecraft INSTANCE=new Minecraft(); public net.minecraft.client.multiplayer.ClientLevel level; public static Minecraft getInstance(){ return INSTANCE; } }",
                "indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources", "public class ClientGraphicsResources { public static final indi.mopelotus.musichud.client.utils.OwnedResources RENDER=new indi.mopelotus.musichud.client.utils.OwnedResources(e -> {}); public static void releaseUiResource(AutoCloseable r) {} public static void releaseImage(icyllis.modernui.graphics.Image i) {} }");
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), extras)) {
            Class<?> type = e.productionClass("indi.mopelotus.musichud.client.ui.components.PlayerHeadView");
            Object view = type.getConstructor(Context.class).newInstance(new LayoutTestContext());
            Object first = e.loadClass("net.minecraft.resources.Identifier").getConstructor(String.class).newInstance("first");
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
            Object current = e.loadClass("net.minecraft.resources.Identifier").getConstructor(String.class).newInstance("current");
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

    private static final String IMAGE = "com.mojang.blaze3d.platform.NativeImage";
    private static final String SKIN_STUB = """
                public record NativeImage(boolean rgba, int getWidth, int getHeight) {
                    public enum Format { RGB, RGBA }
                    public Format format() { return rgba ? Format.RGBA : Format.RGB; }
                    public int getPixel(int x, int y) { return 0xff000000 | x << 16 | y << 8 | x; }
                }
                """;

    @Test void copyHeadRequiresRgbaAndBothCompleteLayers() throws Exception {
        var stubs = Map.of(IMAGE, SKIN_STUB);
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), stubs, PRODUCTION)) {
            var type = e.loadClass(IMAGE);
            var create = type.getConstructor(boolean.class, int.class, int.class);
            var copy = e.loadClass(VIEW).getDeclaredMethod("copyHead", type);
            copy.setAccessible(true);
            assertNull(copy.invoke(null, create.newInstance(false, 64, 64)));
            assertNull(copy.invoke(null, create.newInstance(true, 47, 16)));
            assertNull(copy.invoke(null, create.newInstance(true, 48, 15)));
            var result = copy.invoke(null, create.newInstance(true, 48, 16));
            var pixels = result.getClass().getDeclaredMethod("pixels");
            pixels.setAccessible(true);
            var packed = (int[]) pixels.invoke(result);
            assertEquals(128, packed.length);
            for (int i = 0; i < packed.length; i++) {
                int x = (i % 16 < 8 ? 8 : 40) + i % 8;
                int y = 8 + i / 16;
                assertEquals(0xff000000 | x << 16 | y << 8 | x, packed[i]);
            }
        }
    }

    private static Map<String, String> lookupStubs() {
        String root = "indi.mopelotus.musichud.";
        return Map.of(
                "net.minecraft.resources.Identifier", "public record Identifier(String value) { public String getPath() { return value; } }",
                "net.minecraft.client.multiplayer.ClientLevel", "public class ClientLevel {}",
                "net.minecraft.client.Minecraft", """
                    public class Minecraft {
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
                        public static final OwnedResources UI = new OwnedResources(e -> { throw new AssertionError(e); });
                        public static boolean isUiStopped() { return UI.isStopped(); }
                        public static <T extends AutoCloseable> T createUiResource(java.util.function.Supplier<T> factory) {
                            return UI.create(factory);
                        }
                        public static void releaseUiResource(AutoCloseable value) { UI.release(value); }
                    }
                    """,
                TEST_VIEW, """
                    public class TestHead extends PlayerHeadView {
                        public TestHead(icyllis.modernui.core.Context c) { super(c); }
                        public boolean isAttachedToWindow() { return true; }
                        public void detach() { onDetachedFromWindow(); }
                    }
                    """);
    }

    private static Map<String, String> textureStubs() {
        var stubs = new HashMap<>(lookupStubs());
        stubs.put("icyllis.modernui.graphics.Bitmap", """
                public class Bitmap implements AutoCloseable {
                    public enum Format { RGBA_8888 }
                    public static Bitmap createBitmap(int w, int h, Format format) {
                        if (w != 16 || h != 8) throw new AssertionError("Expected both layers in one bitmap");
                        return new Bitmap();
                    }
                    public void setPixels(int[] pixels, int offset, int stride, int x, int y, int w, int h) {
                        if (stride != 16 || w != 16 || h != 8 || pixels.length != 128) throw new AssertionError();
                    }
                    public void setImmutable() {}
                    public void close() {}
                }
                """);
        stubs.put("icyllis.modernui.graphics.Image", """
                public class Image {
                    public static int uploads, closes;
                    private boolean closed;
                    public static Image createTextureFromBitmap(Bitmap bitmap) { uploads++; return new Image(); }
                    public boolean isClosed() { return closed; }
                    public void close() { if (closed) throw new AssertionError(); closed = true; closes++; }
                }
                """);
        stubs.put("icyllis.modernui.graphics.drawable.ImageDrawable", """
                public class ImageDrawable extends Drawable {
                    public ImageDrawable(icyllis.modernui.resources.Resources r, icyllis.modernui.graphics.Image i) {}
                    public void setSrcRect(int left, int top, int right, int bottom) {}
                    public void setFilter(boolean filter) {}
                    public void draw(icyllis.modernui.graphics.Canvas canvas) {}
                }
                """);
        return stubs;
    }

    @Test void cachedPixelsAreBoundedAndBelongToTheDownloaderThatCapturedThem() throws Exception {
        var stubs = new HashMap<>(lookupStubs());
        stubs.put(IMAGE, SKIN_STUB);
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), stubs, PRODUCTION)) {
            var type = e.loadClass(PIXELS);
            var id = e.loadClass("net.minecraft.resources.Identifier");
            var key = id.getConstructor(String.class);
            var pixels = e.loadClass(IMAGE);
            var skin = pixels.getConstructor(boolean.class, int.class, int.class).newInstance(true, 64, 64);
            var capture = type.getMethod("capture", id, pixels);
            var acquire = type.getMethod("acquire", id);
            var old = (AutoCloseable) type.getConstructor().newInstance();
            var current = (AutoCloseable) type.getConstructor().newInstance();
            var first = key.newInstance("skins/first");
            var second = key.newInstance("skins/second");
            var cape = key.newInstance("capes/first");
            capture.invoke(old, cape, skin);
            assertNull(acquire.invoke(null, cape));
            capture.invoke(old, first, skin);
            capture.invoke(current, first, skin);
            old.close();
            capture.invoke(old, second, skin);
            assertNull(acquire.invoke(null, second), "A late callback cannot repopulate a closed downloader");
            var packed = (int[]) acquire.invoke(null, first);
            packed[0] = 0;
            assertNotEquals(0, ((int[]) acquire.invoke(null, first))[0]);

            var limit = type.getDeclaredField("LIMIT");
            limit.setAccessible(true);
            capture.invoke(current, second, skin);
            for (int i = 2; i < limit.getInt(null); i++) capture.invoke(current, key.newInstance("skins/" + i), skin);
            assertNotNull(acquire.invoke(null, first));
            capture.invoke(current, key.newInstance("skins/new"), skin);
            assertNull(acquire.invoke(null, second), "The least recently used entry must be evicted");
            assertNotNull(acquire.invoke(null, first));
            current.close();
            assertNull(acquire.invoke(null, first));
        }
    }

    @Test void captureDuringDiskLookupWinsAndRebindSkipsDiskUntilClose() throws Exception {
        var stubs = textureStubs();
        stubs.put(IMAGE, SKIN_STUB);
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), stubs, PRODUCTION)) {
            var type = e.loadClass(VIEW);
            var view = e.loadClass(TEST_VIEW).getConstructor(Context.class).newInstance(new LayoutTestContext());
            var id = e.loadClass("net.minecraft.resources.Identifier");
            var key = id.getConstructor(String.class).newInstance("skins/first");
            var image = e.loadClass(IMAGE);
            var skin = image.getConstructor(boolean.class, int.class, int.class).newInstance(true, 64, 64);
            var cache = e.loadClass(PIXELS);
            var owner = (AutoCloseable) cache.getConstructor().newInstance();
            var bind = type.getMethod("setPlayerSkinSupplier", Supplier.class);
            var ready = type.getMethod("isAvatarReady");
            var pending = type.getDeclaredField("pendingSkin");
            pending.setAccessible(true);
            var requests = e.loadClass("indi.mopelotus.musichud.MusicHud").getField("requests");
            Supplier<Object> supplier = () -> key;
            bind.invoke(view, supplier);
            var read = (CompletableFuture<?>) pending.get(view);
            assertTrue(read.complete(null));
            cache.getMethod("capture", id, image).invoke(owner, key, skin);
            e.drainHighlights();
            assertEquals(true, ready.invoke(view));
            bind.invoke(view, new Object[]{null});
            assertEquals(false, ready.invoke(view));
            bind.invoke(view, supplier);
            assertEquals(true, ready.invoke(view));
            assertEquals(1, requests.getInt(null));
            owner.close();
            assertEquals(true, ready.invoke(view), "Closing the CPU cache does not own the visible texture");
            bind.invoke(view, new Object[]{null});
            bind.invoke(view, supplier);
            assertEquals(2, requests.getInt(null));
            assertEquals(false, ready.invoke(view));
            var late = (CompletableFuture<?>) pending.get(view);
            bind.invoke(view, new Object[]{null});
            late.complete(null);
            e.drainHighlights();
            assertEquals(false, ready.invoke(view));
        }
    }

    @Test @SuppressWarnings("unchecked")
    void activeViewsShareAnUploadUntilLastReleaseOrShutdown() throws Exception {
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), textureStubs(), PRODUCTION)) {
            var type = e.loadClass(VIEW);
            var create = e.loadClass(TEST_VIEW).getConstructor(Context.class);
            var first = create.newInstance(new LayoutTestContext());
            var second = create.newInstance(new LayoutTestContext());
            var id = e.loadClass("net.minecraft.resources.Identifier").getConstructor(String.class);
            var skin = id.newInstance("skin");
            var other = id.newInstance("other");
            var bind = type.getMethod("setPlayerSkinSupplier", Supplier.class);
            var ready = type.getMethod("isAvatarReady");
            var detach = first.getClass().getMethod("detach");
            var pending = type.getDeclaredField("pendingSkin");
            var active = type.getDeclaredField("ACTIVE");
            var result = e.loadClass(VIEW + "$SkinImageResult").getDeclaredConstructor(int[].class);
            pending.setAccessible(true);
            active.setAccessible(true);
            result.setAccessible(true);
            var pixels = result.newInstance(new int[128]);
            var image = e.loadClass("icyllis.modernui.graphics.Image");
            var uploads = image.getField("uploads");
            var closes = image.getField("closes");
            var requests = e.loadClass("indi.mopelotus.musichud.MusicHud").getField("requests");

            bind.invoke(first, (Supplier<Object>) () -> skin);
            bind.invoke(second, (Supplier<Object>) () -> skin);
            var read = (CompletableFuture<Object>) pending.get(first);
            assertSame(read, pending.get(second));
            assertTrue(read.complete(pixels));
            e.drainHighlights();
            assertEquals(true, ready.invoke(first));
            assertEquals(true, ready.invoke(second));
            assertEquals(1, uploads.getInt(null));

            bind.invoke(first, new Object[]{null});
            assertEquals(0, closes.getInt(null));
            assertEquals(true, ready.invoke(second));
            bind.invoke(first, (Supplier<Object>) () -> skin);
            assertEquals(true, ready.invoke(first));
            assertEquals(1, requests.getInt(null), "A later view reuses the live texture without another read");
            assertEquals(1, uploads.getInt(null));
            detach.invoke(second);
            assertEquals(0, closes.getInt(null));
            detach.invoke(first);
            assertEquals(1, closes.getInt(null));
            assertTrue(((Map<?, ?>) active.get(null)).isEmpty());

            bind.invoke(first, (Supplier<Object>) () -> skin);
            assertTrue(((CompletableFuture<Object>) pending.get(first)).complete(pixels));
            e.drainHighlights();
            assertEquals(2, uploads.getInt(null));
            bind.invoke(second, (Supplier<Object>) () -> other);
            assertTrue(((CompletableFuture<Object>) pending.get(second)).complete(pixels));
            var graphics = e.loadClass("indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources");
            ((AutoCloseable) graphics.getField("UI").get(null)).close();
            e.drainHighlights();
            assertEquals(2, uploads.getInt(null), "A queued result must not upload after UI shutdown");
            assertEquals(false, ready.invoke(first));
            assertEquals(false, ready.invoke(second));
            assertTrue(((Map<?, ?>) active.get(null)).isEmpty());
            detach.invoke(first);
            detach.invoke(second);
            assertEquals(2, closes.getInt(null), "Late detach cannot close a texture twice");
        }
    }

    @Test void delayedLookupCoalescesFramesAndIgnoresReplacedOrDetachedRequests() throws Exception {
        String root = "indi.mopelotus.musichud.";
        try (var e = new StaggeredLyricLifecycleTest.Environment(fixtures, new LayoutTestContext(), lookupStubs(), PRODUCTION)) {
            var type = e.loadClass(VIEW);
            var head = e.loadClass(TEST_VIEW).getConstructor(Context.class).newInstance(new LayoutTestContext());
            var id = e.loadClass("net.minecraft.resources.Identifier").getConstructor(String.class);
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
            var initial = (CompletableFuture<?>) pending.get(head);
            for (int i = 0; i < 120; i++) update.invoke(head);
            bind.invoke(head, supplier);
            assertSame(initial, pending.get(head));
            assertEquals(1, requests.getInt(null));

            var sidebar = head.getClass().getConstructor(Context.class).newInstance(new LayoutTestContext());
            bind.invoke(sidebar, (Supplier<Object>) () -> first);
            assertSame(initial, pending.get(sidebar));
            assertEquals(1, requests.getInt(null), "Both views must share the same read");
            sidebar.getClass().getMethod("detach").invoke(sidebar);
            assertTrue(initial.complete(null), "Detaching one view must not cancel the other's read");
            e.drainHighlights();
            assertNull(pending.get(head));
            assertNotEquals(0L, failure.getLong(head));
            assertEquals(0L, failure.getLong(sidebar));
            for (int i = 0; i < 120; i++) update.invoke(head);
            assertEquals(1, requests.getInt(null), "A cache miss must not retry every frame");
            failure.setLong(head, System.nanoTime() - 2_000_000_000L);
            update.invoke(head);
            var retry = (CompletableFuture<?>) pending.get(head);
            assertEquals(2, requests.getInt(null));
            retry.complete(null);
            current.set(id.newInstance("second"));
            update.invoke(head);
            var second = (CompletableFuture<?>) pending.get(head);
            current.set(first);
            update.invoke(head);
            var latest = (CompletableFuture<?>) pending.get(head);
            e.drainHighlights();
            assertSame(latest, pending.get(head), "Late A must not consume the new A after A-B-A");
            assertEquals(4, requests.getInt(null));
            bind.invoke(sidebar, supplier);
            assertSame(latest, pending.get(sidebar), "Stale completion must not evict the replacement read");
            assertEquals(4, requests.getInt(null));
            second.complete(null);
            latest.completeExceptionally(new IllegalStateException("late"));
            head.getClass().getMethod("detach").invoke(head);
            e.drainHighlights();
            assertNull(pending.get(head));
            assertEquals(0L, failure.getLong(head));
            assertNull(pending.get(sidebar));
            assertNotEquals(0L, failure.getLong(sidebar));
            var shared = type.getDeclaredField("PENDING");
            shared.setAccessible(true);
            assertTrue(((Map<?, ?>) shared.get(null)).isEmpty());
        }
    }
}
