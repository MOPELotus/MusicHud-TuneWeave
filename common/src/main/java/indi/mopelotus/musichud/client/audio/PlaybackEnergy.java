package indi.mopelotus.musichud.client.audio;

/**
 * Samples the audible OpenAL queue head, never the prefetch tail. The playback worker
 * owns analysis, and render threads only read a decaying scalar. No PCM is retained.
 */
final class PlaybackEnergy {
    enum Band { BASS, MID, LEVEL }
    private static final long HOLD_NS = 60_000_000L;
    private static final long RELEASE_NS = 180_000_000L;
    private long lastFrame = -1;
    private volatile long publishedAt = Long.MIN_VALUE;
    private volatile float bass, mid, level;

    void reset() {
        publishedAt = Long.MIN_VALUE;
        bass = mid = level = 0;
        lastFrame = -1;
    }

    float read(Band band, long now) {
        long stamp = publishedAt;
        if (stamp == Long.MIN_VALUE) return 0;
        long elapsed = now - stamp;
        if (elapsed >= HOLD_NS + RELEASE_NS) return 0;
        float value = switch (band) {
            case BASS -> bass;
            case MID -> mid;
            case LEVEL -> level;
        };
        return elapsed <= HOLD_NS ? value : value * (1f - (float) (elapsed - HOLD_NS) / RELEASE_NS);
    }

    void sample(PcmPlaybackBuffer.Chunk chunk, float offsetSeconds, float gain, long now) {
        if (chunk == null || !(gain > 0) || !Float.isFinite(gain)) {
            reset();
            return;
        }
        if (!Float.isFinite(offsetSeconds) || offsetSeconds < 0) return;
        int rate = chunk.sampleRate();
        int cursor = Math.round(offsetSeconds * rate);
        if (cursor >= chunk.frames() || lastFrame == chunk.startFrame() + cursor) return;
        lastFrame = chunk.startFrame() + cursor;
        int frames = Math.min((int) chunk.frames(), rate * 32 / 1000);
        int start = Math.clamp(cursor - frames / 2, 0, (int) chunk.frames() - frames);
        int channels = OpenAlFormatSelector.channels(chunk.format());
        int stride = OpenAlFormatSelector.frameSize(chunk.format());
        int width = stride / channels;
        byte[] bytes = chunk.bytes();
        // Lightweight band splitting instead of a full spectrum. Compute power
        // independently per channel so out-of-phase stereo does not disappear.
        double lowAlpha = 1 - Math.exp(-2 * Math.PI * 155 / rate);
        double highAlpha = 1 - Math.exp(-2 * Math.PI * 2600 / rate);
        double dcAlpha = 1 - Math.exp(-2 * Math.PI * 24 / rate);
        double lowPower = 0, midPower = 0, power = 0;
        for (int channel = 0; channel < channels; channel++) {
            double low = 0, high = 0, dc = 0;
            int index = start * stride + channel * width;
            for (int frame = 0; frame < frames; frame++, index += stride) {
                float sample = readSample(bytes, index, width);
                dc += dcAlpha * (sample - dc);
                low += lowAlpha * (sample - low);
                high += highAlpha * (sample - high);
                lowPower += (low - dc) * (low - dc);
                midPower += (high - low) * (high - low);
                power += sample * sample;
            }
        }
        double scale = Math.min(1f, gain) * 2.5 / Math.sqrt(frames * channels);
        bass = envelope(read(Band.BASS, now), lowPower, scale);
        mid = envelope(read(Band.MID, now), midPower, scale);
        level = envelope(read(Band.LEVEL, now), power, scale);
        publishedAt = now;
    }

    private static float envelope(float last, double power, double scale) {
        float current = (float) Math.min(1, Math.sqrt(power) * scale);
        return Math.max(current, last * .72f);
    }

    private static float readSample(byte[] pcm, int i, int width) {
        if (width == 1) return ((pcm[i] & 255) - 128) / 128f;
        if (width == 2) return ((pcm[i] & 255) | (pcm[i + 1] << 8)) / 32768f;
        int bits = (pcm[i] & 255) | ((pcm[i + 1] & 255) << 8)
                | ((pcm[i + 2] & 255) << 16) | (pcm[i + 3] << 24);
        float value = Float.intBitsToFloat(bits);
        return Float.isFinite(value) ? Math.clamp(value, -1f, 1f) : 0f;
    }
}
