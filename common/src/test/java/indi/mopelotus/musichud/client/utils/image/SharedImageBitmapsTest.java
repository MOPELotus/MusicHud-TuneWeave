package indi.mopelotus.musichud.client.utils.image;

import icyllis.modernui.graphics.Bitmap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedImageBitmapsTest {
    @Test void rectangularArtworkReusesDecodedPixelsAndSmallerVariants() {
        var cache = new SharedImageBitmaps();
        var calls = new AtomicInteger();
        try (Bitmap source = Bitmap.createBitmap(64, 32, Bitmap.Format.RGBA_8888)) {
            var first = cache.loadBitmap("test", 64, 64, false, (url, box) -> {
                calls.incrementAndGet();
                return CompletableFuture.completedFuture(source);
            }).join();
            assertSame(source, first);
            assertSame(first, cache.loadBitmap("test", 64, 64, false, (url, box) -> {
                fail("Same rectangular image must not be decoded again");
                return null;
            }).join());
            Bitmap small = cache.loadBitmap("test", 16, 16, false, (url, box) -> {
                fail("A smaller view must derive pixels, not decode again");
                return null;
            }).join();
            assertEquals(16, small.getWidth());
            assertEquals(8, small.getHeight());
            assertSame(small, cache.loadBitmap("test", 16, 16, false, (url, box) -> {
                fail("Derived pixels must be shared");
                return null;
            }).join());
            assertEquals(1, calls.get());
            assertEquals(" | img: urls=1 hit=3 decode=1 promote=0 filter=1 ui=2", cache.describeCache(2));
            assertFalse(source.isClosed());
            cache.stop();
            assertFalse(small.isClosed(), "Eviction/shutdown must not close pixels borrowed by a queued UI upload");
            small.close();
        }
    }

    @Test void concurrentSizesShareOneCanonicalDecodeAndShutdownRejectsLatePublication() {
        var cache = new SharedImageBitmaps();
        var decoded = new CompletableFuture<Bitmap>();
        var first = cache.loadBitmap("test", 16, 16, false, (url, box) -> {
            assertEquals(SharedImageBitmaps.CANONICAL_MAX, box);
            return decoded;
        });
        var second = cache.loadBitmap("test", 32, 32, false, (url, box) -> {
            fail("Concurrent sizes must share the source decode");
            return null;
        });
        try (Bitmap source = Bitmap.createBitmap(64, 64, Bitmap.Format.RGBA_8888)) {
            decoded.complete(source);
            try (Bitmap small = first.join(); Bitmap large = second.join()) {
                assertEquals(16, small.getWidth());
                assertEquals(32, large.getWidth());
                assertEquals(" | img: urls=1 hit=0 decode=1 promote=0 filter=2 ui=0", cache.describeCache(0));
                assertFalse(source.isClosed());
                var pending = new CompletableFuture<Bitmap>();
                var stopped = cache.loadBitmap("other", 16, 16, false, (url, box) -> pending);
                cache.stop();
                pending.complete(source);
                assertThrows(CompletionException.class, stopped::join);
            }
        }
    }

    @Test void squareCropDerivesFromCanonicalAndDoesNotReuseTheFittedVariant() {
        var cache = new SharedImageBitmaps();
        try (Bitmap original = Bitmap.createBitmap(256, 128, Bitmap.Format.RGBA_8888)) {
            Bitmap thumbnail = cache.loadBitmap("video", 96, 96, false,
                    (url, box) -> CompletableFuture.completedFuture(original)).join();
            assertEquals(96, thumbnail.getWidth());
            assertEquals(48, thumbnail.getHeight());
            try (Bitmap square = cache.loadBitmap("video", 96, 96, true, (url, box) -> {
                     fail("Cropping must reuse the original canonical decode");
                     return null;
                 }).join();
                 Bitmap fitted = cache.loadBitmap("video", 96, 96, false, (url, box) -> {
                     fail("The canonical already covers the fitted view");
                     return null;
                 }).join()) {
                assertEquals(96, square.getWidth());
                assertEquals(96, square.getHeight());
                assertEquals(96, fitted.getWidth());
                assertEquals(48, fitted.getHeight());
                assertSame(square, cache.loadBitmap("video", 96, 96, true, (url, box) -> {
                    fail("The cropped variant must be shared");
                    return null;
                }).join());
                cache.stop();
            }
        }
    }
}
