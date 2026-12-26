package indi.mopelotus.musichud.client.utils.image;

import indi.mopelotus.musichud.beans.music.MusicCollection;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ArtworkRequestTest {
    private static final String QQ = "https://y.gtimg.cn/music/photo_new/T002R300x300M000002SqSOg44hr7c.jpg";

    @Test void playerAndSmallCardsUseTheSameSourceAndPreserveQqImageVersions() {
        for (String source : List.of(QQ, QQ.replace(".jpg", "_2.jpg"), QQ.replace("T002", "T001"))) {
            assertEquals(List.of(1500, 1200, 800, 500, 300).stream()
                    .map(size -> source.replace("300x300", size + "x" + size)).toList(), ArtworkSources.candidates(source));
            assertEquals(ArtworkSources.candidates(source).getFirst(),
                    ArtworkSources.candidates(source.replace("300x300", "150x150")).getFirst());
        }
        for (String url : List.of("https://p4.music.126.net/art.jpg", "http://P3.music.126.net/path/a%20b.jpg")) {
            for (int size : List.of(32, 80, 240, 780)) {
                assertEquals(url, MusicCollection.thumbnailUrl(url, size));
                String oldThumbnail = url + "?param=" + size + "y" + size;
                assertEquals(url + "?param=2048y2048", ArtworkSources.candidates(oldThumbnail).getFirst());
                assertEquals(url + "?param=2048y2048", ArtworkSources.candidates(url).getFirst());
            }
        }
    }

    @Test void suppliedArtworkIsTriedBeforeSmallerFallbacks() {
        String netease = "https://p4.music.126.net/art.jpg?param=";
        assertEquals(List.of(2048, 1600, 1024, 780, 640, 320).stream()
                .map(size -> netease + size + "y" + size).toList(),
                ArtworkSources.candidates(netease + "780y780"));
        assertEquals(ArtworkSources.candidates(netease + "640y640"),
                ArtworkSources.candidates(netease + "2048y2048"));
        assertEquals(netease + "2048y2048", ArtworkSources.candidates(netease + "3000y3000").getFirst());

        String bili = "https://i0.hdslb.com/bfs/archive/fd4e0893b234ee729cf15198065eced98367ebfe.jpg";
        for (String suffix : List.of("@1280w_720h_1c.webp", "@720w_1280h")) {
            assertEquals(List.of(bili, bili + "@2048w_2048h", bili + "@1600w_1600h",
                            bili + suffix, bili + "@1024w_1024h", bili + "@640w_640h", bili + "@320w_320h"),
                    ArtworkSources.candidates(bili + suffix));
        }
        assertEquals(ArtworkSources.candidates(bili), ArtworkSources.candidates(bili + "@640w_640h"));
        for (String suffix : List.of("@1280w_720h?signature=example", "@1280w_0h", "@720w_1280h_extra")) {
            assertEquals(List.of(bili + suffix), ArtworkSources.candidates(bili + suffix));
        }
    }

    @Test void knownPublicTemplatesUseLargeRenditionsWithoutChangingTheResource() {
        String bili = "https://i0.hdslb.com/bfs/archive/fd4e0893b234ee729cf15198065eced98367ebfe.jpg";
        var video = ArtworkSources.candidates(bili + "@640w_360h_1c.webp");
        assertEquals(bili, video.getFirst());
        assertEquals(bili + "@2048w_2048h", video.get(1));
        for (String source : List.of("https://imge.kugou.com/stdmusic/400/20261224/20261224153917614057.jpg",
                "https://c1.kgimg.com/custom/400/20201207/20201207134716994336.jpg",
                "https://imgessl.kugou.com/soft/collection/400/20210813/20210813110609255220.jpg",
                "https://img1.kuwo.cn/star/albumcover/400/s3s94/93/211513640.jpg")) {
            var urls = ArtworkSources.candidates(source);
            assertEquals(source.replace("/400/", "/2048/"), urls.getFirst());
            assertEquals(1, urls.stream().filter(source::equals).count());
            assertEquals(urls.size(), urls.stream().distinct().count());
        }
        String kuwo = "https://img1.kuwo.cn/star/userpl2015/91/54/1690515518324_578116791b.jpg";
        assertEquals(kuwo.replace("b.jpg", "_1260.jpg"), ArtworkSources.candidates(kuwo).getFirst());
        String soda = "https://p3-luna.douyinpic.com/img/tos-cn-i-b829550vbb/abc~tplv-b829550vbb-resize:960:960.png";
        assertEquals(soda.replace("960", "2048"), ArtworkSources.candidates(soda).getFirst());
    }

    @Test void leavesOpaqueMalformedAndSignedUrlsUnchanged() {
        for (String url : List.of("https://p3.music.126.net/art.jpg?param=80y90",
                "https://p4.music.126.net/art.jpg?signature=example", "https://p4.music.126.net/a#image",
                "https://p4.music.126.net.other.test/a", "https://other.test/p4.music.126.net/art",
                "https://p3.music.126.net@other.test/a", "https://user@p3.music.126.net/a",
                "https://p3.music.126.net:1234/a", "file://p3.music.126.net/a", "data:image/png;base64,AA==",
                "https://p4.music.126.net/a?param=80y80&token=opaque", QQ + "?v=1", QQ + "#fragment",
                QQ.replace("300x300", "300x200"), QQ.replace("T002", "T015"), QQ.replace("https:", "file:"),
                QQ.replace(".cn/", ".cn.example/"), QQ.replace(".cn/", ".cn:443/"), QQ.replace("y.", "user@y."),
                QQ.replace("44hr7c", "%2F../"), "bad %", "https://d.musicapp.migu.cn/data/oss/resource/name.webp",
                "https://imge.kugou.com/stdmusic/20261224/20261224153917614057.jpg",
                "https://img2.kuwo.cn/star/userhead/120/s3s94/93/211513640.jpg")) {
            assertEquals(url, MusicCollection.thumbnailUrl(url, 80));
            assertEquals(List.of(url), ArtworkSources.candidates(url));
        }
    }

    @Test void downloadFallsBackOnHttpFailureBadBytesAndExcessivePixelsBeforeCaching() throws Exception {
        var urls = ArtworkSources.candidates(QQ);
        var attempts = new ArrayList<String>();
        var bytes = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2049, 2048,
                java.awt.image.BufferedImage.TYPE_BYTE_GRAY), "png", bytes);
        var decoded = new AtomicReference<icyllis.modernui.graphics.Bitmap>();
        byte[] valid = ImageUtils.readImage(indi.mopelotus.musichud.MusicHud.ICON_BASE64);
        byte[] result = ImageUtils.downloadArtwork(urls, url -> {
            attempts.add(url);
            return switch (attempts.size()) {
                case 1 -> throw new IOException("missing image");
                case 2 -> new byte[]{1, 2, 3};
                case 3 -> bytes.toByteArray();
                default -> valid;
            };
        }, decoded);
        try (var pixels = decoded.get()) {
            assertTrue(pixels.getWidth() > 0);
            assertArrayEquals(valid, result);
            assertEquals(urls.subList(0, 4), attempts);
        }
        assertThrows(IOException.class, () -> ImageUtils.downloadArtwork(urls, url -> new byte[0], null));
    }
}
