package indi.mopelotus.musichud.client.audio;

import static org.junit.jupiter.api.Assertions.*;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.audio.decoder.AudioDecoderFactory;
import java.nio.file.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioPlaybackInfoTest {
    @Test void reportsActualDecoderAndRetainsNoMutableResourceState(@TempDir Path directory) throws Exception {
        var path = directory.resolve("test.bin");
        try (var input = getClass().getResourceAsStream("/audio/pcm24-stereo.flac")) {
            assertNotNull(input);
            Files.copy(input, path);
        }
        var song = MusicDetail.fromTuneWeave(42, "netease:track:42", "track", "Song", 180000, Album.NONE, List.of());
        var resource = new MusicResourceInfo(42, "https://example.test/audio", 320000, Files.size(path),
                FormatType.MP3, "", Fee.UNSET, 0);
        resource.setQualityMetadata(Quality.HIRES, Quality.LOSSLESS);
        AudioPlaybackInfo info;
        try (var decoder = AudioDecoderFactory.open(path.toString(), FormatType.MP3, Map.of(), true)) {
            info = AudioPlaybackInfo.capture(song, resource, decoder);
            assertEquals(0, decoder.getPositionMillis(), "Reading metadata cannot consume playback samples");
        }
        resource.setQualityMetadata(Quality.NONE, Quality.NONE);
        assertEquals(42, info.musicId());
        assertEquals(FormatType.FLAC, info.format());
        assertEquals("java/flac", info.backend());
        assertEquals(Quality.HIRES, info.requestedQuality());
        assertEquals(Quality.LOSSLESS, info.actualQuality());
        assertEquals(180000, info.durationMillis());
        assertEquals(2, info.channels());
        assertEquals(32, info.bits());
        assertTrue(info.floating());
        assertFalse(info.downmixed());
    }
}
