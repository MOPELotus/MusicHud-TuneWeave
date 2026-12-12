package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.audio.AudioPlaybackInfo;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.ObjLongConsumer;

/** UI-thread only. Read the immutable decoder snapshot, never retain the engine or a playback task. */
final class AudioInfoTracker implements View.OnAttachStateChangeListener {
    private final BooleanSupplier attached;
    private final ObjLongConsumer<Runnable> schedule;
    private final Consumer<Runnable> cancel;
    private final LongFunction<AudioPlaybackInfo> read;
    private final Consumer<AudioPlaybackInfo> listener;
    private Long musicId;
    private AudioPlaybackInfo previous;
    private Runnable poll;

    AudioInfoTracker(View host, Consumer<AudioPlaybackInfo> listener) {
        this(host::isAttachedToWindow, host::postDelayed, host::removeCallbacks,
                id -> StreamAudioPlayer.getInstance().audioInfo(id).orElse(null), listener);
        host.addOnAttachStateChangeListener(this);
    }

    AudioInfoTracker(BooleanSupplier attached, ObjLongConsumer<Runnable> schedule,
                     Consumer<Runnable> cancel, LongFunction<AudioPlaybackInfo> read,
                     Consumer<AudioPlaybackInfo> listener) {
        this.attached = attached;
        this.schedule = schedule;
        this.cancel = cancel;
        this.read = read;
        this.listener = listener;
    }

    void bind(long id) {
        clear();
        musicId = id;
        if (attached.getAsBoolean()) start();
    }

    void clear() {
        musicId = null;
        stop();
    }

    private void stop() {
        if (poll != null) cancel.accept(poll);
        poll = null;
        previous = null;
    }

    private void start() {
        stop();
        if (musicId == null) return;
        long id = musicId;
        poll = new Runnable() {
            @Override
            public void run() {
                if (poll != this || !attached.getAsBoolean()) return;
                AudioPlaybackInfo current = read.apply(id);
                if (!Objects.equals(previous, current)) {
                    previous = current;
                    listener.accept(current);
                }
                if (poll == this) schedule.accept(this, current == null ? 250 : 1000);
            }
        };
        poll.run();
    }

    @Override public void onViewAttachedToWindow(View view) { start(); }
    @Override public void onViewDetachedFromWindow(View view) {
        stop();
        listener.accept(null);
    }
}
