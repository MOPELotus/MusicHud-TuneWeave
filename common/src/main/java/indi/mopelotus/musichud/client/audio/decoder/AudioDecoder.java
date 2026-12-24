package indi.mopelotus.musichud.client.audio.decoder;

public interface AudioDecoder extends AutoCloseable {
    enum SampleEncoding { PCM_S16_LE, PCM_S24_LE, PCM_S32_LE, PCM_F32_LE }

    default indi.mopelotus.musichud.beans.music.FormatType detectedFormat() {
        return indi.mopelotus.musichud.beans.music.FormatType.GENERIC;
    }

    default String backendName() { return getClass().getSimpleName(); }

    /** Metadata from already opened bytes only. Must not read samples or fetch another resource. */
    indi.mopelotus.musichud.client.audio.info.AudioStreamInfo getStreamInfo();

    /** Playback only. Probing and metadata reads must never trigger a whole-media download. */
    default void startReadAhead(java.util.concurrent.Executor executor) {}

    byte[] readChunk(long maxSize);

    /** Qualified bounded/indexed seeking; asynchronous approximate backends keep the default. */
    default boolean supportsFastSeek() { return false; }

    default boolean seekToFrame(long frame) { return false; }

    default long getPositionFrames() { return -1L; }

    default boolean seekToMillis(long positionMillis) {
        return false;
    }

    default long getPositionMillis() {
        return -1L;
    }

    int getFormat();
    int getSampleRate();

    int getFrameSize();

    /** True when a known source speaker layout required a stereo fold-down. */
    default boolean hasDownmixedChannels() { return false; }

    default SampleEncoding getSampleEncoding() {
        return SampleEncoding.PCM_S16_LE;
    }

    void close();
}
