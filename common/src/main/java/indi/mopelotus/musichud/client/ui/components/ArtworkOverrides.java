package indi.mopelotus.musichud.client.ui.components;

import java.util.ArrayList;
import java.util.Objects;

/** Detail routes may complete their artwork requests or detach in a different order. */
final class ArtworkOverrides {
    private record Entry(Object owner, String url) {}
    private final ArrayList<Entry> entries = new ArrayList<>();

    /** Reserve the route's position even before its cover arrives. Only detaching or popping releases it. */
    boolean set(Object owner, String url) {
        String before = currentOr(null);
        int index = 0;
        while (index < entries.size() && entries.get(index).owner != owner) index++;
        Entry entry = new Entry(owner, url == null || url.isBlank() ? null : url);
        if (index == entries.size()) entries.add(entry);
        else entries.set(index, entry);
        return !Objects.equals(before, currentOr(null));
    }

    boolean remove(Object owner) {
        String before = currentOr(null);
        entries.removeIf(entry -> entry.owner == owner);
        return !Objects.equals(before, currentOr(null));
    }

    String currentOr(String fallback) {
        for (Entry entry : entries.reversed()) {
            if (entry.url != null) return entry.url;
        }
        return fallback;
    }

    void clear() {
        entries.clear();
    }
}
