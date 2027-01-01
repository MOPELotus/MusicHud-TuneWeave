package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonParser;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QqReleaseDateTest {
    private final TuneWeaveEntityMapper mapper = new TuneWeaveEntityMapper(ignored -> null);

    @Test void preservesYearAndAlbumProvenance() {
        var json = JsonParser.parseString("""
                {"ref":"qq:123","name":"QA","extensions":{"published_at":"2024","published_at_source":"album"},
                 "album":{"ref":"qq:456","name":"Album","published_at":"2024-02-29"}}
                """).getAsJsonObject();
        var track = mapper.toTrack(TuneWeavePlatform.QQ, json);
        assertEquals("2024", track.getReleaseDate());
        assertTrue(track.isAlbumReleaseDate());
        assertEquals("2024-02-29", track.getAlbum().shallowCopyBriefInfo().getReleaseDate());
        json.getAsJsonObject("extensions").remove("published_at_source");
        json.getAsJsonObject("extensions").addProperty("published_at", "2024-02-01");
        var single = mapper.toTrack(TuneWeavePlatform.QQ, json);
        assertEquals("2024-02-01", single.getReleaseDate());
        assertFalse(single.isAlbumReleaseDate());
    }

    @Test void ignoresMissingOrMalformedMetadata() {
        var json = JsonParser.parseString("""
                {"ref":"qq:123","name":"QA","extensions":{}}
                """).getAsJsonObject();
        assertEquals("", mapper.toTrack(TuneWeavePlatform.QQ, json).getReleaseDate());
        for (String value : new String[]{"2023-02-29", "2026-13-01", "0000", "2024-01", "2025\nextra"}) {
            json.getAsJsonObject("extensions").addProperty("published_at", value);
            assertEquals("", mapper.toTrack(TuneWeavePlatform.QQ, json).getReleaseDate());
        }
        json.getAsJsonObject("extensions").addProperty("published_at", "2024");
        json.getAsJsonObject("extensions").add("published_at_source", new com.google.gson.JsonObject());
        assertEquals("", mapper.toTrack(TuneWeavePlatform.QQ, json).getReleaseDate());
        json.getAsJsonObject("extensions").remove("published_at_source");
        json.getAsJsonObject("extensions").addProperty("published_at", 2024);
        assertEquals("", mapper.toTrack(TuneWeavePlatform.QQ, json).getReleaseDate());
    }
}
