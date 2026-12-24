package indi.mopelotus.musichud.client.utils.image;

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
    private static final int UI_TEXTURE_MIN_ENTRIES = 64;
    private static final Map<Key, Texture> UI_TEXTURES = new LinkedHashMap<>(256, 0.75f, true);
    private static long uiTextureBytes;

    private UiImageCache() {}

    public static Texture reuseTexture(String url, boolean square, int wantW, int wantH) {
        Texture cached = UI_TEXTURES.get(new Key(url, square));
        // A non-square image is fitted into the requested box, not stretched to fill both axes.
        if (cached != null && (cached.image.getWidth() * 4L >= wantW * 3L
                || cached.image.getHeight() * 4L >= wantH * 3L)) return cached;
        return null;
    }

    public static Texture storeTexture(String url, boolean square, Image image) {
        Texture texture = new Texture(image);
        Texture previous = UI_TEXTURES.put(new Key(url, square), texture);
        if (previous != null) {
            uiTextureBytes -= textureBytes(previous.image);
            previous.evict();
        }
        uiTextureBytes += textureBytes(image);
        Iterator<Map.Entry<Key, Texture>> eldest = UI_TEXTURES.entrySet().iterator();
        while (uiTextureBytes > UI_TEXTURE_BUDGET && UI_TEXTURES.size() > UI_TEXTURE_MIN_ENTRIES
                && eldest.hasNext()) {
            Texture entry = eldest.next().getValue();
            if (entry == texture) continue;
            uiTextureBytes -= textureBytes(entry.image);
            eldest.remove();
            entry.evict();
        }
        return texture;
    }

    public static void clear() {
        UI_TEXTURES.values().forEach(Texture::evict);
        UI_TEXTURES.clear();
        uiTextureBytes = 0;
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
