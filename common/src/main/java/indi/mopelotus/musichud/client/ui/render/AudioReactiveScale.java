package indi.mopelotus.musichud.client.ui.render;

import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;

/** Shared by the game HUD and window. Only artwork moves, keeping the text and controls steady. */
public final class AudioReactiveScale {
    private AudioReactiveScale() {}

    public static float current() {
        var player = StreamAudioPlayer.getInstance();
        return compute(player.reactiveBass(), player.reactiveMid());
    }

    static float compute(float bass, float mid) {
        double energy = normalized(bass) * FluidBackgroundSettings.AUDIO_LOW_WEIGHT
                + normalized(mid) * FluidBackgroundSettings.AUDIO_MID_WEIGHT;
        return (float) (1 + energy * FluidBackgroundSettings.AUDIO_SCALE_AMOUNT);
    }

    private static float normalized(float value) {
        return Float.isFinite(value) ? Math.clamp(value, 0f, 1f) : 0f;
    }
}
