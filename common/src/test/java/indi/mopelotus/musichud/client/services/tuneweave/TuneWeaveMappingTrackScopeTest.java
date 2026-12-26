package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonObject;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.AccountScope;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.collections.ItemMapping;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TuneWeaveMappingTrackScopeTest {
    @Test
    void scopedTrackIndexContainsOnlyPlayableTracks() {
        var session = new TuneWeaveSession(TuneWeavePlatform.QQ, "u", "U", "", true);
        var mapper = new TuneWeaveEntityMapper(platform -> session);
        var raw = new JsonObject();
        raw.addProperty("ref", "qq:track:1");
        raw.addProperty("name", "partial");
        raw.addProperty("duration_ms", 0);
        mapper.toTrack(TuneWeavePlatform.QQ, raw);
        assertNull(mapper.track(AccountScope.fromSession(session), "qq:track:1"));
        raw.addProperty("duration_ms", 1000);
        MusicDetail complete = mapper.toTrack(TuneWeavePlatform.QQ, raw);
        assertSame(complete, mapper.track(AccountScope.fromSession(session), "qq:track:1"));
    }

    @Test void aMixedResponseCannotOverwriteAnotherPlatformsTrackOrPlaylist() {
        var mapper = new TuneWeaveEntityMapper(platform -> new TuneWeaveSession(platform, "u", "U", "", true));
        var qq = TuneWeavePlatform.QQ;
        var netease = TuneWeavePlatform.NETEASE;
        var scope = mapper.accountScope(qq);
        var original = item("qq:42", "Original");
        var track = mapper.toTrack(qq, original);
        var playlist = mapper.toPlaylist(qq, original);
        var page = List.of(item("qq:42", "Wrong provider"), item("netease:1", "Valid"));

        var tracks = ItemMapping.map("track page", page, value -> mapper.toTrack(netease, value));
        var playlists = ItemMapping.map("playlist page", page, value -> mapper.toPlaylist(netease, value));

        assertSame(track, mapper.track(scope, "qq:42"));
        assertSame(playlist, mapper.playlist(scope, "qq:42"));
        assertEquals(List.of("netease:1"), tracks.stream().map(MusicDetail::getSourceRef).toList());
        assertEquals(List.of("netease:1"), playlists.stream().map(p -> p.getSourceRef()).toList());
    }

    @Test void onlyMatchingPlatformReferencesCanPopulateCollectionAndMediaCaches() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        for (var platform : TuneWeavePlatform.values()) {
            String prefix = platform.apiName() + ":";
            String other = platform == TuneWeavePlatform.QQ ? "netease:1" : "qq:1";
            for (String ref : List.of(other, prefix, prefix + "   ", "unsupported:1")) {
                var raw = item(ref, "Wrong platform or missing ID");
                assertThrows(IllegalArgumentException.class, () -> mapper.toAlbum(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toArtist(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toPlaylist(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toTrack(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toVideoTrack(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toVideoInfo(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toCloudTrack(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toPodcast(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toPodcastEpisode(platform, raw));
                assertThrows(IllegalArgumentException.class, () -> mapper.toRadioStation(platform, raw, ""));
            }
            var alias = "account:favorite_tracks:" + platform.apiName();
            assertEquals(alias, mapper.toPlaylist(platform, item(alias, "Favorites")).getSourceRef());
            String nested = prefix + "album:123";
            assertEquals(nested, mapper.toAlbum(platform, item(nested, "Album")).getSourceRef());
        }
    }

    private static JsonObject item(String ref, String name) {
        var raw = new JsonObject();
        raw.addProperty("ref", ref);
        raw.addProperty("name", name);
        raw.addProperty("duration_ms", 1000);
        return raw;
    }
}
