package indi.mopelotus.musichud.client.utils.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImageSamplingTest {
    @Test void ordinaryArtworkKeepsLinearFilteringAtLargeMagnifications() {
        assertTrue(ImageSampling.useFilter(false, 300, 300, 1040, 1040));
        assertTrue(ImageSampling.useFilter(false, 240, 240, 520, 520));
        assertTrue(ImageSampling.useFilter(false, 1024, 1024, 64, 64));
    }

    @Test void onlyEnlargedPixelArtUsesNearestSamplingForCovers() {
        assertFalse(ImageSampling.useFilter(true, 32, 32, 48, 48));
        assertTrue(ImageSampling.useFilter(true, 32, 32, 32, 32));
        assertTrue(ImageSampling.useFilter(true, 64, 64, 32, 32));
    }

    @Test void plainVerificationImagesKeepTheirPreviousFilterThreshold() {
        assertFalse(ImageSampling.usePlainFilter(false, 120, 50, 480, 200));
        assertTrue(ImageSampling.usePlainFilter(false, 120, 50, 240, 100));
        assertFalse(ImageSampling.usePlainFilter(true, 120, 50, 240, 100));
    }
}
