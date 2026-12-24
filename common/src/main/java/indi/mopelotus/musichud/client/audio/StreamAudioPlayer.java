package indi.mopelotus.musichud.client.audio;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.PlaybackSession;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Public player facade: prepare a muted lane, then atomically hand over with the upstream one-second fade. */
public final class StreamAudioPlayer {
    public enum Status { IDLE, BUFFERING, PLAYING, RETRYING, ERROR }
    private static final StreamAudioPlayer INSTANCE = new StreamAudioPlayer();
    private final Set<Consumer<Status>> listeners = ConcurrentHashMap.newKeySet();
    private final PlaybackStatusState status = new PlaybackStatusState(next -> indi.mopelotus.musichud.utils.collections.ListenerDispatch.notifyEach(listeners, listener -> listener.accept(next)));
    private final PlaybackHandoff<PlaybackEngine> handoff = new PlaybackHandoff<>(MusicHud.EXECUTOR,
            task -> CompletableFuture.delayedExecutor(20, TimeUnit.MILLISECONDS, MusicHud.EXECUTOR).execute(task), System::nanoTime);

    private StreamAudioPlayer() {}
    public static StreamAudioPlayer getInstance() { return INSTANCE; }
    public Status getStatus() { return status.get(); }
    public Set<Consumer<Status>> getStatusChangeListener() { return listeners; }

    /** Normalized, gain-aware PCM bands. Safe to read before an audio device is available. */
    public float reactiveBass() { return energy(PlaybackEnergy.Band.BASS); }
    public float reactiveMid() { return energy(PlaybackEnergy.Band.MID); }
    public float reactiveLevel() { return energy(PlaybackEnergy.Band.LEVEL); }

    /** Same weighted background scale as upstream, from this client's audible PCM lane. */
    public float reactiveScale(double amount, double lowWeight, double midWeight) {
        PlaybackEngine engine = handoff.current();
        if (engine == null || amount <= 1e-4) return 1f;
        float energy = Math.clamp((float) (engine.energy(PlaybackEnergy.Band.BASS) * lowWeight
                + engine.energy(PlaybackEnergy.Band.MID) * midWeight), 0f, 1f);
        return engine == handoff.current() ? 1f + energy * (float) amount : 1f;
    }

    private float energy(PlaybackEnergy.Band band) {
        PlaybackEngine engine = handoff.current();
        return engine == null ? 0f : engine.energy(band);
    }

    /** Read the active lane only. Preparing and retiring tracks never supply the new UI. */
    public Optional<AudioPlaybackInfo> audioInfo(long musicId) {
        PlaybackEngine engine = handoff.current();
        if (engine == null) return Optional.empty();
        AudioPlaybackInfo info = engine.audioInfo();
        return info != null && info.musicId() == musicId && engine == handoff.current()
                ? Optional.of(info) : Optional.empty();
    }

    private PlaybackEngine createEngine() {
        return observeEngine(new PlaybackEngine());
    }

    private PlaybackEngine observeEngine(PlaybackEngine engine) {
        engine.getStatusChangeListener().add(next -> MusicHud.EXECUTOR.execute(() -> {
            synchronized (this) {
                if (handoff.current() == engine && engine.getStatus() == next) status.observe(next);
            }
        }));
        return engine;
    }

    public synchronized CompletableFuture<ZonedDateTime> playSessionAsync(PlaybackSession session) {
        if (session == null || !session.isActive()) return CompletableFuture.failedFuture(new IllegalArgumentException("Inactive playback session"));
        PlaybackEngine current = handoff.current();
        PlaybackEngine pending = handoff.pending();
        PlaybackEngine candidate;
        if (current != null && current.session().sessionId().equals(session.sessionId())) candidate = current;
        else if (pending != null && pending.session().sessionId().equals(session.sessionId())) {
            // A server resource refresh can arrive before a recovery starter runs, too.
            candidate = observeEngine(pending.replaceForRecovery(session));
        } else candidate = createEngine();
        return startSession(session, candidate);
    }

    /** Account lifecycle recovery must not reuse a potentially wedged same-session engine. */
    public synchronized CompletableFuture<ZonedDateTime> restartSessionAsync(PlaybackSession session) {
        if (session == null || !session.isActive()) return CompletableFuture.failedFuture(new IllegalArgumentException("Inactive playback session"));
        status.invalidate();
        PlaybackEngine owner = handoff.pending();
        if (owner == null || !owner.session().sessionId().equals(session.sessionId())) owner = handoff.current();
        PlaybackEngine replacement = owner != null && owner.session().sessionId().equals(session.sessionId())
                ? observeEngine(owner.replaceForRecovery(session)) : createEngine();
        handoff.stop();
        return startSession(session, replacement);
    }

    private CompletableFuture<ZonedDateTime> startSession(PlaybackSession session, PlaybackEngine candidate) {
        long request = status.begin();
        return handoff.begin(candidate, engine -> engine.playSessionAsync(session)).whenComplete((started, error) -> {
            synchronized (this) {
                status.complete(request, candidate.getStatus(), error);
            }
        });
    }

    public synchronized CompletableFuture<ZonedDateTime> playDirectAsync(String identifier, FormatType format, ZonedDateTime startTime) {
        var candidate = createEngine();
        long request = status.begin();
        return handoff.begin(candidate, engine -> engine.playDirectAsync(identifier, format, startTime)).whenComplete((started, error) -> {
            synchronized (this) {
                status.complete(request, candidate.getStatus(), error);
            }
        });
    }

    public synchronized void stop() {
        status.invalidate();
        handoff.stop();
        status.observe(Status.IDLE);
    }
}
