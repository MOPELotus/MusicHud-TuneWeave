package indi.mopelotus.musichud.client.audio.info;

import indi.mopelotus.musichud.beans.music.FormatType;

/**
 * Source-stream facts only; zero means not available, never substituted with device/output data.
 * Ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0); FormatType retains TuneWeave's extra containers.
 */
public record AudioStreamInfo(FormatType container, AudioChannelLayout channelLayout,
                              int sampleRate, int channels, int bitsPerSample, int bitrateBps,
                              long totalSamples, long durationMs, boolean variableBitrate) {
}
