package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.beans.music.AudioOutputMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlaybackSpectrumSessionTest {
    private static final int RATE = 48_000;
    private static final int BLOCK = PlaybackSpectrum.WINDOW_FRAMES;
    private static final long STEP = Math.round(BLOCK * 1_000_000_000.0 / RATE);

    private static PcmChunk tone(int bin, int channels, long nanos, float gain) {
        ByteBuffer pcm = ByteBuffer.allocate(2 * BLOCK * channels * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 2 * BLOCK; i++) {
            float value = (float) Math.sin(2 * Math.PI * bin * i / BLOCK);
            for (int c = 0; c < channels; c++) pcm.putFloat(value);
        }
        return new PcmChunk(pcm.flip(), OpenAlFormatSelector.select(channels, true), RATE, -1, gain, nanos);
    }

    @Test void bothAudibleSourcesContributeAndRetiredSourcesCannotRejoin() {
        var now = new AtomicLong(1_000_000_000L);
        var mix = new PlaybackSpectrumSession(Runnable::run, now::get);
        long retiring = mix.open(), current = mix.open();
        for (int block = 0; block < 10; block++) {
            long time = now.addAndGet(STEP);
            mix.onPcm(retiring, tone(4, 2, time, .5f), false);
            mix.onPcm(current, tone(48, 6, time, .5f), false);
        }
        var snapshot = mix.snapshot();
        assertEquals(BLOCK, snapshot.frames());
        assertTrue(snapshot.low() > .1f && snapshot.mid() > .1f);
        assertTrue(snapshot.high() < .01f);
        mix.close(retiring);
        mix.onPcm(retiring, tone(4, 2, now.addAndGet(STEP), 1), false);
        assertSame(snapshot, mix.snapshot());
        mix.onPcm(current, tone(48, 6, now.get(), 1), false);
        assertTrue(mix.snapshot().sequence() > snapshot.sequence());
        mix.close(current);
        assertEquals(0, mix.snapshot().frames());
    }

    @Test void oneMutedDeviceCannotRepeatedlyClearTheOtherPlayingSource() {
        var now = new AtomicLong(1_000_000_000L);
        var mix = new PlaybackSpectrumSession(Runnable::run, now::get);
        long retiring = mix.open(), current = mix.open();
        mix.onPcm(retiring, tone(4, 2, now.get(), 1), false);
        for (int block = 0; block < 10; block++) {
            mix.onPcm(current, tone(48, 2, now.addAndGet(STEP), 1), false);
            mix.onPcm(retiring, null, true);
        }
        assertTrue(mix.snapshot().mid() > .1f);
        long sequence = mix.snapshot().sequence();
        mix.close(retiring);
        mix.onPcm(current, tone(48, 2, now.addAndGet(STEP), 1), false);
        assertTrue(mix.snapshot().sequence() > sequence);
        mix.close(current);
        assertEquals(0, mix.snapshot().frames());
    }

    @Test void lateFftAndStaleCallbacksCannotPublishAfterMuteOrReplacement() {
        for (boolean replace : new boolean[]{false, true}) {
            var now = new AtomicLong(1_000_000_000L);
            var jobs = new ArrayDeque<Runnable>();
            var mix = new PlaybackSpectrumSession(jobs::addLast, now::get);
            long source = mix.open();
            mix.onPcm(source, tone(4, 2, now.get(), 1), false);
            mix.onPcm(source, tone(4, 2, now.addAndGet(STEP), 1), false);
            assertEquals(1, jobs.size());
            if (replace) {
                mix.close(source);
                source = mix.open();
            } else mix.onPcm(source, null, true);
            jobs.removeFirst().run();
            mix.onPcm(source, tone(48, 2, now.addAndGet(STEP), 1), false);
            assertEquals(0, mix.snapshot().frames());
            mix.onPcm(source, tone(48, 2, now.addAndGet(STEP), 1), false);
            jobs.removeFirst().run();
            mix.onPcm(source, tone(48, 2, now.addAndGet(STEP), 1), false);
            assertTrue(mix.snapshot().mid() > 0);
            assertEquals(0, mix.snapshot().low(), .0001);
            mix.close(source);
        }
    }

    @Test void deviceClockReadsConvertedPcmAcrossQueuedBuffersAndFailureIsLocalToSpectrum() throws Exception {
        var now = new AtomicLong(1_000_000_000L);
        var mix = new PlaybackSpectrumSession(Runnable::run, now::get);
        var driver = new PcmPlaybackControllerTest.FakeDriver() {
            long sample;
            @Override public SourcePcmClock.Reading pcmClock(int source, int rate) {
                if (sample < 0) throw new IllegalStateException("unavailable");
                return new SourcePcmClock.Reading(sample, now.get() + 20_000_000, 0, 20_000_000,
                        SourcePcmClock.Mode.DEVICE_CLOCK, 0);
            }
        };
        driver.capability = false;
        var pcm = new PcmPlaybackBuffer(4);
        var token = pcm.reset(1);
        var input = tone(4, 2, 0, 1);
        for (int i = 0; i < 4; i++)
            pcm.offer(token, new PcmPlaybackBuffer.Chunk(input.data().array(), input.format(), RATE, 2L * BLOCK * i));
        pcm.finish(token, null);
        try (var controller = new PcmPlaybackController(pcm, driver, new PlaybackListeningLedger(), 1, now::get, mix)) {
            for (int i = 0; i < 6; i++) {
                now.addAndGet(STEP);
                driver.sample = 3900L + (long) i * BLOCK;
                assertEquals(PcmPlaybackController.Result.PLAYING, controller.tick(0, AudioOutputMode.STEREO, 1));
            }
            assertEquals(OpenAlFormatSelector.select(2, false), driver.uploads.getFirst().format());
            assertTrue(mix.snapshot().low() > .1f);
            driver.sample = -1;
            assertEquals(PcmPlaybackController.Result.PLAYING, controller.tick(0, AudioOutputMode.STEREO, 1));
            assertEquals(0, mix.snapshot().frames());
            assertEquals(1, driver.creations);
        }
    }
}
