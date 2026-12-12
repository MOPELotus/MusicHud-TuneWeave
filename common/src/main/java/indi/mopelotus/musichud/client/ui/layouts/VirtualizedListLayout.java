package indi.mopelotus.musichud.client.ui.layouts;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.FrameLayout;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
import indi.mopelotus.musichud.client.utils.ui.Easing;

import java.util.*;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Generic windowing list: only views inside the visible window (plus a small buffer) exist.
 * Items are keyed by the adapter-provided {@code long} id, which must be unique across the
 * whole list; duplicates collapse the index/view maps and corrupt layout.
 */
public class VirtualizedListLayout<T, V extends View> extends FrameLayout {
    private static final long ANIMATION_DURATION = 400;

    public interface Adapter<T, V extends View> {
        long idOf(T item);

        V createItem(ViewGroup parent);

        void clearItem(V view);

        void bindItem(V view, T item);

        /** Id currently bound to {@code view}, or {@code -1} when unbound. Used for height caching. */
        long boundIdOf(V view);

        /** Card grids animate individual children instead of fading the row as well. */
        default boolean revealRows() { return true; }
    }

    private final Adapter<T, V> adapter;
    private final StaggeredRevealQueue reveals = new StaggeredRevealQueue(this);
    private List<T> items = List.of();
    private Map<Long, Integer> indexById = Map.of();
    private final Map<Long, V> activeViews = new HashMap<>();
    private final Deque<V> viewPool = new ArrayDeque<>();
    private final Map<Long, Integer> heightByItemId = new HashMap<>();
    private final List<PendingRemoval<V>> pendingRemovals = new ArrayList<>();
    private final Map<Long, AnimatorSet> runningAnimations = new HashMap<>();
    private final Deque<V> pendingRecycle = new ArrayDeque<>();
    private boolean recyclePosted;
    private int scrollY;
    private int viewportHeight;
    private int defaultItemHeight;
    private int measuredWidth = -1;
    private boolean animationsEnabled = true;
    private final Runnable recycleRunnable = this::flushPendingRecycle;
    private final Runnable remeasureRunnable = () -> { rebuildWindow(); requestLayout(); };
    private boolean needsWindowRemeasure;
    private boolean fastScroll;

    private record PendingRemoval<V extends View>(long id, V view, int index) {
    }

    public VirtualizedListLayout(Context context, Adapter<T, V> adapter) {
        super(context);
        this.adapter = adapter;
        defaultItemHeight = dp(64);
    }

    public void setDefaultItemHeight(int height) {
        if (height <= 0) throw new IllegalArgumentException("Item height must be positive");
        defaultItemHeight = height;
        requestLayout();
    }

    public void setAnimationsEnabled(boolean enabled) {
        animationsEnabled = enabled;
        if (!enabled) settleAnimations();
    }

    public void resetItems(List<T> newItems) {
        List<T> clean = filterNull(newItems);
        Map<Long, Integer> nextIndex = rebuildIndex(clean);
        reveals.clear();
        fastScroll = false;
        settleAnimations();
        removeCallbacks(recycleRunnable);
        flushPendingRecycle();
        for (V view : activeViews.values()) adapter.clearItem(view);
        removeAllViews();
        activeViews.clear();
        viewPool.clear();
        heightByItemId.clear();
        items = clean;
        indexById = nextIndex;
        rebuildWindow();
    }

