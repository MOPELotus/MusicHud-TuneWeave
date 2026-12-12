package indi.mopelotus.musichud.beans.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Immutable preference order. The legacy HIGHER wire value shares a row with EX_HIGH. */
public record QualityPriority(List<Quality> order, List<Quality> disabled) {
    public QualityPriority {
        LinkedHashSet<Quality> all = normalize(order);
        all.addAll(Quality.selectable());
        order = List.copyOf(all);
        LinkedHashSet<Quality> off = normalize(disabled);
        if (off.containsAll(all)) off.remove(order.getFirst());
        disabled = List.copyOf(off);
    }

    private static LinkedHashSet<Quality> normalize(List<Quality> values) {
        LinkedHashSet<Quality> result = new LinkedHashSet<>();
        if (values != null) {
            for (Quality q : values) {
                if (q != null && q != Quality.NONE) result.add(q.canonical());
            }
        }
        return result;
    }

    public static QualityPriority orderFromLegacy(Quality legacy) {
        List<Quality> enabled = new ArrayList<>();
        if (legacy != null && legacy != Quality.NONE) enabled.add(legacy.canonical());
        enabled.addAll(List.of(Quality.LOSSLESS, Quality.EX_HIGH, Quality.STANDARD));
        List<Quality> off = new ArrayList<>(Quality.selectable());
        off.removeAll(enabled);
        return new QualityPriority(enabled, off);
    }

    public List<Quality> enabledOrder() {
        return order.stream().filter(q -> !disabled.contains(q)).toList();
    }

    public Quality first() {
        return order.stream().filter(q -> !disabled.contains(q)).findFirst().orElseThrow();
    }

    public static String toJson(List<Quality> values) {
        JsonArray array = new JsonArray();
        values.forEach(q -> array.add(q.name()));
        return array.toString();
    }

    public static QualityPriority read(String orderJson, String disabledJson, Quality legacy) {
        try {
            List<Quality> order = parse(orderJson);
            if (order.isEmpty()) return orderFromLegacy(legacy);
            return new QualityPriority(order, parse(disabledJson));
        } catch (IllegalArgumentException | com.google.gson.JsonParseException invalid) {
            return orderFromLegacy(legacy);
        }
    }

    private static List<Quality> parse(String json) {
        if (json == null || json.isBlank() || json.length() > 1024) throw new IllegalArgumentException();
        JsonElement document = JsonParser.parseString(json);
        if (!document.isJsonArray()) throw new IllegalArgumentException();
        List<Quality> result = new ArrayList<>();
        for (JsonElement item : document.getAsJsonArray()) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
            Quality quality = Quality.valueOf(item.getAsString());
            if (quality != Quality.NONE) result.add(quality);
        }
        return result;
    }
}
