package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import indi.mopelotus.musichud.client.services.music.AccountScope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TuneWeaveMappingTest {
    @Test
    void albumSummaryWithoutReferenceKeepsItsOwnNameAndCover() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var track = JsonParser.parseString("""
                {"ref":"netease:1","name":"Track","artists":["Artist"],"cover_url":"https://example.test/track",
                 "album":{"ref":null,"name":"Album","cover_url":" http://example.test/album "}}
                """).getAsJsonObject();
        var album = mapper.toTrack(TuneWeavePlatform.NETEASE, track).getAlbum();
        assertEquals("Album", album.getName());
        assertEquals("Artist", album.getArtists().getFirst().getName());
        assertEquals("https://example.test/album", album.getPicUrl());
        assertEquals("", album.getSourceRef());
        assertFalse(mapper.hasAlbum(album.getId()));
        assertEquals("", Album.NONE.getPicUrl());

        var summary = track.getAsJsonObject("album");
        summary.remove("ref");
        summary.addProperty("name", " ");
        summary.addProperty("cover_url", MusicHud.ICON_BASE64);
        album = mapper.toTrack(TuneWeavePlatform.NETEASE, track).getAlbum();
        assertEquals("Track", album.getName());
        assertEquals("https://example.test/track", album.getPicUrl());
    }

    @Test
    void trackArtworkStaysLocalToTheTrackAndPreservesReferencedAlbumMetadata() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var track = JsonParser.parseString("""
                {"ref":"qq:1","snapshot":{"cover_url":"http://example.test/one"},
                 "album":{"ref":"qq:42","name":"Album","kind":"EP","track_count":3,"company":"Label",
                          "aliases":["Alias"],"description":"Description","artists":[{"name":"Singer"}],
                          "cover_url":" "}}
                """).getAsJsonObject();
        var first = mapper.toTrack(TuneWeavePlatform.QQ, track).getAlbum();
        assertEquals("https://example.test/one", first.getPicUrl());
        assertEquals("qq:42", first.getSourceRef());
        assertEquals("Album", first.getName());
        assertEquals("EP", first.getType());
        assertEquals("Label", first.getCompany());
        assertEquals(3, first.getMusicTrackCount());
        assertEquals(List.of("Alias"), first.getAlias());
        assertEquals("Description", first.getDescription());
        assertEquals("Singer", first.getArtists().getFirst().getName());
        assertEquals(" ", track.getAsJsonObject("album").get("cover_url").getAsString());
        assertEquals("", mapper.album(first.getId()).getPicUrl());

        var detail = mapper.toAlbum(TuneWeavePlatform.QQ, JsonParser.parseString("""
                {"ref":"qq:42","cover_url":"https://example.test/detail","description":"Full album"}
                """).getAsJsonObject());
        track.addProperty("ref", "qq:2");
        track.addProperty("cover_url", "https://example.test/two");
        var second = mapper.toTrack(TuneWeavePlatform.QQ, track).getAlbum();
        assertEquals(first.getId(), second.getId());
        assertEquals("https://example.test/two", second.getPicUrl());
        assertEquals("https://example.test/one", first.getPicUrl());
        assertSame(detail, mapper.album(first.getId()));
        assertEquals("https://example.test/detail", detail.getPicUrl());
    }

    @Test
    void missingAndMalformedArtworkDoesNotOverridePlatformChecks() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var track = JsonParser.parseString("""
                {"ref":"qq:1","album":{"ref":"qq:7","cover_url":{},"pic_url":null,"pic":"   "}}
                """).getAsJsonObject();
        assertEquals("", mapper.toTrack(TuneWeavePlatform.QQ, track).getAlbum().getPicUrl());
        track.addProperty("cover_pic_url", "http://example.test/cover");
        assertEquals("https://example.test/cover", mapper.toTrack(TuneWeavePlatform.QQ, track).getAlbum().getPicUrl());
        for (String invalid : List.of("netease:7", "qq:", "qq:" + "x".repeat(510))) {
            track.getAsJsonObject("album").addProperty("ref", invalid);
            assertThrows(IllegalArgumentException.class, () -> mapper.toTrack(TuneWeavePlatform.QQ, track));
        }
        var artist = JsonParser.parseString("""
                {"ref":"qq:1","avatar_url":" ","cover_url":"http://example.test/portrait"}
                """).getAsJsonObject();
        assertEquals("https://example.test/portrait", mapper.toArtist(TuneWeavePlatform.QQ, artist).getAvatarUrl());
    }

    @Test
    void collectionDescriptionsAndAliasesAreClientDisplayMetadata() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var raw = new JsonObject();
        raw.addProperty("ref", "qq:playlist:42");
        raw.addProperty("description", "A playlist description");
        raw.addProperty("play_count", 5_000_000_000L);
        Playlist playlist = mapper.toPlaylist(TuneWeavePlatform.QQ, raw);
        assertEquals("A playlist description", playlist.getDescription());
        assertEquals(5_000_000_000L, playlist.getDisplayPlayedCount());
        assertEquals(Integer.MAX_VALUE, playlist.getPlayedCount());
        assertEquals(5_000_000_000L, playlist.copyWithPusherInfo(playlist.getPusherInfo()).getDisplayPlayedCount());
        assertEquals(playlist.getDescription(), playlist.copyWithPusherInfo(playlist.getPusherInfo()).getDescription());
        playlist.setPrivacy(indi.mopelotus.musichud.beans.music.Privacy.PRIVATE);
        assertEquals("", playlist.copyWithSensitiveErased().getDescription());
        raw.addProperty("ref", "qq:album:42");
        JsonArray aliases = new JsonArray();
        aliases.add("Alias"); aliases.add(JsonNull.INSTANCE); aliases.add(42); aliases.add(new JsonObject());
        raw.add("aliases", aliases);
        var album = mapper.toAlbum(TuneWeavePlatform.QQ, raw);
        assertEquals(List.of("Alias"), album.getAlias());
        assertEquals("A playlist description", album.getDescription());
        assertEquals(album.getDescription(), album.copyWithPusherInfo(album.getPusherInfo()).getDescription());
        assertEquals(album.getAlias(), album.shallowCopyBriefInfo().getAlias());
        assertThrows(UnsupportedOperationException.class, () -> album.getAlias().add("mutation"));
    }

    @Test void playlistPresentationUsesNormalizedExtensionsAndKeepsPersonalizationLocal() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var raw = com.google.gson.JsonParser.parseString("{\"ref\":\"netease:42\",\"extensions\":{\"play_count\":5000000000,\"special_type\":100}}").getAsJsonObject();
        var playlist = mapper.toPlaylist(TuneWeavePlatform.NETEASE, raw);
        assertTrue(playlist.isPersonalized());
        assertEquals(5_000_000_000L, playlist.getDisplayPlayedCount());
        assertTrue(playlist.copyWithPusherInfo(playlist.getPusherInfo()).isPersonalized());
        assertTrue(playlist.getNameI18nKey().endsWith("recommendlist"));
        playlist.setPrivacy(indi.mopelotus.musichud.beans.music.Privacy.PRIVATE);
        org.junit.jupiter.api.Assertions.assertFalse(playlist.copyWithSensitiveErased().isPersonalized());
        raw.addProperty("ref", "qq:42");
        org.junit.jupiter.api.Assertions.assertFalse(mapper.toPlaylist(TuneWeavePlatform.QQ, raw).isPersonalized());
        raw.addProperty("ref", "netease:42");
        for (String malformed : List.of("null", "{}", "[]", "true", "100.5", "\"invalid\"")) {
            var metadata = raw.getAsJsonObject("extensions");
            metadata.add("special_type", com.google.gson.JsonParser.parseString(malformed));
            metadata.add("play_count", com.google.gson.JsonParser.parseString(malformed));
            var mapped = mapper.toPlaylist(TuneWeavePlatform.NETEASE, raw);
            org.junit.jupiter.api.Assertions.assertFalse(mapped.isPersonalized());
            assertEquals(0, mapped.getDisplayPlayedCount());
        }
    }

    @Test
    void stableIdsAreDeterministicAndPlatformScoped() {
        long netease = TuneWeaveIdentity.stableId(TuneWeavePlatform.NETEASE, "track:123");

        assertEquals(netease,
                TuneWeaveIdentity.stableId(TuneWeavePlatform.NETEASE, "track:123"));
        assertNotEquals(netease,
                TuneWeaveIdentity.stableId(TuneWeavePlatform.QQ, "track:123"));
    }

    @Test
    void referencesPreserveFavoriteAliasesAndProviderIds() {
        assertEquals(TuneWeavePlatform.BILIBILI,
                TuneWeaveReference.platform("bilibili:video:BV1example"));
        assertEquals(TuneWeavePlatform.QQ,
                TuneWeaveReference.platformOrDefault(
                        "account:favorite_tracks:qq", TuneWeavePlatform.NETEASE));
        assertEquals(TuneWeavePlatform.NETEASE,
                TuneWeaveReference.platformOrDefault("123", TuneWeavePlatform.NETEASE));
        assertEquals("cloud:123", TuneWeaveReference.id("netease:cloud:123"));
        assertThrows(IllegalArgumentException.class, () -> TuneWeaveReference.platform("missing"));
    }

    @Test
    void snapshotMergeKeepsExplicitFieldsAndFillsMissingFields() {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("title", "snapshot title");
        snapshot.addProperty("cover_url", "http://example.test/cover.jpg");
        JsonObject source = new JsonObject();
        source.addProperty("title", "explicit title");
        source.add("cover_url", JsonNull.INSTANCE);
        source.add("snapshot", snapshot);

        JsonObject merged = TuneWeaveJson.mergeSnapshot(source);

        assertEquals("explicit title", TuneWeaveJson.string(merged, "title"));
        assertEquals("https://example.test/cover.jpg",
                TuneWeaveJson.imageUrl(merged, "cover_url"));
    }

    @Test
    void listEnvelopeParsingAcceptsItemsAndDropsBlankStrings() {
        JsonArray items = new JsonArray();
        items.add("first");
        items.add("");
        items.add(JsonNull.INSTANCE);
        items.add("second");
        JsonObject envelope = new JsonObject();
        envelope.add("items", items);

        assertEquals(4, TuneWeaveJson.elements(envelope).size());
        assertEquals(List.of("first", "second"), TuneWeaveJson.stringList(items));
    }

    @Test
    void cloudMappingPreservesOwnerScopedSelector() {
        JsonObject track = new JsonObject();
        track.addProperty("ref", "netease:track:42");
        track.addProperty("name", "Cloud track");
        track.addProperty("duration_ms", 60_000);
        JsonObject cloud = new JsonObject();
        cloud.addProperty("ref", "netease:cloud:42");
        cloud.add("track", track);

        TuneWeaveCloudTrack mapped = new TuneWeaveEntityMapper(platform -> null)
                .toCloudTrack(TuneWeavePlatform.NETEASE, cloud);

        assertEquals("netease:cloud:42", mapped.track().getSourcePartRef());
        assertTrue(mapped.track().isCloudSource());
    }

    @Test
    void trackMappingKeepsSourceIdentityForDisplayAndPublicPlayback() {
        JsonObject track = new JsonObject();
        track.addProperty("ref", "qq:track:42");
        track.addProperty("kind", "track");
        track.addProperty("title", "Source title");
        track.addProperty("duration_ms", 60_000);
        MusicDetail mapped = new TuneWeaveEntityMapper(platform -> null)
                .toTrack(TuneWeavePlatform.QQ, track);

        assertEquals("qq:track:42", mapped.getSourceRef());
        assertEquals("track", mapped.getSourceKind());
        assertEquals("Source title", mapped.getName());
    }

    @Test
    void sourceReferenceSelectsCorrectPlatformIconIncludingAliases() {
        MusicDetail qq = MusicDetail.fromTuneWeave(1, "tencent:track:42", "track", "QQ", 1,
                indi.mopelotus.musichud.beans.music.Album.NONE, List.of());
        MusicDetail bili = MusicDetail.fromTuneWeave(2, "bili:video:BV1", "video", "Bili", 1,
                indi.mopelotus.musichud.beans.music.Album.NONE, List.of());
        assertEquals(TuneWeavePlatform.QQ, PlatformIconUtils.platform(qq));
        assertEquals(TuneWeavePlatform.BILIBILI, PlatformIconUtils.platform(bili));
        assertEquals(null, PlatformIconUtils.platform(MusicDetail.NONE));
    }

    @Test
    void mapperKeepsSameReferenceSeparatedByAccountScope() {
        AtomicReference<TuneWeaveSession> session = new AtomicReference<>(
                new TuneWeaveSession(TuneWeavePlatform.QQ, "user-a", "A", "", true));
        TuneWeaveEntityMapper mapper = new TuneWeaveEntityMapper(platform -> session.get());
        JsonObject raw = new JsonObject();
        raw.addProperty("ref", "qq:playlist:42");
        raw.addProperty("name", "A list");
        Playlist first = mapper.toPlaylist(TuneWeavePlatform.QQ, raw);
        session.set(new TuneWeaveSession(TuneWeavePlatform.QQ, "user-b", "B", "", true));
        raw.addProperty("name", "B list");
        Playlist second = mapper.toPlaylist(TuneWeavePlatform.QQ, raw);
        assertEquals("A list", mapper.playlist(AccountScope.fromSession(new TuneWeaveSession(
                TuneWeavePlatform.QQ, "user-a", "A", "", true)), "qq:playlist:42").getName());
        assertEquals("B list", mapper.playlist(AccountScope.fromSession(session.get()), "qq:playlist:42").getName());
        assertEquals(first.getId(), second.getId());
    }

    @Test
    void mapperSeparatesAlbumAndArtistReferencesByAccountScope() {
        AtomicReference<TuneWeaveSession> session = new AtomicReference<>(
                new TuneWeaveSession(TuneWeavePlatform.QQ, "a", "A", "", true));
        TuneWeaveEntityMapper mapper = new TuneWeaveEntityMapper(platform -> session.get());
        JsonObject album = new JsonObject(); album.addProperty("ref", "qq:album:1"); album.addProperty("name", "A album");
        JsonObject artist = new JsonObject(); artist.addProperty("ref", "qq:artist:1"); artist.addProperty("name", "A artist");
        mapper.toAlbum(TuneWeavePlatform.QQ, album); mapper.toArtist(TuneWeavePlatform.QQ, artist);
        AccountScope first = AccountScope.fromSession(session.get());
        session.set(new TuneWeaveSession(TuneWeavePlatform.QQ, "b", "B", "", true));
        album.addProperty("name", "B album"); artist.addProperty("name", "B artist");
        mapper.toAlbum(TuneWeavePlatform.QQ, album); mapper.toArtist(TuneWeavePlatform.QQ, artist);
        assertEquals("A album", mapper.album(first, "qq:album:1").getName());
        assertEquals("B album", mapper.album(AccountScope.fromSession(session.get()), "qq:album:1").getName());
        assertEquals("A artist", mapper.artist(first, "qq:artist:1").getName());
        assertEquals("B artist", mapper.artist(AccountScope.fromSession(session.get()), "qq:artist:1").getName());
    }

    @Test
    void mapperUsesAnonymousScopeWhenSessionIsMissing() {
        TuneWeaveEntityMapper mapper = new TuneWeaveEntityMapper(platform -> null);
        JsonObject raw = new JsonObject();
        raw.addProperty("ref", "qq:playlist:missing-session");
        raw.addProperty("name", "Anonymous list");
        Playlist playlist = mapper.toPlaylist(TuneWeavePlatform.QQ, raw);
        assertSame(playlist, mapper.playlist(AccountScope.ANONYMOUS, "qq:playlist:missing-session"));
    }

    @Test
    void accountPageDeduplicationRuleKeepsFirstReference() {
        JsonObject first = new JsonObject(); first.addProperty("ref", "qq:playlist:1"); first.addProperty("name", "first");
        JsonObject duplicate = new JsonObject(); duplicate.addProperty("ref", "qq:playlist:1"); duplicate.addProperty("name", "duplicate");
        java.util.LinkedHashMap<String, JsonObject> unique = new java.util.LinkedHashMap<>();
        for (JsonObject value : List.of(first, duplicate)) unique.putIfAbsent(value.get("ref").getAsString(), value);
        assertEquals("first", unique.get("qq:playlist:1").get("name").getAsString());
        assertEquals(1, unique.size());
    }
    @Test void trackAliasesAndTranslationsIgnoreMalformedValuesAndStayImmutable() {
        var mapper = new TuneWeaveEntityMapper(platform -> null);
        var raw = new JsonObject();
        raw.addProperty("ref", "qq:track:42");
        var names = new JsonArray();
        names.add("Alias"); names.add(42); names.add(JsonNull.INSTANCE); names.add(" "); names.add(new JsonObject());
        raw.add("aliases", names);
        var translations = new JsonArray();
        translations.add("译名"); translations.add(false);
        raw.add("translations", translations);
        MusicDetail track = mapper.toTrack(TuneWeavePlatform.QQ, raw);
        assertEquals(List.of("Alias"), track.getAlias());
        assertEquals(List.of("译名"), track.getTranslations());
        assertThrows(UnsupportedOperationException.class, () -> track.getAlias().clear());
        names.add("Later");
        assertEquals(List.of("Alias"), track.getAlias());
        raw.addProperty("ref", "qq:track:43");
        raw.addProperty("aliases", "not an array");
        raw.add("translations", JsonNull.INSTANCE);
        MusicDetail malformed = mapper.toTrack(TuneWeavePlatform.QQ, raw);
        assertTrue(malformed.getAlias().isEmpty());
        assertTrue(malformed.getTranslations().isEmpty());
    }
}
