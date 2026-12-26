package indi.mopelotus.musichud.client.audio;

import static org.junit.jupiter.api.Assertions.*;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.audio.decoder.AudioDecoderFactory;
import indi.mopelotus.musichud.client.audio.info.AudioStreamInfo;
import indi.mopelotus.musichud.client.audio.info.QualityEstimator;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Arrays;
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
        assertEquals(FormatType.FLAC, info.stream().container());
        assertEquals("java/flac", info.backend());
        assertEquals(Quality.HIRES, info.requestedQuality());
        assertEquals(Quality.LOSSLESS, info.reportedQuality());
        assertEquals(Quality.HIRES, info.estimatedQuality());
        assertEquals(Quality.LOSSLESS, info.effectiveQuality());
        assertEquals("netease", info.source());
        assertEquals(FormatType.MP3, info.reportedType());
        assertEquals(24, info.stream().bitsPerSample());
        assertEquals(180000, info.durationMillis());
        assertEquals(2, info.output().channels());
        assertEquals(32, info.output().bitsPerSample());
        assertTrue(info.output().float32());
        assertFalse(info.output().downmixed());
    }

    private byte[] tone(String extension) throws Exception {
        try (var in = getClass().getResourceAsStream("/javaaudio/tone." + extension)) {
            assertNotNull(in);
            return in.readAllBytes();
        }
    }

    private AudioStreamInfo inspect(Path path, byte[] bytes) throws Exception {
        Files.write(path, bytes);
        try (var decoder = AudioDecoderFactory.open(path.toString(), FormatType.AUTO, Map.of(), true)) {
            var stream = decoder.getStreamInfo();
            assertEquals(0, decoder.getPositionMillis());
            return stream;
        }
    }

    @Test void mp3UsesAudioFramesAndGaplessDurationAcrossSeek(@TempDir Path directory) throws Exception {
        var path = Files.write(directory.resolve("tone.mp3"), tone("mp3"));
        try (var decoder = AudioDecoderFactory.open(path.toString(), FormatType.FLAC, Map.of(), true)) {
            var stream = decoder.getStreamInfo();
            assertEquals(FormatType.MP3, stream.container());
            assertTrue(stream.bitrateModeKnown());
            assertFalse(stream.variableBitrate());
            assertEquals(128_000, stream.bitrateBps(), "The Info tag frame alone is 64 kbps");
            assertEquals(5_760, stream.totalSamples());
            assertEquals(120, stream.durationMs());
            assertEquals(0, stream.bitsPerSample());
            assertEquals(Quality.STANDARD, QualityEstimator.estimate(stream));
            assertEquals(0, decoder.getPositionMillis());
            assertTrue(decoder.seekToMillis(50));
            assertEquals(stream, decoder.getStreamInfo());
        }
    }

    @Test void mp3UnknownAndMalformedCountersAreNotGuessed(@TempDir Path directory) throws Exception {
        byte[] mp3 = tone("mp3");
        // This fixture starts with 45 bytes of ID3 and a 192-byte MPEG metadata frame.
        var header = ByteBuffer.wrap(mp3);
        assertEquals(0x496e666f, header.getInt(81)); // Info
        header.putInt(81, 0x58696e67); // Xing
        var variable = inspect(directory.resolve("vbr.mp3"), mp3);
        assertTrue(variable.bitrateModeKnown());
        assertTrue(variable.variableBitrate());
        assertEquals(128_000, variable.bitrateBps());
        header.putInt(93, -1); // Impossible unsigned size for six audio frames
        var invalid = inspect(directory.resolve("bad-size.mp3"), mp3);
        assertEquals(0, invalid.bitrateBps());
        assertEquals(120, invalid.durationMs());
        var untagged = inspect(directory.resolve("plain.mp3"), Arrays.copyOfRange(mp3, 237, mp3.length));
        assertFalse(untagged.bitrateModeKnown());
        assertEquals(128_000, untagged.bitrateBps());
        assertEquals(0, untagged.durationMs());
    }

    @Test void exposesSourceHeadersWithoutAssumingPcmEncoding(@TempDir Path directory) throws Exception {
        var wma = inspect(directory.resolve("tone.wma"), tone("wma"));
        assertEquals(64_000, wma.bitrateBps());
        assertEquals(450, wma.durationMs());
        assertEquals(0, wma.bitsPerSample());
        assertFalse(wma.bitrateModeKnown());
        var aiff = inspect(directory.resolve("tone.aiff"), tone("aiff"));
        assertEquals(24, aiff.bitsPerSample());
        assertEquals(2_304_000, aiff.bitrateBps());
        assertEquals(97, aiff.totalSamples());
        var ape = inspect(directory.resolve("tone.ape"), tone("ape"));
        assertEquals(24, ape.bitsPerSample());
        assertEquals(2_173, ape.totalSamples());
        assertEquals(0, ape.bitrateBps());
        var wavPack = inspect(directory.resolve("tone.wv"), tone("wv"));
        assertEquals(800, wavPack.totalSamples());
        assertEquals(0, wavPack.bitrateBps());
    }

    @Test void vbriAndEditedContainerCountFramesOnTheirOwnTimelines(@TempDir Path directory) throws Exception {
        byte[] mp3 = tone("mp3");
        // VBRI includes the first frame in both counters.
        ByteBuffer.wrap(mp3).putInt(81, 0x56425249).putInt(91, 2_496).putInt(95, 7);
        var vbri = inspect(directory.resolve("vbri.mp3"), mp3);
        assertTrue(vbri.variableBitrate());
        assertEquals(118_857, vbri.bitrateBps());
        assertEquals(168, vbri.durationMs());
        var m4a = inspect(directory.resolve("tone.m4a"), tone("m4a"));
        assertEquals(5_760, m4a.totalSamples());
        assertEquals(120, m4a.durationMs());
        assertEquals(0, m4a.bitrateBps());
    }
}
