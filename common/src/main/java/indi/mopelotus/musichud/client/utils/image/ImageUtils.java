package indi.mopelotus.musichud.client.utils.image;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.arc3d.core.ColorSpaces;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.drawable.ImageDrawable;
import icyllis.modernui.graphics.BitmapFactory;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.Drawable;
import icyllis.modernui.graphics.text.FontMetricsInt;
import icyllis.modernui.mc.UIManager;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.style.DynamicDrawableSpan;
import icyllis.modernui.text.style.ImageSpan;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.SneakyThrows;
import net.minecraft.client.Minecraft;
import indi.mopelotus.musichud.client.utils.image.NativeImageTexture;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.function.Function;

import static indi.mopelotus.musichud.MusicHud.getLogger;

public class ImageUtils {
    private static final Logger LOGGER = getLogger(ImageUtils.class);

    private static final int DEFAULT_MAX_CONCURRENT_DOWNLOADS = 40;
    public static final int CANONICAL_MAX = 2048;
    private static volatile String coverPlaceholder;
    @Getter(AccessLevel.PACKAGE)
    private static final Cache<TextureCacheKey, ImageTextureData> cachedTexturesData = CacheBuilder.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumWeight(64L * 1024 * 1024)
            .weigher((TextureCacheKey key, ImageTextureData value) -> {
                NativeImage pixels = value.getPixels();
                return pixels == null ? 0 : (int) Math.min(Integer.MAX_VALUE,
                        (long) pixels.getWidth() * pixels.getHeight() * 4);
            })
            .build();
    private static final ImageRequests<PendingKey, Object> pendingDownloads = new ImageRequests<>();
    private static final ImageRequests<TextureCacheKey, ImageTextureData> textureDownloads = new ImageRequests<>();
    private static final SharedImageBytes sourceBytes = new SharedImageBytes(64L * 1024 * 1024);
    private static final SharedImageBitmaps sourceBitmaps = new SharedImageBitmaps(MusicHud.EXECUTOR);
    private static volatile Object cacheEpoch = new Object();
    // 使用虚拟线程的 ExecutorService
    private static ExecutorService downloadExecutor;
    private static Semaphore downloadSemaphore;
    private static int maxConcurrentDownloads = DEFAULT_MAX_CONCURRENT_DOWNLOADS;
    private static final Map<String, Image> cachedIconImageMap = new ConcurrentHashMap<>();

    static {
        initializeVirtualThreadExecutor();
    }


    /**
     * 初始化虚拟线程执行器
     */
    private static void initializeVirtualThreadExecutor() {
        // 使用虚拟线程工厂创建 ExecutorService
        downloadExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual()
                        .name("bitmap-download-", 0)
                        .factory()
        );

        // 使用 Semaphore 来限制并发数
        downloadSemaphore = new Semaphore(maxConcurrentDownloads);

