package indi.mopelotus.musichud.client.utils.image;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.Weigher;
import icyllis.modernui.graphics.Bitmap;

import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;

/**
 * Canonical/derived source cache ported from Ephern/MusicHud 7cd9e2fb ImageUtils (LGPL-3.0).
 * Pixels are borrowed, never closed by consumers. Bitmap's native owner stays reachable through
 * each borrower even after eviction. Transport and bounded decoding remain in ImageUtils.
 */
final class SharedImageBitmaps {
    static final int CANONICAL_MAX = 2048;
    private static final int MAX_DERIVED_VARIANTS = 4;
    private final Cache<String, SourceEntry> sources = CacheBuilder.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumWeight(128L * 1024 * 1024)
            .weigher((Weigher<String, SourceEntry>) (key, entry) -> entry.weightBytes())
            .build();
    private final ImageRequests<String, SourceEntry> decodes = new ImageRequests<>();
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong cacheDecodes = new AtomicLong();
    private final AtomicLong cacheDerivations = new AtomicLong();
    private volatile boolean stopped;
    private final Object lifecycle = new Object();
    private final Executor worker;

    SharedImageBitmaps(Executor worker) {
        this.worker = worker;
    }

    CompletableFuture<Bitmap> loadBitmap(String url, int minW, int minH, boolean squareCrop,
                                         BiFunction<String, Integer, CompletableFuture<Bitmap>> decode) {
        int requestW = Math.max(1, minW);
        int requestH = Math.max(1, minH);
        // UrlImageView requests pixels during pre-draw. Even a cache hit may need a full-size
        // box filter, so never run it or wait for another variant on the UI thread.
        return source(url, decode).thenApplyAsync(entry -> {
            synchronized (entry) {
                if (stopped) throw new CancellationException("Artwork is shutting down");
                return borrow(url, entry, requestW, requestH, squareCrop);
            }
        }, worker);
    }

    private CompletableFuture<SourceEntry> source(String url,
            BiFunction<String, Integer, CompletableFuture<Bitmap>> decode) {
        SourceEntry cached;
        synchronized (lifecycle) {
            if (stopped) return CompletableFuture.failedFuture(new CancellationException("Artwork is shutting down"));
            cached = sources.getIfPresent(url);
        }
        if (cached != null) {
            cacheHits.incrementAndGet();
            return CompletableFuture.completedFuture(cached);
        }
        return decodes.get(url, () -> {
            cacheDecodes.incrementAndGet();
            return decode.apply(url, CANONICAL_MAX).thenApplyAsync(bitmap -> {
                SourceEntry loaded = new SourceEntry();
                loaded.pixelArt = ImageSampling.isPixelArt(bitmap);
                loaded.canonical = ImageDownscale.resize(bitmap, CANONICAL_MAX, CANONICAL_MAX, false);
                loaded.canonicalBytes = (long) loaded.canonical.getWidth() * loaded.canonical.getHeight() * 4;
                publish(url, loaded);
                return loaded;
            }, worker);
        });
    }

    private Bitmap borrow(String url, SourceEntry entry, int minW, int minH, boolean squareCrop) {
        Bitmap canonical = entry.canonical;
        if (canonical == null || canonical.isClosed()) return null;
        // Every source is decoded once at the canonical bound before variants are derived.
        if ((!squareCrop || canonical.getWidth() == canonical.getHeight())
                && canonical.getWidth() <= minW * 4L / 3 && canonical.getHeight() <= minH * 4L / 3)
            return canonical;
        DerivedKey key = new DerivedKey(minW, minH, squareCrop);
        Bitmap derived = entry.derived.get(key);
        if (derived != null && !derived.isClosed()) return derived;
        derived = ImageDownscale.derive(canonical, minW, minH, squareCrop);
        cacheDerivations.incrementAndGet();
        entry.derived.put(key, derived);
        while (entry.derived.size() > MAX_DERIVED_VARIANTS) {
            Iterator<DerivedKey> eldest = entry.derived.keySet().iterator();
            eldest.next();
            eldest.remove();
        }
        entry.derivedBytes = 0;
        for (Bitmap variant : entry.derived.values()) {
            entry.derivedBytes += (long) variant.getWidth() * variant.getHeight() * 4;
        }
        // A queued filter may finish after eviction and a fresh decode of the same URL.
        // Refresh the weight only if this is still the cached entry.
        synchronized (lifecycle) {
            if (stopped) throw new CancellationException("Artwork is shutting down");
            sources.asMap().replace(url, entry, entry);
        }
        return derived;
    }

    private void publish(String url, SourceEntry entry) {
        synchronized (lifecycle) {
            if (stopped) throw new CancellationException("Artwork is shutting down");
            sources.put(url, entry);
        }
    }

    /** No per-entry locks on the render thread. The initial full-size decode never needs promotion. */
    String describeCache(long uiUploads) {
        return " | img: urls=" + sources.size() + " hit=" + cacheHits.get() + " decode=" + cacheDecodes.get()
                + " promote=0 filter=" + cacheDerivations.get() + " ui=" + uiUploads;
    }

    boolean isPixelArt(String url) {
        SourceEntry entry = sources.getIfPresent(url);
        // Set before publication and never changed by a derived-size filter.
        return entry != null && entry.pixelArt;
    }

    void stop() {
        synchronized (lifecycle) {
            stopped = true;
            sources.invalidateAll();
            decodes.clear();
        }
    }

    private record DerivedKey(int width, int height, boolean squareCrop) {}

    private static final class SourceEntry {
        Bitmap canonical;
        boolean pixelArt;
        long canonicalBytes;
        long derivedBytes;
        final LinkedHashMap<DerivedKey, Bitmap> derived = new LinkedHashMap<>(8, 0.75f, true);

        int weightBytes() {
            synchronized (this) {
                return (int) Math.min(Integer.MAX_VALUE, canonicalBytes + derivedBytes);
            }
        }
    }
}
