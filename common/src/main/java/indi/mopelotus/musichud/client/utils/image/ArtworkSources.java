package indi.mopelotus.musichud.client.utils.image;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.regex.Pattern;

/** Public artwork renditions only. Never change an origin, a signed URL, or an unknown image template. */
final class ArtworkSources {
    private static final Pattern NETEASE = Pattern.compile("p[0-9]+\\.music\\.126\\.net");
    private static final Pattern PARAM = Pattern.compile("param=([1-9][0-9]{0,3})y\\1");
    private static final Pattern QQ = Pattern.compile(
            "(/music/photo_new/T00[12]R)([1-9][0-9]{1,3})x\\2(M000[a-zA-Z0-9]{14}(?:_[0-9]+)?\\.jpg)");
    private static final Pattern BILI = Pattern.compile(
            "(/bfs/archive/[0-9a-fA-F]{32,64}\\.(?:jpg|jpeg|png|webp))(?:@([1-9][0-9]{0,3})w_([1-9][0-9]{0,3})h(?:_1c)?(?:\\.webp)?)?");
    private static final Pattern KUGOU = Pattern.compile(
            "(/(?:stdmusic|soft/collection|custom|uploadpic/softhead)/)([1-9][0-9]{1,3})(/[0-9]{8}/[a-zA-Z0-9_-]+\\.(?:jpg|jpeg|png|webp))");
    private static final Pattern KUWO = Pattern.compile(
            "(/star/(?:albumcover|starheads)/)([1-9][0-9]{1,3})(/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_-]+\\.(?:jpg|jpeg|png))");
    private static final Pattern KUWO_LIST = Pattern.compile(
            "(/star/userpl2015/[0-9]+/[0-9]+/[0-9]+_[0-9]+)(?:_([1-9][0-9]{1,3})|b)\\.jpg");
    private static final Pattern SODA = Pattern.compile(
            "(/img/(?:[a-zA-Z0-9_-]+/)+[a-zA-Z0-9_-]+~tplv-[a-zA-Z0-9_-]+-resize:)([1-9][0-9]{1,3}):\\2\\.png");

    private ArtworkSources() {}

    static List<String> candidates(String source) {
        if (source.startsWith("data:")) return List.of(source);
        URI uri;
        try {
            uri = URI.create(source);
        } catch (IllegalArgumentException malformed) {
            return List.of(source);
        }
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || !uri.getHost().equals(uri.getRawAuthority())
                || uri.getRawFragment() != null || uri.getRawPath().length() < 2
                || uri.getRawPath().length() > 1024) return List.of(source);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getRawPath();
        String origin = uri.getScheme() + "://" + uri.getRawAuthority();
        String query = uri.getRawQuery();
        if (NETEASE.matcher(host).matches()) {
            var param = query == null ? null : PARAM.matcher(query);
            if (param != null && !param.matches()) return List.of(source);
            String base = origin + path;
            return sizes(source, param == null ? null : param.group(1), n -> base + "?param=" + n + "y" + n, 2048, 1600, 1024, 640, 320);
        }
        if (query != null) return List.of(source);
        if (host.equals("y.gtimg.cn")) {
            var m = QQ.matcher(path);
            if (m.matches()) return sizes(source, m.group(2), n -> origin + m.group(1) + n + "x" + n + m.group(3),
                    1500, 1200, 800, 500, 300);
        } else if (host.matches("i[012]\\.hdslb\\.com") || host.equals("archive.biliimg.com")) {
            var m = BILI.matcher(path);
            if (m.matches()) {
                String full = origin + m.group(1);
                var urls = new LinkedHashSet<String>();
                urls.add(full);
                // The square fallback boxes constrain the longest edge, including portrait covers.
                int edge = m.group(2) == null ? 0 : Math.max(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                urls.addAll(sizes(source, edge, n -> full + "@" + n + "w_" + n + "h",
                        2048, 1600, 1024, 640, 320));
                return List.copyOf(urls);
            }
        } else if (host.equals("imge.kugou.com") || host.equals("imgessl.kugou.com")
                || host.equals("c1.kgimg.com") || host.equals("singerimg.kugou.com")) {
            var m = KUGOU.matcher(path);
            if (m.matches()) return sizes(source, m.group(2), n -> origin + m.group(1) + n + m.group(3),
                    2048, 1600, 1080, 800, 400, 240);
        } else if (host.matches("img[1-4](?:\\.kwcdn)?\\.kuwo\\.cn") || host.equals("star.kuwo.cn")) {
            var m = KUWO.matcher(path);
            if (m.matches()) return sizes(source, m.group(2), n -> origin + m.group(1) + n + m.group(3),
                    2048, 1600, 1000, 700, 500, 300, 120);
            var list = KUWO_LIST.matcher(path);
            if (list.matches()) return sizes(source, list.group(2), n -> origin + list.group(1) + "_" + n + ".jpg",
                    1260, 700, 500, 300, 150);
        } else if (host.matches("p[0-9]+-luna\\.douyinpic\\.com")) {
            var m = SODA.matcher(path);
            if (m.matches()) return sizes(source, m.group(2), n -> origin + m.group(1) + n + ":" + n + ".png",
                    2048, 1600, 1200, 960, 640, 320);
        }
        return List.of(source);
    }

    private static List<String> sizes(String source, String supplied, IntFunction<String> format, int... sizes) {
        return sizes(source, supplied == null ? 0 : Integer.parseInt(supplied), format, sizes);
    }

    private static List<String> sizes(String source, int suppliedSize, IntFunction<String> format, int... sizes) {
        var urls = new LinkedHashSet<String>();
        for (int size : sizes) {
            if (suppliedSize >= size && suppliedSize <= 2048) urls.add(source);
            urls.add(format.apply(size));
        }
        urls.add(source);
        return List.copyOf(urls);
    }
}
