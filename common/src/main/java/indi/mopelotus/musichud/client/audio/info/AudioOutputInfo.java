package indi.mopelotus.musichud.client.audio.info;

import indi.mopelotus.musichud.client.audio.OpenAlFormatSelector;

/** Decoder PCM, not the later device conversion or physical device mix. Ephern/MusicHud 7cd9e2fb, LGPL-3.0. */
public record AudioOutputInfo(AudioChannelLayout channelLayout, int sampleRate, int channels,
                              int bitsPerSample, boolean float32, boolean downmixed, boolean discrete) {
    public static AudioOutputInfo describe(int format, int sampleRate, boolean downmixed) {
        int channels = OpenAlFormatSelector.channels(format);
        int bits = channels > 0 ? OpenAlFormatSelector.frameSize(format) * 8 / channels : 0;
        return new AudioOutputInfo(AudioChannelLayout.fromChannels(channels), sampleRate, channels,
                bits, OpenAlFormatSelector.floating(format), downmixed, channels > 2 && !downmixed);
    }
}
