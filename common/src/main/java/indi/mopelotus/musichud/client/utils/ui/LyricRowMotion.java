package indi.mopelotus.musichud.client.utils.ui;

/** A lyric row's position and release progress; both survive rapid highlight retargeting. */
public class LyricRowMotion {
    private final SpringValue spring = new SpringValue(0.55f, 1f);
    private final SpringValue progress = new SpringValue(0.55f, 1f);

    public void retarget(float target, long nowNanos) {
        spring.setTarget(target, nowNanos);
    }

    public void retargetProgress(float target, long nowNanos) {
        progress.setTarget(target, nowNanos);
    }

    /**
     * Snap the release factor. Safe at a wave start because the compensation has just been
     * rebased to zero, so the factor does not affect the rendered value or its velocity.
     */
    public void snapProgress(float value) {
        progress.jumpTo(value);
    }

    /** Transfer the unfinished scroll compensation into the next wave without a velocity jump. */
    public void rebase(float displacement, float velocityDelta, long nowNanos) {
        spring.set(spring.getValue() + displacement, spring.getVelocity() + velocityDelta,
                spring.getTarget() + displacement, nowNanos);
    }

    public float getProgressVelocity() {
        return progress.getVelocity();
    }

    public void update(long nowNanos) {
        spring.update(nowNanos);
        progress.update(nowNanos);
    }

    public boolean isSettled() {
        return spring.isSettled() && progress.isSettled();
    }

    public void jumpTo(float value) {
        spring.jumpTo(value);
        progress.jumpTo(1f);
    }

    public float getValue() {
        return spring.getValue();
    }

    public float getTarget() {
        return spring.getTarget();
    }

    public float getProgress() {
        return progress.getValue();
    }
}
