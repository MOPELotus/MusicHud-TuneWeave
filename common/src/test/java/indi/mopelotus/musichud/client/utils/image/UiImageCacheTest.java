package indi.mopelotus.musichud.client.utils.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UiImageCacheTest {
    @Test void aCoverMustReachItsDisplaySizeBeforeSkippingDecode() {
        assertFalse(UiImageCache.fitsBox(128, 128, 520, 520));
        assertFalse(UiImageCache.fitsBox(400, 400, 520, 520));
        assertFalse(UiImageCache.fitsBox(519, 519, 520, 520));
        assertTrue(UiImageCache.fitsBox(520, 520, 520, 520));
        assertTrue(UiImageCache.fitsBox(1040, 1040, 520, 520));
        assertTrue(UiImageCache.fitsBox(520, 293, 520, 520));
        assertTrue(UiImageCache.fitsBox(293, 520, 520, 520));
    }

    @Test void aSmallSourceOrLateThumbnailCanReuseAnExistingUpload() {
        assertFalse(UiImageCache.fitsBox(300, 300, 1040, 1040));
        assertTrue(UiImageCache.coversBitmap(300, 300, 300, 300, false));
        assertTrue(UiImageCache.coversBitmap(1040, 1040, 128, 128, false));
        assertFalse(UiImageCache.coversBitmap(128, 128, 1040, 1040, false));
        assertFalse(UiImageCache.coversBitmap(128, 1, 256, 1, false));
    }

    @Test void squareUploadsUseTheShortSideOfTheDecodedBitmap() {
        assertTrue(UiImageCache.coversBitmap(360, 360, 640, 360, true));
        assertTrue(UiImageCache.coversBitmap(360, 360, 360, 640, true));
        assertFalse(UiImageCache.coversBitmap(360, 360, 640, 360, false));
        assertFalse(UiImageCache.coversBitmap(359, 359, 640, 360, true));
    }
}
