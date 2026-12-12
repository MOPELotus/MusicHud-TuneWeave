package indi.mopelotus.musichud.client.audio;

import static indi.mopelotus.musichud.client.audio.PlaybackEnergy.Band.*;
import static org.junit.jupiter.api.Assertions.*;

import indi.mopelotus.musichud.beans.music.AudioOutputMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PlaybackEnergyTest {
    private static PcmPlaybackBuffer.Chunk tone(int frequency, boolean floating, int start) {
        var pcm = ByteBuffer.allocate(4800 * (floating ? 8 : 4)).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 4800; i++) {
            float sample = .5f * (float) Math.sin(2 * Math.PI * frequency * i / 48000);
            // Stereo with opposite polarity must not cancel in a power measurement.
            if (floating) pcm.putFloat(sample).putFloat(-sample);
            else pcm.putShort((short) (sample * 32767)).putShort((short) (-sample * 32767));
        }
        return new PcmPlaybackBuffer.Chunk(pcm.array(), OpenAlFormatSelector.select(2, floating), 48000, start);
    }

    @Test void realPcmSeparatesBassAndMidAndNeverPublishesNaN() {
        for (boolean floating : new boolean[]{false, true}) {
            var energy = new PlaybackEnergy();
            energy.sample(tone(60, floating, 0), 0, 1f, 0);
            assertTrue(energy.read(BASS, 0) > energy.read(MID, 0) * 1.5f);
            assertTrue(energy.read(LEVEL, 0) > .7f);
            energy.reset();
            energy.sample(tone(1000, floating, 0), 0, 1f, 0);
            assertTrue(energy.read(MID, 0) > energy.read(BASS, 0) * 3f);
            energy.reset();
            assertEquals(0f, energy.read(LEVEL, 0));
        }
        var invalid = tone(0, true, 0);
        java.util.Arrays.fill(invalid.bytes(), (byte) 0xff);
        var energy = new PlaybackEnergy();
        energy.sample(invalid, 0, 1, 0);
        assertEquals(0f, energy.read(LEVEL, 0));
    }

    @Test void stalledCursorDecaysEvenIfTicksContinueAndMuteClearsImmediately() {
        var energy = new PlaybackEnergy();
        var chunk = tone(60, false, 0);
        energy.sample(chunk, 0, 1, 0);
        float full = energy.read(LEVEL, 0);
        energy.sample(chunk, 0, 1, 150_000_000);
        assertEquals(full * .5f, energy.read(LEVEL, 150_000_000), .001f);
        assertEquals(0, energy.read(LEVEL, 250_000_000));
        energy.sample(chunk, .04f, 1, 260_000_000);
        assertTrue(energy.read(LEVEL, 260_000_000) > 0);
        energy.sample(chunk, .04f, 0, 270_000_000);
        assertEquals(0, energy.read(LEVEL, 270_000_000));
    }

    @Test void renderingReadsTheAudibleHeadNotTheTailAndResetsAcrossDecoderReplacement() throws Exception {
        var pcm = new PcmPlaybackBuffer(8);
        var token = pcm.reset(1);
        pcm.offer(token, tone(0, false, 0));
        pcm.offer(token, tone(60, false, 4800));
        var driver = new PcmPlaybackControllerTest.FakeDriver();
        var clock = new AtomicLong();
        try (var controller = new PcmPlaybackController(pcm, driver, new PlaybackListeningLedger(), 1, clock::get)) {
            controller.tick(0, AudioOutputMode.STEREO, 1);
            assertEquals(2, driver.queue.size());
            assertEquals(0, controller.energy(BASS));
            clock.set(100_000_000);
            driver.processed = 1;
            controller.tick(100, AudioOutputMode.STEREO, 1);
            assertTrue(controller.energy(BASS) > .5f);
            var replacement = pcm.reset(1);
            pcm.offer(replacement, tone(0, false, 0));
            controller.tick(0, AudioOutputMode.STEREO, 1);
            assertEquals(0, controller.energy(BASS));
            assertFalse(pcm.offer(token, tone(60, false, 9600)));
        }
    }
}
