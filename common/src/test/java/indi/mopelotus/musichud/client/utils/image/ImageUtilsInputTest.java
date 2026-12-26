package indi.mopelotus.musichud.client.utils.image;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImageUtilsInputTest {
    @Test void hudAndPreloadCanReadTheSameInlineArtworkAsUiCards() throws Exception {
        byte[] bytes = ImageUtils.readImage(indi.mopelotus.musichud.MusicHud.ICON_BASE64);
        assertArrayEquals(new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10}, java.util.Arrays.copyOf(bytes, 8));
    }

    @Test void malformedInlineSourcesCannotFallThroughToANetworkRequest() {
        for (String source : new String[]{"data:image/png;base64,%%%", "data:text/plain;base64,AA==", "data:image/png,raw"}) {
            assertThrows(IllegalArgumentException.class, () -> ImageUtils.readImage(source));
        }
    }
}
