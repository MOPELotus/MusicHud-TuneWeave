package indi.mopelotus.musichud.client.ui.components;

import java.util.ArrayList;
import java.util.Objects;

/** Detail routes may complete their artwork requests or detach in a different order. */
final class ArtworkOverrides {
    private record Entry(Object owner, String url) {}
    private final ArrayList<Entry> entries = new ArrayList<>();

    /** Returns whether the currently visible artwork changed. */
    boolean set(Object owner, String url) {
        String before = currentOr(null);
        if (url == null || url.isBlank()) {
            entries.removeIf(entry -> entry.owner == owner);
        } else {
            int index = 0;
            while (index < entries.size() && entries.get(index).owner != owner) index++;
            if (index == entries.size()) entries.add(new Entry(owner, url));
            else entries.set(index, new Entry(owner, url));
        }
        return !Objects.equals(before, currentOr(null));
    }

    String currentOr(String fallback) {
        return entries.isEmpty() ? fallback : entries.getLast().url;
    }

    void clear() {
        entries.clear();
    }
}
