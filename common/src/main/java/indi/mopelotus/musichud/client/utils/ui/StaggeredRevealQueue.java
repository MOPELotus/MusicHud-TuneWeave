package indi.mopelotus.musichud.client.utils.ui;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.graphics.Rect;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewTreeObserver;

import java.util.*;

/** One cascade per visible batch. Only realized views are retained, never an entire virtual list. */
public final class StaggeredRevealQueue implements View.OnAttachStateChangeListener {
    private final View host;
    private final Set<Long> revealed = new HashSet<>();
    private final Map<View, Long> pending = new IdentityHashMap<>();
    private final Map<View, ObjectAnimator> running = new IdentityHashMap<>();
    private final Rect bounds = new Rect();
    private final ViewTreeObserver.OnPreDrawListener beforeDraw = this::revealVisible;
    private ViewTreeObserver tree;

    public StaggeredRevealQueue(View host) {
        this.host = host;
        host.addOnAttachStateChangeListener(this);
    }

    public void queue(View view, long id) {
        if (revealed.contains(id)) return;
        pending.put(view, id);
        observe();
    }

    /** A recycled view can be bound again in the same layout pass. Never leave a delayed animator on it. */
    public void release(View view) {
        pending.remove(view);
        ObjectAnimator animator = running.remove(view);
        if (animator != null) {
            animator.cancel();
            view.setAlpha(1f);
        }
        if (pending.isEmpty()) stopObserving();
    }

    /** Rows with an existing insertion animation have already had their first reveal. */
    public void markRevealed(long id) {
        revealed.add(id);
    }

    public void forget(long id) {
        revealed.remove(id);
    }

    /** Scrolling faster than the entrance wave must never hide the destination viewport. */
    public void finishBatch() {
        stopObserving();
        revealed.addAll(pending.values());
        pending.clear();
        finishRunning();
    }

    public void clear() {
        stopObserving();
        pending.clear();
        revealed.clear();
        finishRunning();
    }

    private record Visible(View view, int top, int left) {}

    private boolean revealVisible() {
        if (!host.isShown()) return true;
        // Determine visibility after the final layout, including ancestor scroll offsets and pager clips.
        // Start at alpha zero only on this frame. A detached page never has invisible, stranded rows.
        List<Visible> batch = null;
        for (Iterator<Map.Entry<View, Long>> it = pending.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            View view = entry.getKey();
            if (!view.isShown() || !view.getGlobalVisibleRect(bounds) || bounds.isEmpty()) continue;
            if (batch == null) batch = new ArrayList<>();
            batch.add(new Visible(view, bounds.top, bounds.left));
            revealed.add(entry.getValue());
            it.remove();
        }
        if (pending.isEmpty()) stopObserving();
        if (batch != null) {
            batch.sort(Comparator.comparingInt(Visible::top).thenComparingInt(Visible::left));
            for (int i = 0; i < batch.size(); i++) start(batch.get(i).view(), i, batch.size());
        }
        return true;
    }

    private void start(View view, int index, int count) {
        ObjectAnimator animator = StaggeredFadeIn.create(view, index, count);
        running.put(view, animator);
        animator.addListener(new AnimatorListener() {
            @Override public void onAnimationEnd(@NonNull Animator animation) {
                running.remove(view, animator);
            }
        });
        animator.start();
    }

    private void finishRunning() {
        for (View view : List.copyOf(running.keySet())) release(view);
    }

    private void observe() {
        if (tree != null || pending.isEmpty() || !host.isAttachedToWindow()) return;
        tree = host.getViewTreeObserver();
        tree.addOnPreDrawListener(beforeDraw);
    }

    private void stopObserving() {
        if (tree != null && tree.isAlive()) tree.removeOnPreDrawListener(beforeDraw);
        tree = null;
    }

    @Override public void onViewAttachedToWindow(View v) { observe(); }

    @Override public void onViewDetachedFromWindow(View v) {
        stopObserving();
        finishRunning();
    }
}
