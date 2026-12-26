package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.beans.music.AudioOutputMode;
import indi.mopelotus.musichud.client.audio.decoder.PcmDeviceConversion;
import java.util.function.LongSupplier;

/** Device recovery never owns or replaces a decoder, public session, or download worker. */
final class PcmPlaybackController implements AutoCloseable {
    enum Result { BUFFERING, PLAYING, RECOVERING, COMPLETED }
    private final PcmPlaybackBuffer pcm;
    private final PlaybackEnergy energy = new PlaybackEnergy();

    float energy(PlaybackEnergy.Band band) {
        return energy.read(band, nanoTime.getAsLong());
    }
    private final OpenAlPlaybackDevice.Driver driver;
    private final PlaybackSpectrumSession spectrum;
    private final PlaybackListeningLedger listening;
    private final long generation;
    static final long RECOVERY_BUDGET_NANOS = 30_000_000_000L;
    private final LongSupplier nanoTime;
    private boolean recovering;
    private long recoveryStarted;
    private final AudioOutputPolicy policy = new AudioOutputPolicy();
    private PcmPlaybackBuffer.Token token;
    private OpenAlPlaybackDevice device;
    private boolean align;
    private boolean closed;
    private boolean hasPlayed;
    private long underrunStarted = Long.MIN_VALUE;
    private static final long RESYNC_FADE_NANOS = 150_000_000L;
    private long fadeStarted = Long.MIN_VALUE;
    private int operationFailures;

