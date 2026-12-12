package indi.mopelotus.musichud.client.utils.image;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArtworkRequestTest {
    @Test void unsizedAlbumArtUsesACdnRenditionWithinTheDecodeBudget() throws Exception {
        ImageInputLimits.dimensions(1600, 1600);
        for (String url : List.of("https://p4.music.126.net/art.jpg", "http://P3.music.126.net/path/a%20b.jpg")) {
            assertEquals(url + "?param=1600y1600", ImageUtils.artworkRequestUrl(URI.create(url)));
        }
    }

    @Test void leavesThumbnailAndUntrustedOrSignedUrlsUnchanged() {
        for (String url : List.of("https://p3.music.126.net/art.jpg?param=80y80",
                "https://p4.music.126.net/art.jpg?signature=example", "https://p4.music.126.net/a#image",
                "https://p4.music.126.net.other.test/a", "https://other.test/p4.music.126.net/art",
                "https://p3.music.126.net@other.test/a", "https://user@p3.music.126.net/a",
                "https://p3.music.126.net:1234/a", "file://p3.music.126.net/a", "data:image/png;base64,AA==")) {
            assertEquals(url, ImageUtils.artworkRequestUrl(URI.create(url)));
        }
    }
}
