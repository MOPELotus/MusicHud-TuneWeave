package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.MusicResourceInfo;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.client.audio.decoder.AudioDecoder;
import indi.mopelotus.musichud.client.audio.info.AudioOutputInfo;
import indi.mopelotus.musichud.client.audio.info.AudioStreamInfo;
import indi.mopelotus.musichud.client.audio.info.QualityEstimator;

/**
 * Immutable UI snapshot adapted from Ephern/MusicHud 7cd9e2fb (LGPL-3.0).
 * Reported stream, decoded stream and decoder PCM stay separate. No URL, headers, credentials,
 * mutable resource or device-mix claims cross into the UI.
 */
public record AudioPlaybackInfo(long musicId, Quality requestedQuality, Quality reportedQuality,
                                Quality estimatedQuality, Quality effectiveQuality, boolean qualityMismatch,
                                String source, FormatType reportedType, int reportedBitrateBps,
                                long sizeBytes, int durationMillis, String backend,
                                AudioStreamInfo stream, AudioOutputInfo output) {
    private static final java.util.regex.Pattern PLATFORM_ID = java.util.regex.Pattern.compile("[a-zA-Z0-9_-]{1,64}");
    static AudioPlaybackInfo capture(MusicDetail track, MusicResourceInfo resource, AudioDecoder decoder) {
        AudioStreamInfo stream = decoder.getStreamInfo();
        Quality reported = resource.getActualQuality();
        Quality estimated = QualityEstimator.estimate(stream);
        Quality effective = QualityEstimator.effective(reported, estimated, stream);
        String reference = resource.getResolvedTrackReference();
        if (reference.isEmpty()) reference = track.getSourceSelector().reference();
        int separator = reference.indexOf(':');
        String source = separator > 0 ? reference.substring(0, separator) : "";
        // Only a platform identifier is presentation data; never display an arbitrary resource URL.
        if (!PLATFORM_ID.matcher(source).matches()) source = "";
        return new AudioPlaybackInfo(track.getId(), resource.getRequestedQuality(), reported,
                estimated, effective, QualityEstimator.isMismatch(reported, estimated, effective),
                source, resource.getType(), Math.max(0, resource.getBitrate()), Math.max(0, resource.getSize()),
                resource.getTime() > 0 ? resource.getTime() : track.getDurationMillis(), decoder.backendName(),
                stream, AudioOutputInfo.describe(decoder.getFormat(), decoder.getSampleRate(), decoder.hasDownmixedChannels()));
    }
}
