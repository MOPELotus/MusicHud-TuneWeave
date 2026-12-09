package indi.mopelotus.musichud.client.utils.image;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SkinCachePixelsTest {
    @Test void resolvesOnlyMinecraftSkinHashesInsideConfiguredCache() {
        var root = Path.of("configured-assets", "skins");
        var hash = "ab" + "0".repeat(38);
        assertEquals(root.resolve("ab").resolve(hash), SkinCachePixels.resolve(root, "minecraft", "skins/" + hash));
        for (String path : new String[]{"skins/../../secret", "skins/" + "a".repeat(39), "skins/" + "a".repeat(41),
                "skins/" + "A".repeat(40), "capes/" + hash, "skins/" + hash + "/extra", ""})
            assertNull(SkinCachePixels.resolve(root, "minecraft", path));
        assertNull(SkinCachePixels.resolve(root, "untrusted", "skins/" + hash));
        assertNull(SkinCachePixels.resolve(root, "minecraft", null));
    }
}
