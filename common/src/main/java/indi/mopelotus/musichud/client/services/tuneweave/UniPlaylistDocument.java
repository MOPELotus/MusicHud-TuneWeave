package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** File interchange with TuneWeave V1. Local artwork may also contain inline placeholders. */
public final class UniPlaylistDocument {
    static final int MAX_BYTES = 16 * 1024 * 1024;

    private UniPlaylistDocument() {}

    public static JsonObject read(InputStream stream) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Uni Playlist document is too large");
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
        return JsonParser.parseString(text.toString()).getAsJsonObject();
    }

    /** Takes ownership of an already normalized copy, never of a live database document. */
    static JsonObject portable(JsonObject document) {
        for (var entry : document.getAsJsonArray("items")) {
            var snapshot = entry.getAsJsonObject().getAsJsonObject("snapshot");
            var extensions = snapshot.getAsJsonObject("extensions");
            if (!extensions.has("available_qualities") || extensions.get("available_qualities").isJsonNull()) {
                extensions.add("available_qualities", new JsonArray());
            }
            String cover = TuneWeaveJson.string(snapshot, "cover_url", "");
            if (!cover.startsWith("https://") || cover.length() > 4096
                    || cover.getBytes(StandardCharsets.UTF_8).length > 4096
                    || cover.chars().anyMatch(Character::isISOControl)) {
                snapshot.add("cover_url", JsonNull.INSTANCE);
            }
        }
        return document;
    }
}
