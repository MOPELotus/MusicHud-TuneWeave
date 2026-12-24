package indi.mopelotus.musichud.client.audio.decoder;

import indi.mopelotus.musichud.client.audio.decoder.flac.decode.FrameDecoder;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Native-depth FLAC samples, with bounded metadata and frame-aligned output chunks. */
final class FlacPcmDecoder implements AudioDecoder {
    private final InputStream input;
    private final FrameDecoder decoder;
    private final StreamingFlacInput bitInput;
    private final int[][] channels;
    private final int maxBlockSize;
    private long frameIndex;
    private final PcmOutput output;
    private final long totalSamples;
    private long deliveredFrames, decodedFrames;
    // Keep only the unconsumed range of the planar block. Convert directly
    // into the caller-owned result, without allocating a second PCM block.
    private final int[] samples;
    private final double[] scratch;
    private int nextSample, blockSamples;
    private volatile boolean closed;

    FlacPcmDecoder(InputStream input, boolean floatSupported) throws IOException {
        this(input, floatSupported, false);
    }

    FlacPcmDecoder(InputStream input, boolean floatSupported, boolean multichannelSupported) throws IOException {
        this.input = input;
        byte[] magic = WavPcmDecoder.exact(input, 4);
        if (!Arrays.equals(magic, new byte[]{'f','L','a','C'})) throw new IOException("Invalid FLAC signature");
        byte[] header = WavPcmDecoder.exact(input, 4);
        if ((header[0] & 127) != 0 || metadataLength(header) != 34) throw new IOException("Missing FLAC STREAMINFO");
        byte[] info = WavPcmDecoder.exact(input, 34);
        long metadataBytes = 34;
        Long channelMask = null;
        boolean commentsSeen = false;
        for (int blocks = 0; (header[0] & 128) == 0; blocks++) {
            if (blocks >= 128) throw new IOException("Too many FLAC metadata blocks");
            header = WavPcmDecoder.exact(input, 4);
            int length = metadataLength(header);
            metadataBytes += length;
            if (metadataBytes > 32 * 1024 * 1024 || (header[0] & 127) == 0 || (header[0] & 127) == 127)
                throw new IOException("Invalid FLAC metadata");
            if ((header[0] & 127) == 4) {
                if (commentsSeen || length > 1_048_576) throw new IOException("Invalid or oversized FLAC comments");
                commentsSeen = true;
                channelMask = PcmChannelLayout.vorbisMask(WavPcmDecoder.exact(input, length));
            } else input.skipNBytes(length);
        }
        ByteBuffer stream = ByteBuffer.wrap(info).order(ByteOrder.BIG_ENDIAN);
        int minBlockSize = Short.toUnsignedInt(stream.getShort(0));
        maxBlockSize = Short.toUnsignedInt(stream.getShort(2));
        long packed = stream.getLong(10);
        int sampleRate = (int)(packed >>> 44);
        int channelCount = (int)(packed >>> 41 & 7) + 1;
        int sampleDepth = (int)(packed >>> 36 & 31) + 1;
        totalSamples = packed & 0xfffffffffL;
        if (minBlockSize < 16 || maxBlockSize < minBlockSize) throw new IOException("Invalid FLAC block size");
        long mask = channelMask == null ? PcmChannelLayout.flacDefault(channelCount) : channelMask;
        PcmChannelLayout.validate(channelCount, mask, true);
        try { output = new PcmOutput(channelCount, sampleDepth, sampleRate, floatSupported, mask, multichannelSupported); }
        catch (IllegalArgumentException error) { throw new UnsupportedEncodingException(error.getMessage()); }
        bitInput = new StreamingFlacInput(input);
        decoder = new FrameDecoder(bitInput, sampleDepth);
        // Header validation in FrameDecoder occurs before writing; allocate at its advertised maximum.
        channels = new int[channelCount][65536];
        samples = new int[channelCount];
        scratch = new double[channelCount];
    }

    @Override public byte[] readChunk(long maxSize) {
        if (closed || maxSize <= 0) return null;
        int size = (int) Math.min(maxSize, 1_048_576);
        size -= size % output.frameSize();
        if (size == 0) throw new IllegalArgumentException("Chunk smaller than one PCM frame");
        ByteBuffer result = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        try {
            while (result.hasRemaining()) {
                if (nextSample == blockSamples) {
                    // STREAMINFO bounds the audio payload. CDN files can contain trailing
                    // tags/padding, which must not be interpreted as another audio frame.
                    if (totalSamples != 0 && decodedFrames == totalSamples) break;
                    bitInput.beginFrame();
                    var header = decoder.readFrame(channels, 0);
                    if (header == null) {
                        if (totalSamples != 0 && decodedFrames != totalSamples) throw new EOFException("Truncated FLAC samples");
                        break;
                    }
                    if (header.numChannels != output.channels || header.sampleDepth != -1 && header.sampleDepth != output.bits
                            || header.sampleRate != -1 && header.sampleRate != output.sampleRate
                            || header.blockSize < 1 || header.blockSize > maxBlockSize || header.frameSize > 0xffffff
                            || header.frameIndex >= 0 && header.frameIndex != frameIndex
                            || header.sampleOffset >= 0 && header.sampleOffset != decodedFrames)
                        throw new IOException("Invalid FLAC frame format or sequence");
                    frameIndex++;
                    decodedFrames += header.blockSize;
                    if (totalSamples != 0 && decodedFrames > totalSamples) throw new IOException("FLAC exceeds declared samples");
                    nextSample = 0;
                    blockSamples = header.blockSize;
                }
                int end = Math.min(blockSamples, nextSample + result.remaining() / output.frameSize());
                for (; nextSample < end; nextSample++) {
                    for (int channel = 0; channel < output.channels; channel++)
                        samples[channel] = channels[channel][nextSample];
                    output.putFrame(result, samples, scratch);
                }
            }
        } catch (IOException error) { throw new UncheckedIOException(error); }
        catch (RuntimeException error) { throw new UncheckedIOException(new IOException("Invalid FLAC frame", error)); }
        deliveredFrames += result.position() / output.frameSize();
        if (result.position() == 0) return null;
        return result.hasRemaining() ? Arrays.copyOf(result.array(), result.position()) : result.array();
    }

    private static int metadataLength(byte[] header) { return (header[1] & 255) << 16 | (header[2] & 255) << 8 | header[3] & 255; }
    @Override public indi.mopelotus.musichud.client.audio.info.AudioStreamInfo getStreamInfo() {
        return new indi.mopelotus.musichud.client.audio.info.AudioStreamInfo(
                indi.mopelotus.musichud.beans.music.FormatType.FLAC,
                indi.mopelotus.musichud.client.audio.info.AudioChannelLayout.fromChannels(output.channels),
                output.sampleRate, output.channels, output.bits, 0, totalSamples,
                totalSamples * 1000 / output.sampleRate, false);
    }
    @Override public boolean hasDownmixedChannels() {
        return output.channels > 2 && indi.mopelotus.musichud.client.audio.OpenAlFormatSelector.channels(output.format()) <= 2;
    }
    @Override public int getFormat() { return output.format(); }
    @Override public int getSampleRate() { return output.sampleRate; }
    @Override public int getFrameSize() { return output.frameSize(); }
    @Override public SampleEncoding getSampleEncoding() { return output.floating ? SampleEncoding.PCM_F32_LE : SampleEncoding.PCM_S16_LE; }
    @Override public long getPositionMillis() { return deliveredFrames * 1000 / output.sampleRate; }
    @Override public void close() { if (!closed) { closed = true; try { bitInput.close(); } catch (IOException ignored) {} } }
}
