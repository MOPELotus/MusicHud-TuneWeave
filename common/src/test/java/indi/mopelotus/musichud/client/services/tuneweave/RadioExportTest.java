package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.server.playback.RadioSchedule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RadioExportTest {
    @Test void portableUniTracksAreExportedWithoutOwnerOrPrivateResources(@TempDir Path dir) throws Exception {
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
        var export = RadioExport.write(dir, tracks);
        assertEquals(7, export.count());
        assertFalse(Files.readString(export.file()).contains("private"));
        Files.writeString(dir.resolve("radio.json"), """
                {"enabled":true,"programs":[{"name":"Test","file":"%s"}]}
                """.formatted(export.file().getFileName()));
        var cursor = RadioSchedule.reload(dir, null).new Cursor();
        for (int i = 0; i < 7; i++) {
            var item = cursor.at(i * 60000L).track();
            assertEquals(tracks.get(i).getSourceRef(), item.getSourceRef());
            assertEquals(TuneWeaveIdentity.stableId(TuneWeaveReference.platform(item.getSourceRef()),
                    "track:" + item.getSourceRef()), item.getId());
            assertFalse(item.isClientHostedUni());
            assertFalse(item.isCloudSource());
        }
        assertThrows(IllegalArgumentException.class, () -> RadioExport.write(dir, List.of(cloud)));
    }
}
