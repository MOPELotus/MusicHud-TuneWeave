package indi.mopelotus.musichud.client.audio;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * Ephern/MusicHud 7cd9e2fb StreamAudioPlayer spectrum path, adapted to the lifetime of our
 * OpenAL queues. A new device gets its own token, even if the driver reuses a source ID.
 * The playback workers take this monitor only in one direction. No callbacks into the
 * player, handoff, device or engine are allowed while it is held.
 */
final class PlaybackSpectrumSession {
    private final PlaybackSpectrum spectrum;
    private final PlaybackSpectrumMixer mixer;
    private final Set<Long> registered = new LinkedHashSet<>();
    private final Set<Long> audible = new LinkedHashSet<>();
    private long nextSource;
    private long token;
    private volatile SpectrumSnapshot published = SpectrumSnapshot.silence(0, 0);

    PlaybackSpectrumSession(Executor executor, LongSupplier clock) {
        spectrum = new PlaybackSpectrum(executor, clock);
        mixer = new PlaybackSpectrumMixer(clock);
    }

    SpectrumSnapshot snapshot() { return published; }

    synchronized long open() {
        if (registered.isEmpty()) token = spectrum.beginSession();
        long id = ++nextSource;
        registered.add(id);
        return id;
    }

    synchronized void close(long source) {
        if (!registered.remove(source)) return;
        audible.remove(source);
        mixer.retain(audible);
        if (registered.isEmpty()) {
            spectrum.stop();
            published = spectrum.snapshot(false);
        } else if (audible.isEmpty()) {
            published = spectrum.snapshot(true);
        }
    }

    synchronized void onPcm(long source, PcmChunk chunk, boolean muted) {
        if (!registered.contains(source)) return;
        // Engines observe the global mute flag on separate ticks. Retire only the
        // affected device window until every registered source has become silent.
        if (muted) {
            audible.remove(source);
            mixer.retain(audible);
            if (audible.isEmpty()) published = spectrum.snapshot(true);
            return;
        }
        audible.add(source);
        mixer.retain(audible);
        published = spectrum.snapshot(false);
        mixer.accept(source, chunk, mixed -> spectrum.accept(token, mixed));
        published = spectrum.snapshot(false);
    }
}