        LOGGER.info("Initialized virtual thread executor for bitmap downloads with max concurrent: {}",
                maxConcurrentDownloads);
    }

    /**
     * 设置最大并发下载数
     * 虚拟线程下可以设置更高的并发数(如 50-100)
     *
     * @param maxDownloads 最大并发下载数
     */
    @SuppressWarnings("unused")
    public static void setMaxConcurrentDownloads(int maxDownloads) {
        if (maxDownloads <= 0) {
            throw new IllegalArgumentException("Max concurrent downloads must be positive");
        }

        int oldMax = maxConcurrentDownloads;
        maxConcurrentDownloads = maxDownloads;

        // 重新创建 Semaphore
        int diff = maxDownloads - oldMax;
        if (diff > 0) {
            downloadSemaphore.release(diff);
        } else if (diff < 0) {
            downloadSemaphore.acquireUninterruptibly(-diff);
        }

        LOGGER.info("Updated max concurrent downloads from {} to {}", oldMax, maxDownloads);
    }

    /**
     * 获取当前活跃的下载数
     */
    public static int getActiveDownloads() {
        return maxConcurrentDownloads - downloadSemaphore.availablePermits();
    }

    /**
     * 获取等待中的下载数
     */
    public static int getQueuedDownloads() {
        return downloadSemaphore.getQueueLength();
    }

    /**
     * 异步下载图片
     */
    public static CompletableFuture<ImageTextureData> downloadAsync(String url) {
        return downloadTextureAsync(url, false, 0, 0);
    }

    public static CompletableFuture<ImageTextureData> downloadSquareAsync(String url) {
        return downloadTextureAsync(url, true, 0, 0);
    }

    public static CompletableFuture<ImageTextureData> downloadScaledAsync(String url, int width, int height) {
        return downloadTextureAsync(url, false, width, height);
    }

    public static CompletableFuture<ImageTextureData> downloadSquareScaledAsync(String url, int width, int height) {
        return downloadTextureAsync(url, true, width, height);
    }

    /** Upstream owned artwork contract, using TuneWeave's bounded public-media byte cache. */
    public static CompletableFuture<ImageTextureData[]> downloadScaledSetOwned(String url, int[] boxes) {
        int[] requested = boxes.clone();
        for (int box : requested) {
            if (box < 1 || box > CANONICAL_MAX)
                return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid artwork box"));
        }
        if (requested.length == 0) return CompletableFuture.completedFuture(new ImageTextureData[0]);
        return loadBitmap(url, CANONICAL_MAX, CANONICAL_MAX, false).thenApplyAsync(base -> {
            ImageTextureData[] result = new ImageTextureData[requested.length];
            boolean pixelArt = isPixelArt(url);
            try {
                for (int i = 0; i < requested.length; i++) {
                    Bitmap pixels = ImageDownscale.derive(base, requested[i], requested[i], false);
                    try {
                        result[i] = getImageTextureData(url + "#owned" + requested[i], pixels, pixelArt);
                    } finally {
                        if (pixels != base) pixels.close();
                    }
                }
                return result;
            } catch (RuntimeException | Error error) {
                for (var texture : result) if (texture != null) texture.close();
                throw error;
            }
        }, downloadExecutor);
    }

    public static void prefetchBytes(String url) {
        if (url != null && !url.isBlank()) downloadAsync(url, stream -> null, false);
    }

    private static CompletableFuture<ImageTextureData> downloadTextureAsync(String url, boolean squareCrop, int width, int height) {
        if (width < 0 || height < 0 || (width == 0) != (height == 0)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid artwork target dimensions"));
        }
        if (ClientGraphicsResources.RENDER.isStopped()) {
            return CompletableFuture.failedFuture(new CancellationException("Artwork is shutting down"));
        }
        Object epoch = cacheEpoch;
        TextureCacheKey cacheKey = new TextureCacheKey(url, squareCrop, width, height);
        ImageTextureData cached = cachedTexturesData.getIfPresent(cacheKey);
        if (cached != null) {
            LOGGER.debug("Artwork cache hit");
            return CompletableFuture.completedFuture(cached);
        }
        int targetW = width > 0 ? width : CANONICAL_MAX;
        int targetH = height > 0 ? height : CANONICAL_MAX;
        return textureDownloads.get(cacheKey, () -> loadBitmap(url, targetW, targetH, squareCrop).thenApplyAsync(bitmap -> {
            boolean pixelArt = isPixelArt(url);
            ImageTextureData imageTextureData = squareCrop
                    ? getSquareImageTextureData(url, bitmap, pixelArt) : getImageTextureData(url, bitmap, pixelArt);
            synchronized (ImageUtils.class) {
                if (epoch == cacheEpoch) cachedTexturesData.put(cacheKey, imageTextureData);
            }
            return imageTextureData;
        }, downloadExecutor));
    }

    /** Borrowed decoded pixels: callers must not close a shared result. */
    public static CompletableFuture<Bitmap> loadBitmap(String url, int minW, int minH, boolean squareCrop) {
        List<String> sources = ArtworkSources.candidates(url);
        return sourceBitmaps.loadBitmap(sources.getFirst(), minW, minH, squareCrop, (key, box) -> {
            // The download owner can transfer the validated pixels directly into the bitmap cache.
            var decoded = new AtomicReference<Bitmap>();
            return artworkBytes(sources, decoded).thenApplyAsync(bytes -> {
                Bitmap first = decoded.getAndSet(null);
                if (first != null) return first;
                try {
                    return decodeArtwork(bytes);
                } catch (IOException error) {
                    throw new CompletionException(error);
                }
            }, downloadExecutor);
        });
    }

    public static boolean isPixelArt(String url) {
        return sourceBitmaps.isPixelArt(ArtworkSources.candidates(url).getFirst());
    }

    /**
     * 异步下载图片
     *
     * @param url             图片URL
     * @param streamProcessor 输入流处理器
     */
    public static <R> CompletableFuture<R> downloadAsync(String url, Function<InputStream, R> streamProcessor, boolean computable) {
        if (computable) {
            PendingKey key = new PendingKey(url, streamProcessor);
            //noinspection unchecked
            return (CompletableFuture<R>)(CompletableFuture<?>) pendingDownloads.get(key,
                    () -> downloadAsyncInternal(url, streamProcessor).thenApply(value -> (Object)value));
        } else {
            return downloadAsyncInternal(url, streamProcessor);
        }
    }

    private static <R> @NotNull CompletableFuture<R> downloadAsyncInternal(String url, Function<InputStream, R> streamProcessor) {
        return artworkBytes(ArtworkSources.candidates(url), null).thenApplyAsync(bytes ->
                streamProcessor.apply(new java.io.ByteArrayInputStream(bytes)), downloadExecutor);
    }

    private static CompletableFuture<byte[]> artworkBytes(List<String> sources, AtomicReference<Bitmap> decoded) {
        if (ClientGraphicsResources.RENDER.isStopped()) {
            return CompletableFuture.failedFuture(new CancellationException("Artwork is shutting down"));
        }
        return sourceBytes.get(sources.getFirst(), () -> CompletableFuture.supplyAsync(() -> {
            try {
                downloadSemaphore.acquire();
                try {
                    return downloadArtwork(sources, ImageUtils::readImage, decoded);
                } finally {
                    downloadSemaphore.release();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompletionException("Download interrupted", e);
            } catch (IOException e) {
                LOGGER.warn("Artwork download failed ({})", e.getClass().getSimpleName());
                throw new CompletionException(e);
            }
        }, downloadExecutor));
    }

    @FunctionalInterface
    interface ArtworkReader {
        byte[] read(String url) throws IOException;
    }

    // A CDN can return a successful HTTP status for an error page or an oversized image.
    // Validate each rendition before it can enter either cache or reach system media controls.
    static byte[] downloadArtwork(List<String> sources, ArtworkReader reader, AtomicReference<Bitmap> decoded)
            throws IOException {
        IOException failure = null;
        for (String url : sources) {
            if (Thread.currentThread().isInterrupted() || ClientGraphicsResources.RENDER.isStopped())
                throw new CancellationException("Artwork download stopped");
            try {
                byte[] bytes = reader.read(url);
                Bitmap bitmap = decodeArtwork(bytes);
                if (decoded == null) bitmap.close();
                else decoded.set(bitmap);
                return bytes;
            } catch (IOException error) {
                failure = error;
            }
        }
        throw failure == null ? new IOException("Missing artwork URL") : failure;
    }

    private static Bitmap decodeArtwork(byte[] bytes) throws IOException {
        var options = new BitmapFactory.Options();
        options.inPreferredFormat = Bitmap.Format.RGBA_8888;
        try {
            Bitmap bitmap = decodeBounded(bytes, options);
            if (bitmap == null) throw new IOException("Artwork decoder returned no pixels");
            return bitmap;
        } catch (IllegalArgumentException | IndexOutOfBoundsException error) {
            throw new IOException("Invalid artwork data", error);
        }
    }

    static byte[] readImage(String url) throws IOException {
        if (url.startsWith("data:")) return ImageInputLimits.base64(url);
        URI uri = URI.create(url);
        boolean qqCdn = isQqImageHost(uri.getHost());
        var headers = new java.util.LinkedHashMap<String, String>();
        headers.put("User-Agent", "MusicHud TuneWeave/1 (+" + MusicHud.PROJECT_URL + ")");
        headers.put("Accept", qqCdn ? "image/jpeg,image/png;q=0.9" : "image/png,image/jpeg,image/*;q=0.8");
        if (qqCdn) headers.put("Referer", "https://y.qq.com/");
        try (InputStream stream = indi.mopelotus.musichud.client.audio.decoder.PcmAudioInput.openPublicMedia(url, headers)) {
            return ImageInputLimits.read(stream);
        }
    }

    private static Bitmap decodeBounded(byte[] bytes, BitmapFactory.Options options) throws IOException {
        bytes = WebpImages.normalize(bytes);
        var info = new BitmapFactory.Options();
        BitmapFactory.decodeByteArrayInfo(bytes, 0, bytes.length, info);
        ImageInputLimits.dimensions(info.outWidth, info.outHeight);
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    static boolean isQqImageHost(String host) {
        if (host == null || host.isBlank()) return false;
        String normalized = host.toLowerCase(java.util.Locale.ROOT);
        return isHostOrSubdomain(normalized, "gtimg.cn")
                || isHostOrSubdomain(normalized, "gtimg.com")
                || isHostOrSubdomain(normalized, "qpic.cn")
                || isHostOrSubdomain(normalized, "qpic.com")
                || isHostOrSubdomain(normalized, "qlogo.cn")
                || isHostOrSubdomain(normalized, "qlogo.com")
                || isHostOrSubdomain(normalized, "qq.com");
    }

    private static boolean isHostOrSubdomain(String host, String domain) {
        return host.equals(domain) || host.endsWith('.' + domain);
    }

    public static NativeImage convertBitmapToNativeImage(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        NativeImage nativeImage = new NativeImage(width, height, false);

        try (Bitmap wrap = Bitmap.wrap(
                nativeImage.getPointer(),
                width * 4,
                null,
                width,
                height,
                Bitmap.Format.RGBA_8888,
                false,
                ColorSpaces.SRGB)
        ) {
            wrap.setPixels(bitmap, 0, 0, 0, 0, width, height);
        }
        return nativeImage;
    }

    public static Bitmap convertNativeImageToBitmap(NativeImage nativeImage) {
        int width = nativeImage.getWidth();
        int height = nativeImage.getHeight();

        return Bitmap.wrap(nativeImage.getPointer(),
                width * 4,
                null,
                width,
                height,
                Bitmap.Format.RGBA_8888,
                false,
                ColorSpaces.SRGB);
    }

    @SuppressWarnings("unused")
    public static void cleanup() {
        synchronized (ImageUtils.class) {
            cacheEpoch = new Object();
            cachedTexturesData.invalidateAll();
            pendingDownloads.clear();
            textureDownloads.clear();
            sourceBytes.clear();
            sourceBitmaps.stop();
        }

        // Never wait on downloads here: they can be waiting for a queued render-thread upload.
        downloadExecutor.shutdownNow();

        LOGGER.debug("Cleaned up all cached textures and shutdown download executor");
    }

    public static String describeCache() {
        return sourceBitmaps.describeCache(UiImageCache.uploadCount());
    }

    public static String getCacheStats() {
        return String.format("Cache size: %d, Pending downloads: %d, Active: %d, Queued: %d",
                cachedTexturesData.size(),
                pendingDownloads.size(),
                getActiveDownloads(),
                getQueuedDownloads());
    }

    @SneakyThrows
    public static ImageTextureData loadBase64(String data) {
        byte[] imageBytes = ImageInputLimits.base64(data);
        try (Bitmap source = decodeBounded(imageBytes, new BitmapFactory.Options())) {
            return getImageTextureData(data, source, ImageSampling.isPixelArt(source));
        }
    }

    /** Upstream large bundled placeholder, not a provider request or the small protocol icon. */
    public static @Nullable String coverPlaceholder() {
        String cached = coverPlaceholder;
        if (cached != null) return cached;
        try (InputStream stream = MusicHud.class.getResourceAsStream("/assets/musichud_tuneweave/icon.png")) {
            if (stream == null) return null;
            String uri = "data:image/png;base64," + Base64.getEncoder().encodeToString(stream.readAllBytes());
            coverPlaceholder = uri;
            return uri;
        } catch (IOException failure) {
            LOGGER.debug("While reading the cover placeholder icon", failure);
            return null;
        }
    }

    @NotNull
    private static ImageTextureData getImageTextureData(String data, Bitmap source, boolean pixelArt) {
        Supplier<ImageTextureData> create = () -> {
            NativeImageTexture texture = ClientGraphicsResources.RENDER.create(() -> {
                NativeImage pixels = convertBitmapToNativeImage(source);
                try {
                    return new NativeImageTexture(() -> "image_" + source.hashCode(), pixels);
                } catch (RuntimeException | Error error) {
                    pixels.close();
                    throw error;
                }
            });
            return new ImageTextureData(data, texture, pixelArt);
        };
        if (RenderSystem.isOnRenderThread()) return create.get();
        return ClientGraphicsResources.RENDER.submit(Minecraft.getInstance()::execute, create).join();
    }

    private static ImageTextureData getSquareImageTextureData(String data, Bitmap source, boolean pixelArt) {
        if (source.getWidth() == source.getHeight()) {
            return getImageTextureData(data, source, pixelArt);
        }
        int side = Math.min(source.getWidth(), source.getHeight());
        int left = (source.getWidth() - side) / 2;
        int top = (source.getHeight() - side) / 2;
        try (Bitmap cropped = source.subImage(left, top, side, side)) {
            return getImageTextureData(data, cropped, pixelArt);
        }
    }

    public static @Nullable ScaledImageDrawable getIconDrawable(Context context, String resourceName, int heightPx) {
        return getIconDrawable(context, resourceName, heightPx, 1f);
    }

    /** Share the texture, but keep bounds and opacity local to this drawable. */
    public static @Nullable ScaledImageDrawable getIconDrawable(Context context, String resourceName, int heightPx, float alpha) {
        Image image = getImageFromResource(resourceName);
        if (image == null) return null;
        var drawable = new ScaledImageDrawable(context.getResources(), image, heightPx, heightPx);
        drawable.setFilter(true);
        drawable.setAlpha(alpha);
        return drawable;
    }

    public static @NotNull ImageSpan getIconSpan(Image image) {
        return getIconSpan(image, 1f);
    }
    public static @NotNull ImageSpan getIconSpan(Image image, float alpha) {
        //noinspection UnstableApiUsage
        Context context = UIManager.getInstance().getDecorView().getContext();
        ImageSpan imageSpan = new ImageSpan(context, image, DynamicDrawableSpan.ALIGN_CENTER) {
            @Override
            public int getSize(@NonNull TextPaint paint, CharSequence text,
                               int start, int end, @Nullable FontMetricsInt fm) {
                Drawable d = getDrawable();
                int origW = d.getIntrinsicWidth();
                int origH = d.getIntrinsicHeight();
                if (origW <= 0 || origH <= 0) return 0;

                FontMetricsInt pFm = paint.getFontMetricsInt();
                int iconHeight = -pFm.ascent;

                int newWidth = Math.max(1, Math.round((float) iconHeight * origW / origH));

                d.setBounds(0, 0, newWidth, iconHeight);

                if (fm != null) {
                    fm.ascent = -iconHeight;
                    fm.descent = 0;
                }
                return newWidth;
            }

            @Override
            public void draw(@NotNull Canvas c, CharSequence text, int start, int end,
                             float x, int top, int y, int bottom, @NotNull TextPaint paint) {
                if (getDrawable() instanceof ImageDrawable d) {
                    // base * textAlpha; never read getAlpha() back, or it compounds every frame
                    d.setAlpha(alpha * paint.getAlphaF());
                }
                super.draw(c, text, start, end, x, top, y, bottom, paint);
            }
        };
        if (imageSpan.getDrawable() instanceof ImageDrawable imageDrawable) {
            imageDrawable.setFilter(true);
        }
        return imageSpan;
    }

    public static @Nullable Image getImageFromResource(String resourceName) {
        return cachedIconImageMap.computeIfAbsent(resourceName, (s) -> {
            try (InputStream iconResourceStream = MusicHud.class.getResourceAsStream(s)) {
                if (iconResourceStream != null) {
                    try (Bitmap bitmap = BitmapFactory.decodeStream(iconResourceStream)) {
                        return ClientGraphicsResources.createImage(bitmap);
                    }
                } else {
                    return null;
                }
            } catch (Exception ignored) {
                return null;
            }
        });
    }

    static void clearIconCache() {
        cachedIconImageMap.clear();
    }

    record PendingKey(String url, Function<InputStream, ?> consumer) {
    }

    private record TextureCacheKey(String url, boolean squareCrop, int width, int height) {
    }
}