    PcmPlaybackController(PcmPlaybackBuffer pcm, OpenAlPlaybackDevice.Driver driver,
                          PlaybackListeningLedger listening, long generation) {
        this(pcm, driver, listening, generation, System::nanoTime);
    }
    PcmPlaybackController(PcmPlaybackBuffer pcm, OpenAlPlaybackDevice.Driver driver,
                          PlaybackListeningLedger listening, long generation, LongSupplier nanoTime) {
        this(pcm, driver, listening, generation, nanoTime, null);
    }
    PcmPlaybackController(PcmPlaybackBuffer pcm, OpenAlPlaybackDevice.Driver driver,
                          PlaybackListeningLedger listening, long generation, LongSupplier nanoTime,
                          PlaybackSpectrumSession spectrum) {
        this.spectrum = spectrum;
        this.pcm = pcm; this.driver = driver; this.listening = listening; this.generation = generation;
        this.nanoTime = nanoTime;
        token = pcm.token();
    }
    Result tick(long positionMillis, AudioOutputMode mode, float gain) {
        return tick(positionMillis, mode, gain, false);
    }
    synchronized Result tick(long positionMillis, AudioOutputMode mode, float gain, boolean muted) {
        if (closed || pcm.token().generation() != generation) return Result.COMPLETED;
        if (!token.equals(pcm.token())) {
            releaseDevice(false); token = pcm.token(); align = true;
            hasPlayed = false; underrunStarted = Long.MIN_VALUE; fadeStarted = Long.MIN_VALUE;
        }
        Throwable failure = pcm.failure(token);
        if (failure != null) throw new IllegalStateException("Audio download failed", failure);
        try {
            if (device != null && !device.current()) releaseDevice(true);
            if (align) { pcm.align(token, positionMillis); align = false; }
            if (pcm.finished(token) && pcm.empty(token)) return Result.COMPLETED;
            if (!driver.available()) { align = true; return recovering(); }
            if (device == null) {
                // Keep initial PCM in the pending queue until it is ready, so
                // an authoritative public clock can still trim a stalled start.
                pcm.align(token, Math.max(0, positionMillis - PcmPlaybackBuffer.MAX_CATCHUP_LAG_MILLIS));
                if (pcm.finished(token) && pcm.empty(token)) return Result.COMPLETED;
                if (pcm.peek(token) == null || (!hasPlayed && !pcm.readyToStart(token))) return Result.BUFFERING;
                if (!createDevice()) return Result.BUFFERING;
            }
            listening.observe(generation, device.offsetSeconds(), gain > 0);
            for (int buffer : device.processed()) {
                listening.processed(generation, buffer); pcm.processed(token, buffer);
            }
            float offset = device.offsetSeconds();
            listening.observe(generation, offset, gain > 0);
            boolean dry = device.queued() == 0;
            if (dry) {
                device.suspendSpectrum();
                listening.discardQueued(generation);
            }
            else if (hasPlayed && pcm.needsRealignment(token, positionMillis, offset)) {
                // Recover the unplayed device tail before trimming. Rebuilding
                // once avoids a series of audible skips after a long hitch.
                releaseDevice(true);
                pcm.align(token, positionMillis);
                align = false;
                if (!createDevice()) return Result.BUFFERING;
                offset = 0;
                fadeStarted = nanoTime.getAsLong();
            }
            if (hasPlayed && dry) {
                pcm.align(token, Math.max(0, positionMillis - PcmPlaybackBuffer.MAX_CATCHUP_LAG_MILLIS));
                if (pcm.finished(token) && pcm.empty(token)) return Result.COMPLETED;
                long now = nanoTime.getAsLong();
                if (underrunStarted == Long.MIN_VALUE) underrunStarted = now;
                boolean waitExpired = now - underrunStarted >=
                        PcmPlaybackBuffer.MAX_CATCHUP_LAG_MILLIS * 1_000_000L;
                if (!pcm.readyAfterUnderrun(token, waitExpired)) return Result.BUFFERING;
                if (device.stopped()) {
                    // The old queue was fully reconciled above. Start its new
                    // PCM on INITIAL, without replaying a stopped source.
                    releaseDevice(false);
                    if (!createDevice()) return Result.BUFFERING;
                }
            }
            while (device.hasSpace()) {
                PcmPlaybackBuffer.Chunk next = pcm.peek(token);
                if (next == null) break;
                int format = policy.format(next.format(), mode, device.multichannel(), device.floating());
                if (!device.matches(format, next.sampleRate())) {
                    releaseDevice(true);
                    return recovering();
                }
                int buffer = device.nextBuffer();
                PcmPlaybackBuffer.Chunk claimed = pcm.claim(token, buffer);
                if (claimed == null) break;
                byte[] data = PcmDeviceConversion.convert(claimed.bytes(), claimed.format(), format, claimed.sampleRate());
                device.queue(buffer, format, data, claimed.sampleRate());
                listening.queue(generation, buffer, data.length,
                        (long) claimed.sampleRate() * OpenAlFormatSelector.frameSize(format), true);
            }
            if (device.queued() > 0) {
                if (fadeStarted != Long.MIN_VALUE) {
                    long elapsed = nanoTime.getAsLong() - fadeStarted;
                    if (elapsed >= RESYNC_FADE_NANOS) fadeStarted = Long.MIN_VALUE;
                    else gain *= Math.clamp((float) elapsed / RESYNC_FADE_NANOS, 0f, 1f);
                }
                gain = Math.clamp(gain, 0f, 1f);
                if (!device.play(gain)) {
                    // No second processed() query: STOPPED includes newly queued
                    // buffers whose playback is unconfirmed. Retain their PCM;
                    // the next source aligns to the current authoritative clock.
                    releaseDevice(true);
                    recovering = false;
                    return Result.BUFFERING;
                }
                device.captureSpectrum(gain, muted);
                energy.sample(pcm.deviceHead(token), offset, gain, nanoTime.getAsLong());
                hasPlayed = true;
                underrunStarted = Long.MIN_VALUE;
                policy.accepted(device.format());
                operationFailures = 0;
                recovering = false;
                return Result.PLAYING;
            }
            if (pcm.finished(token) && pcm.empty(token)) return Result.COMPLETED;
            return Result.BUFFERING;
        } catch (OpenAlFailure failureDuringPlayback) {
            boolean fallback = device != null && device.format() != -1
                    && policy.rejected(failureDuringPlayback, device.format());
            releaseDevice(true);
            if (fallback) operationFailures = 0;
            else if (!failureDuringPlayback.deviceLost() && ++operationFailures >= 3) throw failureDuringPlayback;
            return recovering();
        }
    }
    private Result recovering() {
        long now = nanoTime.getAsLong();
        if (!recovering) { recovering = true; recoveryStarted = now; }
        if (now - recoveryStarted >= RECOVERY_BUDGET_NANOS) {
            var timeout = new IllegalStateException("Audio device did not recover within 30 seconds");
            releaseDevice(false);
            pcm.abandon(token, timeout);
            closed = true;
            throw timeout;
        }
        return Result.RECOVERING;
    }
    private boolean createDevice() {
        var head = pcm.peek(token);
        if (head == null) return false;
        device = new OpenAlPlaybackDevice(driver, head.deviceSlots(), spectrum);
        policy.device(device.context(), device.generation());
        return true;
    }
    private void releaseDevice(boolean recover) {
        energy.reset();
        underrunStarted = Long.MIN_VALUE;
        if (recover) { pcm.recover(token); align = true; }
        listening.discardQueued(generation);
        if (device != null) { device.close(); device = null; }
    }
    @Override public synchronized void close() {
        closed = true; releaseDevice(false);
    }
}
