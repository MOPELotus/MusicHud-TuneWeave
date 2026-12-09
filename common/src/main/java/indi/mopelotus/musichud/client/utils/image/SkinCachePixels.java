package indi.mopelotus.musichud.client.utils.image;

import net.minecraft.client.resources.SkinManager;
import net.minecraft.resources.Identifier;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.file.Path;

/** Read-only access to Minecraft's configured disk skin cache after its upload completes. */
public final class SkinCachePixels {
    private static final VarHandle CACHE;
    private static final VarHandle ROOT;
    static {
        try {
            var field = SkinManager.class.getDeclaredField("skinTextures");
            CACHE = MethodHandles.privateLookupIn(SkinManager.class, MethodHandles.lookup()).unreflectVarHandle(field);
            var type = field.getType();
            ROOT = MethodHandles.privateLookupIn(type, MethodHandles.lookup()).unreflectVarHandle(type.getDeclaredField("root"));
        } catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }
    private SkinCachePixels() {}
    public static Path path(SkinManager manager, Identifier skin) {
        return resolve((Path) ROOT.get(CACHE.get(manager)), skin.getNamespace(), skin.getPath());
    }
    static Path resolve(Path root, String namespace, String path) {
        if (!"minecraft".equals(namespace) || path == null || !path.matches("skins/[0-9a-f]{40}")) return null;
        String hash = path.substring(6);
        return root.resolve(hash.substring(0, 2)).resolve(hash);
    }
}
