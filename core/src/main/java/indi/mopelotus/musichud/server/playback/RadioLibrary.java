package indi.mopelotus.musichud.server.playback;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import indi.mopelotus.musichud.beans.music.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** A portable list of public track selectors. Never serialize the provider response or player. */
public final class RadioLibrary {
    static final Gson JSON = new GsonBuilder().create();
    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final Pattern REF = Pattern.compile("[a-zA-Z0-9_-]+:[a-zA-Z0-9_.~:+-]+");
    public static final UUID STATION = new UUID(0, 1);

    private RadioLibrary() {}

    record Track(long id, String ref, String kind, String part, String name, int durationMs) {
        Track {
            if (kind == null) kind = "track";
            if (part == null) part = "";
            if (id <= 0 || name == null || name.isBlank() || name.length() > 500 || name.chars().anyMatch(Character::isISOControl)
                    || durationMs < 1000 || durationMs > 86_400_000
                    || !Set.of("track", "video", "podcast_episode").contains(kind)
                    || ref == null || ref.length() > 512 || !REF.matcher(ref).matches()
                    || ref.matches("(?i).+:(cloud|cloudlist|private|account|uni)(:.*)?")
                    || part.length() > 512 || !part.matches("[a-zA-Z0-9_.~:+-]*")) {
                throw new IllegalArgumentException("Invalid public radio track");
            }
        }

        MusicDetail detail(String station) {
            MusicDetail track = MusicDetail.fromTuneWeave(id, ref, kind, name, durationMs, Album.NONE, List.of());
            track.setSourcePartRef(part);
            track.setPusherInfo(new PusherInfo(STATION, station));
            return track.withPlaybackSource(new PlaybackSource("", "playlist", station, "", "SEQUENTIAL"));
        }
    }

    public record Export(Path file, int count) {}

    public static Export export(Path directory, Collection<MusicDetail> tracks) throws IOException {
        List<Track> result = new ArrayList<>();
        for (MusicDetail track : tracks) {
            if (track.isCloudSource() || track.isClientHostedUni()) continue;
            try {
                result.add(new Track(track.getId(), track.getSourceRef(), track.getSourceKind(),
                        track.getSourcePartRef(), track.getName(), track.getDurationMillis()));
            } catch (IllegalArgumentException ignored) {
                // The UI reports how many public entries were actually exported.
            }
        }
        if (result.isEmpty() || result.size() > 10000) throw new IllegalArgumentException("Invalid radio list size");
        byte[] bytes = JSON.toJson(result).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Radio list too large");
        Files.createDirectories(directory);
        Path file = directory.resolve("tracks-" + UUID.randomUUID() + ".json");
        Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        return new Export(file, result.size());
    }
}
