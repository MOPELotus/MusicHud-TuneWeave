package indi.mopelotus.musichud.client.utils.image;

import icyllis.modernui.graphics.Bitmap;

/** MusicHud Beta 1 pixel-art classifier (Ephern/MusicHud, 7cd9e2fb ImageUtils.detectPixelArt). */
public final class ImageSampling {
    private ImageSampling() {}

    public static boolean isPixelArt(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width < 16 || height < 16) return false;
        int sample = Math.min(256, Math.min(width, height));
        int originX = (width - sample) / 2;
        int originY = (height - sample) / 2;
        int[] pixels;
        try {
            pixels = ImageDownscale.readPixels(bitmap, originX, originY, sample, sample);
        } catch (RuntimeException failure) {
            return false;
        }
        java.util.HashSet<Integer> colors = new java.util.HashSet<>();
        int identical = 0;
        int compared = 0;
        for (int y = 0; y < sample; y++) {
            int row = y * sample;
            for (int x = 0; x < sample; x++) {
                int color = pixels[row + x];
                if (colors.size() <= 512) colors.add(color);
                if (x + 1 < sample) {
                    compared++;
                    if (pixels[row + x + 1] == color) identical++;
                }
                if (y + 1 < sample) {
                    compared++;
                    if (pixels[row + sample + x] == color) identical++;
                }
            }
        }
        return compared > 0 && colors.size() <= 256 && identical * 10 >= compared * 6;
    }

    public static boolean useFilter(boolean pixelArt, int width, int height, int viewWidth, int viewHeight) {
        return !pixelArt || (width >= viewWidth && height >= viewHeight);
    }

    /** Preserve the existing sampling of plain images such as verification challenges. */
    public static boolean usePlainFilter(boolean pixelArt, int width, int height, int viewWidth, int viewHeight) {
        if (pixelArt) return useFilter(true, width, height, viewWidth, viewHeight);
        return (long) width * height >= 0.25 * viewWidth * viewHeight;
    }
}
