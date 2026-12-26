package indi.mopelotus.musichud.audio.codec;

import java.io.IOException;

/**
 * One logical stream, fixed format. Single reader; close may concurrently cancel it. Positions
 * count delivered PCM frames, never compressed packets or bytes. A new chained stream requires a
 * new decoder/format; concatenating differing formats is forbidden.
 */
public interface PcmDecoder extends AutoCloseable {
  enum BitrateMode { UNKNOWN, CONSTANT, VARIABLE }

  /** Immutable source facts at open. Zero means unavailable, never inferred from output PCM. */
  record SourceInfo(int bitsPerSample, int bitrateBps, BitrateMode mode, long totalFrames, long durationMs) {
    public static final SourceInfo UNKNOWN = new SourceInfo(0, 0, BitrateMode.UNKNOWN, 0, 0);

    public SourceInfo withFrames(long frames, int rate) {
      if (frames <= 0 || frames == Long.MAX_VALUE || rate <= 0) return this;
      long seconds = frames / rate;
      long millis = seconds > (Long.MAX_VALUE - 999) / 1000
          ? 0 : seconds * 1000 + frames % rate * 1000 / rate;
      return new SourceInfo(bitsPerSample, bitrateBps, mode, frames, millis);
    }
  }

  default SourceInfo sourceInfo() {
    return SourceInfo.UNKNOWN;
  }

  PcmFormat format();

  long framePosition();

  /** Writes complete interleaved frames. Zero only for a zero-frame request; -1 at EOF. */
  int readFrames(byte[] target, int offset, int maxFrames) throws IOException;

  void close() throws IOException;

  default void cancel() throws IOException {
    close();
  }
}
