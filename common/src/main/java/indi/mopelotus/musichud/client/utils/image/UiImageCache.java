package indi.mopelotus.musichud.client.utils.image;

import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Image;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * UI-thread texture reuse ported from Ephern/MusicHud 7cd9e2fb UrlImageView (LGPL-3.0).
 * The cache and each visible drawable hold distinct ownership; evicting a visible image must not
 * close it. ClientGraphicsResources remains the final shutdown owner.
 */
public final class UiImageCache {
    private static final long UI_TEXTURE_BUDGET = 64L * 1024 * 1024;
    private static final Map<Key, Texture> UI_TEXTURES = new LinkedHashMap<>(256, 0.75f, true);
    // Only the UI thread writes these counters. The render thread never reads the mutable LRU.
    private static volatile long uiTextureBytes;
    private static volatile int liveTextures;
    private static volatile long imageCacheHits;
    private static volatile long imageCacheUploads;
    private static volatile long imageCacheEvictions;

    private UiImageCache() {}

    static long uploadCount() { return imageCacheUploads; }

    public static String describeImageCache() {
        return " | uicache: hit=" + imageCacheHits + " upload=" + imageCacheUploads
                + " evict=" + imageCacheEvictions + " live=" + liveTextures
                + " " + (uiTextureBytes / 1048576L) + "MiB";
    }

    public static Texture reuseTexture(String url, boolean square, int wantW, int wantH) {
        Texture cached = UI_TEXTURES.get(new Key(url, square));
        if (cached == null || !fitsBox(cached.image.getWidth(), cached.image.getHeight(), wantW, wantH)) return null;
        imageCacheHits++;
        return cached;
    }

    public static Texture reuseTexture(String url, boolean square, Bitmap bitmap) {
        Texture cached = UI_TEXTURES.get(new Key(url, square));
        if (cached == null || !coversBitmap(cached.image.getWidth(), cached.image.getHeight(),
                bitmap.getWidth(), bitmap.getHeight(), square)) return null;
        imageCacheHits++;
        return cached;
    }

    // An aspect-preserving fit reaches one edge of the requested box.
    static boolean fitsBox(int width, int height, int wantW, int wantH) {
        return width >= wantW || height >= wantH;
    }

    // Once decoded, compare both actual dimensions after the same crop as the upload.
    static boolean coversBitmap(int width, int height, int bitmapW, int bitmapH, boolean square) {
        if (square) bitmapW = bitmapH = Math.min(bitmapW, bitmapH);
        return width >= bitmapW && height >= bitmapH;
    }

    public static Texture storeTexture(String url, boolean square, Image image) {
        Texture texture = new Texture(image);
        Texture previous = UI_TEXTURES.put(new Key(url, square), texture);
        if (previous != null) {
            uiTextureBytes -= textureBytes(previous.image);
            previous.evict();
        }
        uiTextureBytes += textureBytes(image);
        imageCacheUploads++;
        Iterator<Map.Entry<Key, Texture>> eldest = UI_TEXTURES.entrySet().iterator();
        // A few large covers can fill the whole budget. Visible drawables keep their own references.
        while (uiTextureBytes > UI_TEXTURE_BUDGET && eldest.hasNext()) {
            Texture entry = eldest.next().getValue();
            if (entry == texture) continue;
            uiTextureBytes -= textureBytes(entry.image);
            eldest.remove();
            imageCacheEvictions++;
            entry.evict();
        }
        liveTextures = UI_TEXTURES.size();
        return texture;
    }

    public static void clear() {
        UI_TEXTURES.values().forEach(Texture::evict);
        UI_TEXTURES.clear();
        uiTextureBytes = 0;
        liveTextures = 0;
    }

    private static long textureBytes(Image image) {
        return (long) Math.max(1, image.getWidth()) * Math.max(1, image.getHeight()) * 4L;
    }

    private record Key(String url, boolean square) {}

    public static final class Texture {
        private final Image image;
        private boolean cached = true;
        private int users;

        private Texture(Image image) { this.image = image; }
        public Image image() { return image; }
        public void retain() { users++; }
        public void release() {
            if (--users < 0) throw new IllegalStateException("Unbalanced UI texture release");
            if (!cached && users == 0) ClientGraphicsResources.releaseImage(image);
        }
        private void evict() {
            cached = false;
            if (users == 0) ClientGraphicsResources.releaseImage(image);
        }
    }
}
