package indi.mopelotus.musichud.client.utils.image;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;

/**
 * Capture normalized skins before vanilla closes them (Ephern/MusicHud 7f398d2c).
 * Each downloader owns its entries. Only packed ARGB pixels cross over to the UI thread.
 */
public final class PlayerHeadPixels implements AutoCloseable {
    public static final int SIZE = 8;
    public static final int WIDTH = SIZE * 2;
    // Keep at most 512 KiB of pixel data. Evicted skins can still use the disk fallback.
    static final int LIMIT = 1024;
    private static final LinkedHashMap<Identifier, Entry> DOWNLOADED = new LinkedHashMap<>(64, 0.75f, true);
    private record Entry(PlayerHeadPixels owner, int[] pixels) {}
    private boolean closed;

    public void capture(Identifier id, NativeImage image) {
        if (!id.getPath().startsWith("skins/")) return;
        int[] pixels = extract(image);
        if (pixels == null) return;
        synchronized (DOWNLOADED) {
            // An in-flight download can finish after its downloader has been closed.
            if (closed) return;
            DOWNLOADED.put(id, new Entry(this, pixels));
            if (DOWNLOADED.size() > LIMIT) DOWNLOADED.pollFirstEntry();
        }
    }

    public static int @Nullable [] acquire(Identifier id) {
        synchronized (DOWNLOADED) {
            Entry entry = DOWNLOADED.get(id);
            return entry == null ? null : entry.pixels.clone();
        }
    }

    @Override public void close() {
        synchronized (DOWNLOADED) {
            closed = true;
            DOWNLOADED.values().removeIf(entry -> entry.owner == this);
        }
    }

    /** Left half is the face, right half is the hat. Never retain or close the borrowed image. */
    public static int @Nullable [] extract(NativeImage image) {
        if (image.format() != NativeImage.Format.RGBA || image.getWidth() < 48 || image.getHeight() < 16) {
            return null;
        }
        int[] pixels = new int[WIDTH * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int offset = y * WIDTH + x;
                pixels[offset] = image.getPixel(8 + x, 8 + y);
                pixels[offset + SIZE] = image.getPixel(40 + x, 8 + y);
            }
        }
        return pixels;
    }
}
