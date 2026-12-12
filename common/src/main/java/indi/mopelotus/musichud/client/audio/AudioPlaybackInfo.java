package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.MusicResourceInfo;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.client.audio.decoder.AudioDecoder;

/** Decoder output dimensions, not the original stream's bit depth or the device mix.
 * No URLs, headers or mutable session objects cross into the UI. */
public record AudioPlaybackInfo(long musicId, Quality requestedQuality, Quality actualQuality,
                                FormatType format, String backend, int bitrate, long size,
                                int durationMillis, int sampleRate, int channels, int bits,
                                boolean floating, boolean downmixed) {
    static AudioPlaybackInfo capture(MusicDetail track, MusicResourceInfo resource, AudioDecoder decoder) {
        int pcm = decoder.getFormat();
        int channels = OpenAlFormatSelector.channels(pcm);
        return new AudioPlaybackInfo(track.getId(), resource.getRequestedQuality(), resource.getActualQuality(),
                decoder.detectedFormat(), decoder.backendName(), Math.max(0, resource.getBitrate()),
                Math.max(0, resource.getSize()), resource.getTime() > 0 ? resource.getTime() : track.getDurationMillis(),
                decoder.getSampleRate(), channels, OpenAlFormatSelector.frameSize(pcm) * 8 / channels,
                OpenAlFormatSelector.floating(pcm), decoder.hasDownmixedChannels());
    }
}