    public void syncItems(List<T> newItems) {
        Map<Long, Integer> oldIndex = indexById;
        List<T> cleanItems = filterNull(newItems);
        Map<Long, Integer> newIndex = rebuildIndex(cleanItems);
        settleAnimations();
        for (long id : oldIndex.keySet()) {
            if (!newIndex.containsKey(id)) {
                reveals.forget(id);
                removeItem(id, oldIndex.get(id));
            }
        }
        items = cleanItems;
        indexById = newIndex;
        // Bulk loads use the same viewport pass as scrolling. Avoid a full window scan per new id.
        if (animationsEnabled && isAttachedToWindow() && !oldIndex.isEmpty()
                && newIndex.size() == oldIndex.size() + 1 && newIndex.keySet().containsAll(oldIndex.keySet())) {
            for (long id : newIndex.keySet()) {
                if (!oldIndex.containsKey(id)) addItem(id, newIndex.get(id));
            }
        }
        for (var entry : activeViews.entrySet()) {
            Integer index = indexById.get(entry.getKey());
            if (index != null) adapter.bindItem(entry.getValue(), items.get(index));
        }
        rebuildWindow();
    }

    /**
     * Replaces item data and rebinds already-visible views in place, without touching the
     * window/recycle machinery. Use this for state/progress updates that keep the same ids;
     * it avoids the recycling churn of {@link #syncItems}.
     */
    public void updateItems(List<T> newItems) {
        List<T> cleanItems = filterNull(newItems);
        Map<Long, Integer> nextIndex = rebuildIndex(cleanItems);
        if (!indexById.equals(nextIndex)) {
            syncItems(cleanItems);
            return;
        }
        items = cleanItems;
        indexById = nextIndex;
        heightByItemId.clear();
        for (Map.Entry<Long, V> entry : activeViews.entrySet()) {
            Integer index = indexById.get(entry.getKey());
            if (index != null) {
                adapter.bindItem(entry.getValue(), cleanItems.get(index));
            }
        }
        requestLayout();
    }

    public void updateWindow(int scrollY, int viewportHeight) {
        moveWindow(scrollY, viewportHeight);
    }

    /** A posted update would draw the old window at the new scroll position for one frame. */
    protected final void updateWindowBeforeDraw(int top, int height) {
        if (!moveWindow(top, height) || getWidth() <= 0) return;
        // Pre-draw follows the ancestor layout. Fill newly bound rows now, keeping the
        // current parent bounds. The requested traversal reconciles any height changes.
        measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        layout(getLeft(), getTop(), getRight(), getBottom());
    }

    private boolean moveWindow(int top, int height) {
        boolean jumping = viewportHeight > 0 && height > 0 &&
                Math.abs((long) top - scrollY) >= Math.max(1, defaultItemHeight / 3);
        scrollY = top;
        viewportHeight = Math.max(0, height);
        boolean changed = rebuildWindow(false, true);
        if (jumping) {
            // Settle even the rows that stayed attached: a rapid wheel gesture may
            // overtake the original page's staggered entrance before it completes.
            reveals.finishBatch();
            fastScroll |= changed;
        }
        if (changed) requestLayout();
        return changed;
    }

    /**
     * Rebinds the active view of {@code id} in place (state/progress updates), if visible.
     * Does not clear first, so state updates don't trigger appear/disappear animations.
     */
    public void notifyItemChanged(long id) {
        V view = activeViews.get(id);
        Integer index = indexById.get(id);
        if (view == null || index == null) {
            return;
        }
        adapter.bindItem(view, items.get(index));
        heightByItemId.remove(id);
        requestLayout();
    }

    private List<T> filterNull(List<T> list) {
        if (list == null) return List.of();
        return list.stream().filter(Objects::nonNull).toList();
    }

