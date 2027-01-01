package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.server.playback.RadioPlaylists;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RadioImportTest {
    @Test void portableUniTracksAreImportedWithoutOwnerOrPrivateResources() {
        var tracks = new ArrayList<MusicDetail>();
        for (String platform : List.of("qq", "netease", "bilibili", "kuwo", "kugou", "migu", "soda")) {
            var item = MusicDetail.fromTuneWeave(99, platform + ":71", "track", "Public", 60000, Album.NONE, List.of());
            item.setClientHostedUni(true);
            item.setPusherInfo(new PusherInfo(UUID.randomUUID(), "private-owner"));
            tracks.add(item);
        }
        var cloud = MusicDetail.fromTuneWeave(98, "netease:43", "track", "private-cloud", 60000, Album.NONE, List.of());
        cloud.setCloudSource(true);
        tracks.add(cloud);
        tracks.add(MusicDetail.fromTuneWeave(97, "qq:https://example.invalid", "track", "private-url", 60000, Album.NONE, List.of()));
        var items = RadioImport.snapshot(tracks);
        assertEquals(7, items.size());
        assertFalse(RadioPlaylists.encode(items).contains("private"));
        for (int i = 0; i < 7; i++) {
            var item = items.get(i);
            assertEquals(tracks.get(i).getSourceRef(), item.ref());
            assertEquals(TuneWeaveIdentity.stableId(TuneWeaveReference.platform(item.ref()),
                    "track:" + item.ref()), item.id());
        }
        assertTrue(RadioImport.snapshot(List.of(cloud)).isEmpty());
    }
}
