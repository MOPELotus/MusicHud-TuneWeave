package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.playback.RadioLibrary;

import java.util.*;

public final class RadioImport {
    private RadioImport() {}

    public static List<RadioLibrary.Track> snapshot(Collection<MusicDetail> tracks) {
        List<RadioLibrary.Track> publicTracks = new ArrayList<>();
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
                publicTracks.add(new RadioLibrary.Track(id, ref, kind, track.getSourcePartRef(),
                        track.getName(), track.getDurationMillis()));
            } catch (IllegalArgumentException ignored) {
                // Unsupported local and account references are not portable.
            }
        }
        return List.copyOf(publicTracks);
    }
}