    private Map<Long, Integer> rebuildIndex(List<T> list) {
        Map<Long, Integer> map = new HashMap<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            T item = list.get(i);
            if (item != null) {
                long id = adapter.idOf(item);
                if (map.put(id, i) != null) throw new IllegalArgumentException("Duplicate list item id: " + id);
            }
        }
        return map;
    }

    private void rebuildWindow() { rebuildWindow(true); }

    private void rebuildWindow(boolean requestMeasure) { rebuildWindow(requestMeasure, true); }

    private boolean rebuildWindow(boolean requestMeasure, boolean recycleOutsideWindow) {
        List<Long> ids = layoutIds();
        int buffer = defaultItemHeight * 2;
        int top = scrollY - buffer;
        int bottom = scrollY + viewportHeight + buffer;

        int start = ids.size();
        int acc = 0;
        for (int i = 0; i < ids.size(); i++) {
            int h = layoutHeight(ids.get(i));
            if (acc + h > top) {
                start = i;
                break;
            }
            acc += h;
        }
        int end = ids.size() - 1;
        acc = 0;
        for (int i = 0; i < ids.size(); i++) {
            acc += layoutHeight(ids.get(i));
            if (acc >= bottom) {
                end = i;
                break;
            }
        }

        boolean changed = false;
        Set<Long> needed = new HashSet<>();
        for (int i = start; i <= end; i++) {
            needed.add(ids.get(i));
        }
        for (var it = activeViews.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (recycleOutsideWindow && !needed.contains(entry.getKey())
                    && !runningAnimations.containsKey(entry.getKey())) {
                changed = true;
                recycleView(entry.getValue());
                it.remove();
            }
        }
        for (long id : needed) {
            if (!activeViews.containsKey(id) && !isPendingRemoval(id)) {
                changed = true;
                activeViews.put(id, obtainView(id));
            }
        }
        if (requestMeasure) requestLayout();
        return changed;
    }

    private boolean isPendingRemoval(long id) {
        for (PendingRemoval<V> pr : pendingRemovals) {
            if (pr.id() == id) {
                return true;
            }
        }
        return false;
    }

    private V obtainView(long id) {
        Integer idx = indexById.get(id);
        T data = idx != null ? items.get(idx) : null;
        V view = pendingRecycle.pollFirst();
        if (view == null) {
            view = viewPool.poll();
            if (view == null) {
                view = adapter.createItem(this);
            }
            addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        // recycleView already cleared both deferred and pooled bindings.
        if (data != null) {
            adapter.bindItem(view, data);
        }
        view.setAlpha(1f);
        if (adapter.revealRows()) reveals.queue(view, id);
        return view;
    }

    /**
     * Defers recycling: removes the view on a separate post to avoid nested removeView while
     * scrolling/layout/drawing (which can break tooltip teardown).
     */
    private void recycleView(V view) {
        if (pendingRecycle.contains(view)) return;
        reveals.release(view);
        adapter.clearItem(view);
        pendingRecycle.add(view);
        if (!recyclePosted) {
            recyclePosted = true;
            post(recycleRunnable);
        }
    }

    private void flushPendingRecycle() {
        recyclePosted = false;
        V view;
        while ((view = pendingRecycle.poll()) != null) {
            if (view.getParent() != null) {
                removeView(view);
            }
            viewPool.add(view);
        }
    }

    private void removeItem(long id, int index) {
        V view = activeViews.remove(id);
        if (view == null) {
            heightByItemId.remove(id);
            return;
        }
        reveals.release(view);
        AnimatorSet running = runningAnimations.remove(id);
        if (running != null) {
            running.cancel();
            recycleView(view);
            heightByItemId.remove(id);
            return;
        }
        if (!animationsEnabled || !isAttachedToWindow()) {
            recycleView(view);
            heightByItemId.remove(id);
            return;
        }
        pendingRemovals.add(new PendingRemoval<>(id, view, index));
        pendingRemovals.sort(Comparator.comparingInt(PendingRemoval::index));
        animateRemoval(id, view);
    }

    private void addItem(long id, int index) {
        if (!isIndexInWindow(index) || isPendingRemoval(id) || activeViews.containsKey(id)) {
            return;
        }

        T data = items.get(index);
        V view = viewPool.poll();
        if (view == null) {
            view = adapter.createItem(this);
        } else {
            adapter.clearItem(view);
        }
        adapter.bindItem(view, data);
        view.setAlpha(0f);
        int width = getWidth();
        if (width > 0) {
            view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        } else {
            view.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        int targetHeight = view.getMeasuredHeight() > 0 ? view.getMeasuredHeight() : defaultItemHeight;
        heightByItemId.put(id, targetHeight);
        addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, 0));
        activeViews.put(id, view);
        reveals.markRevealed(id);
        animateInsertion(id, view, targetHeight);
    }

    private boolean isIndexInWindow(int index) {
        int buffer = defaultItemHeight * 2;
        int top = scrollY - buffer;
        int bottom = scrollY + viewportHeight + buffer;
        int acc = 0;
        for (int i = 0; i < items.size(); i++) {
            int h = layoutHeight(adapter.idOf(items.get(i)));
            if (i == index) {
                return acc + h > top && acc < bottom;
            }
            acc += h;
        }
        return false;
    }

    private void animateInsertion(long id, V view, int targetHeight) {
        ValueAnimator heightAnim = ValueAnimator.ofFloat(0, targetHeight);
        heightAnim.setDuration(ANIMATION_DURATION);
        heightAnim.setInterpolator(Easing.EASE_IN_OUT_QUINT);
        heightAnim.addUpdateListener(anim -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            lp.height = Math.round((float) anim.getAnimatedValue());
            view.setLayoutParams(lp);
        });
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 1f);
        alphaAnim.setDuration(ANIMATION_DURATION);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(heightAnim, alphaAnim);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (runningAnimations.get(id) != animation) return;
                runningAnimations.remove(id);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                lp.height = WRAP_CONTENT;
                view.setLayoutParams(lp);
                view.setAlpha(1f);
                heightByItemId.put(id, targetHeight);
                requestLayout();
            }
        });
        runningAnimations.put(id, set);
        set.start();
    }

    private void animateRemoval(long id, V view) {
        int start = heightByItemId.getOrDefault(id, defaultItemHeight);
        ValueAnimator heightAnim = ValueAnimator.ofFloat(start, 0);
        heightAnim.setDuration(ANIMATION_DURATION);
        heightAnim.setInterpolator(Easing.EASE_IN_OUT_QUINT);
        heightAnim.addUpdateListener(anim -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            lp.height = Math.round((float) anim.getAnimatedValue());
            view.setLayoutParams(lp);
        });
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0f);
        alphaAnim.setDuration(ANIMATION_DURATION);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(heightAnim, alphaAnim);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (runningAnimations.get(id) != animation) return;
                runningAnimations.remove(id);
                pendingRemovals.removeIf(pr -> pr.id() == id);
                heightByItemId.remove(id);
                recycleViewIfAttached(view);
                requestLayout();
            }
        });
        runningAnimations.put(id, set);
        set.start();
    }

    private void recycleViewIfAttached(V view) {
        if (view.getParent() != null) {
            recycleView(view);
        }
    }

    private List<Long> layoutIds() {
        List<Long> ids = new ArrayList<>(items.size() + pendingRemovals.size());
        int pendingIdx = 0;
        for (int i = 0; i < items.size(); i++) {
            while (pendingIdx < pendingRemovals.size() && pendingRemovals.get(pendingIdx).index() <= i) {
                ids.add(pendingRemovals.get(pendingIdx++).id());
            }
            ids.add(adapter.idOf(items.get(i)));
        }
        while (pendingIdx < pendingRemovals.size()) {
            ids.add(pendingRemovals.get(pendingIdx++).id());
        }
        return ids;
    }

    private V viewForId(long id) {
        V view = activeViews.get(id);
        if (view != null) {
            return view;
        }
        for (PendingRemoval<V> pr : pendingRemovals) {
            if (pr.id() == id) {
                return pr.view();
            }
        }
        return null;
    }

    private int layoutHeight(long id) {
        V view = viewForId(id);
        if (view != null && view.getLayoutParams() != null && runningAnimations.containsKey(id)) {
            return view.getLayoutParams().height;
        }
        return heightByItemId.getOrDefault(id, defaultItemHeight);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width == 0) {
            // Weighted LinearLayout parents first probe with an unspecified zero width.
            // Wrapped rows are temporarily taller there; recycling from those heights
            // repeatedly cancels visible image requests before the final width arrives.
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            int total = 0;
            for (long id : layoutIds()) total += layoutHeight(id);
            setMeasuredDimension(getMeasuredWidth(), total);
            return;
        }
        if (width != measuredWidth) {
            measuredWidth = width;
            heightByItemId.clear();
        }
        // Measuring a wrapped row may change which later rows fit in the window.
        // Reconcile here, so shrinking rows or widening the screen cannot leave a blank
        // viewport until the user scrolls. Bound work during pathological resize cascades.
        needsWindowRemeasure = false;
        for (int pass = 0; pass < 8; pass++) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            for (var entry : activeViews.entrySet()) {
                V view = entry.getValue();
                long id = entry.getKey();
                if (!runningAnimations.containsKey(id) && view.getMeasuredHeight() > 0) {
                    heightByItemId.put(id, view.getMeasuredHeight());
                }
            }
            Set<Long> measuredIds = Set.copyOf(activeViews.keySet());
            // A weighted ancestor can measure us at a nonzero intrinsic width and then
            // at the final width. Keep existing bindings through all those probes: a
            // temporarily taller row must not cancel an image that is visible at layout.
            rebuildWindow(false, false);
            if (measuredIds.equals(activeViews.keySet())) break;
            if (pass == 7) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                needsWindowRemeasure = true;
            }
        }
        int total = 0;
        for (long id : layoutIds()) {
            total += layoutHeight(id);
        }
        setMeasuredDimension(getMeasuredWidth(), total);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        // Layout follows the final measure. Prune the union retained during probes now,
        // so real viewport shrink/resize still recycles rows and keeps the list bounded.
        rebuildWindow(false);
        if (fastScroll) {
            // Measurement can bring additional rows into this same window.
            reveals.finishBatch();
            fastScroll = false;
        }
        if (needsWindowRemeasure) {
            needsWindowRemeasure = false;
            removeCallbacks(remeasureRunnable);
            post(remeasureRunnable);
        }
        int width = r - l;
        // Collapse any attached child that is not part of the current layout set. Views queued
        // for deferred recycling would otherwise keep their previous bounds and linger as a
        // stray, un-laid-out box.
        var ids = layoutIds();
        Set<V> laidOut = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (long id : ids) {
            V view = viewForId(id);
            if (view != null) laidOut.add(view);
        }
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!laidOut.contains(child)) child.layout(0, 0, 0, 0);
        }
        int y = 0;
        for (long id : ids) {
            int h = layoutHeight(id);
            V view = viewForId(id);
            if (view != null) {
                view.layout(0, y, width, y + h);
            }
            y += h;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        rebuildWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        // Cached route pages can attach again. Preserve settled rows and their bindings.
        fastScroll = false;
        settleAnimations();
        removeCallbacks(recycleRunnable);
        removeCallbacks(remeasureRunnable);
        flushPendingRecycle();
        super.onDetachedFromWindow();
    }

    private void settleAnimations() {
        var settling = Set.copyOf(runningAnimations.keySet());
        var animations = new ArrayList<>(runningAnimations.values());
        runningAnimations.clear(); // Cancel also fires end callbacks.
        animations.forEach(Animator::cancel);
        for (PendingRemoval<V> pending : pendingRemovals) {
            recycleView(pending.view());
            heightByItemId.remove(pending.id());
        }
        pendingRemovals.clear();
        for (long id : settling) {
            V view = activeViews.get(id);
            if (view == null) continue;
            view.getLayoutParams().height = WRAP_CONTENT;
            view.setAlpha(1f);
            view.requestLayout();
        }
    }
}
