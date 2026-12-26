package indi.mopelotus.musichud.client.ui.pages;

import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniItem;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** A local item id identifies an occurrence. Several occurrences can share one platform reference. */
final class UniPlaylistRows {
    private final Map<String, Long> ids = new HashMap<>();
    private final Map<MusicDetail, Integer> positions = new IdentityHashMap<>();
    private long nextId = 1;

    List<MusicDetail> replace(List<TuneWeaveUniItem> items) {
        positions.clear();
        List<MusicDetail> tracks = new ArrayList<>(items.size());
        for (TuneWeaveUniItem item : items) {
            long id = ids.computeIfAbsent(item.id(), ignored -> nextId++);
            var album = new Album(id, item.album(), item.coverUrl(), "", "", 0,
                    new ObservableSequencedSet<>(), new LinkedHashSet<>(), PusherInfo.EMPTY, "");
            var artists = item.artists().stream()
                    .map(name -> new Artist(0, name, "", 0, 0, "", List.of(), 0, "")).toList();
            MusicDetail preview = MusicDetail.fromTuneWeave(id, item.sourceRef(), item.kind(), item.title(),
                    Math.max(0, item.durationMillis()), album, artists);
            preview.setClientHostedUni(true);
            positions.put(preview, tracks.size());
            tracks.add(preview);
        }
        return tracks;
    }

    /** Search can reorder the visible window. Only the latest preview instance may edit the full list. */
    int position(MusicDetail track) {
        return positions.getOrDefault(track, -1);
    }
}
