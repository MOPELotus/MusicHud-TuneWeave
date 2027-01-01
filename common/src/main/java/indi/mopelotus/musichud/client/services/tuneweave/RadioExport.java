package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.playback.RadioLibrary;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

public final class RadioExport {
    private RadioExport() {}

    public static RadioLibrary.Export write(Path directory, Collection<MusicDetail> tracks) throws IOException {
        List<MusicDetail> publicTracks = new ArrayList<>();
        for (MusicDetail track : tracks) {
            if (track.isCloudSource()) continue;
            String ref = track.getSourceRef();
            String kind = track.getSourceKind();
            String prefix = switch (kind) {
                case "track", "video" -> kind + ":";
                case "podcast_episode" -> "podcast-episode:";
                default -> null;
            };
            if (prefix == null) continue;
            try {
                // Uni row identifiers are private to the library. Use the underlying public entity.
                var platform = TuneWeaveReference.platform(ref);
                long id = TuneWeaveIdentity.stableId(platform, prefix + ref);
                MusicDetail copy = MusicDetail.fromTuneWeave(id, ref, kind, track.getName(),
                        track.getDurationMillis(), Album.NONE, List.of());
                copy.setSourcePartRef(track.getSourcePartRef());
                publicTracks.add(copy);
            } catch (IllegalArgumentException ignored) {
                // Unsupported local and account references are not portable.
            }
        }
        return RadioLibrary.export(directory, publicTracks);
    }
}
