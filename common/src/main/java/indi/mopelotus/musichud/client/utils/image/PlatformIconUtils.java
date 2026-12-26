package indi.mopelotus.musichud.client.utils.image;

import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.BitmapFactory;
import icyllis.modernui.graphics.Image;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Loads the small branded SVGs as ModernUI textures once per client session. */
public final class PlatformIconUtils {
    private static final Map<IconKey, Image> CACHE = new HashMap<>();

    private PlatformIconUtils() {
    }

    public static synchronized Image image(TuneWeavePlatform platform, int pixelSize) {
        int rasterSize = Math.clamp(pixelSize, 16, 128);
        IconKey key = new IconKey(platform, rasterSize);
        Image cached = CACHE.get(key);
        if (cached != null) return cached;
        try {
            byte[] png = PlatformIconData.png(platform, rasterSize);
            if (png == null) return null;
            try (Bitmap bitmap = BitmapFactory.decodeByteArray(png, 0, png.length)) {
                Image result = ClientGraphicsResources.createImage(bitmap);
                CACHE.put(key, result);
                return result;
            }
        } catch (Exception error) {
            MusicHud.getLogger(PlatformIconUtils.class).warn("Failed to load {} platform icon", platform.apiName(), error);
            return null;
        }
    }

    static synchronized void clearCache() {
        CACHE.clear();
    }

    public static TuneWeavePlatform platform(MusicDetail detail) {
        if (detail == null || detail == MusicDetail.NONE) return null;
        TuneWeavePlatform fromReference = fromReference(detail.getSourceRef());
        if (fromReference != null) return fromReference;
        return "video".equals(detail.getSourceKind()) ? TuneWeavePlatform.BILIBILI : null;
    }

    public static TuneWeavePlatform fromReference(String reference) {
        if (reference == null) return null;
        if (reference.equals("account:favorites:bilibili")) return TuneWeavePlatform.BILIBILI;
        String favorites = "account:favorite_tracks:";
        if (reference.startsWith(favorites)) {
            String name = reference.substring(favorites.length());
            for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
                if (platform.apiName().equals(name)) return platform;
            }
            return null;
        }
        int separator = reference.indexOf(':');
        if (separator <= 0 || reference.substring(separator + 1).isBlank()) return null;
        String prefix = reference.substring(0, separator).trim().toLowerCase(java.util.Locale.ROOT);
        return switch (prefix) {
            case "netease", "163" -> TuneWeavePlatform.NETEASE;
            case "qq", "tencent" -> TuneWeavePlatform.QQ;
            case "bilibili", "bili" -> TuneWeavePlatform.BILIBILI;
            case "soda" -> TuneWeavePlatform.SODA;
            case "kugou" -> TuneWeavePlatform.KUGOU;
            case "kuwo" -> TuneWeavePlatform.KUWO;
            case "migu" -> TuneWeavePlatform.MIGU;
            default -> null;
        };
    }

    private record IconKey(TuneWeavePlatform platform, int pixelSize) {
    }
}
