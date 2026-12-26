package indi.mopelotus.musichud.client.ui.layouts;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Rect;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.FrameLayout;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.client.utils.ui.StaggeredFadeIn;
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
    private List<T> items = List.of();
    private List<Long> cachedLayoutIds;
    private Map<Long, Integer> indexById = Map.of();
    private final Map<Long, V> activeViews = new HashMap<>();
    private final Deque<V> viewPool = new ArrayDeque<>();
    private final Map<Long, Integer> heightByItemId = new HashMap<>();
    private final List<PendingRemoval<V>> pendingRemovals = new ArrayList<>();
    private final Map<Long, AnimatorSet> runningAnimations = new HashMap<>();
    private final Map<V, ObjectAnimator> revealAnimations = new IdentityHashMap<>();
    private final Set<Long> revealedIds = new HashSet<>();
    private final Set<Long> pendingRevealIds = new LinkedHashSet<>();
    public enum RevealMode { NONE, STAGGERED, TOGETHER }
    private RevealMode revealMode;
    private boolean revealPosted;
    private StagedLayoutTransition itemTransition;
    private final Deque<V> pendingRecycle = new ArrayDeque<>();
    private final Rect viewportRect = new Rect();
    private final ViewTreeObserver.OnScrollChangedListener viewportScrollListener = this::scheduleViewportUpdate;
    private ViewTreeObserver observedViewportTree;
    private boolean autoUpdateWindow;
    private boolean viewportUpdatePosted;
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
        setRevealMode(adapter.revealRows() ? RevealMode.TOGETHER : RevealMode.NONE);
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

    public void setItemTransition(StagedLayoutTransition transition) {
        itemTransition = transition;
    }

    public boolean hasRunningItemAnimations() {
        return !runningAnimations.isEmpty();
    }

    public void setStaggerNewViews(boolean enabled) {
        setRevealMode(enabled ? RevealMode.STAGGERED : RevealMode.NONE);
    }

    public void setRevealMode(RevealMode mode) {
        revealMode = mode;
        if (mode == RevealMode.NONE) {
            for (long id : pendingRevealIds) {
                V view = activeViews.get(id);
                if (view != null) view.setAlpha(1f);
            }
            pendingRevealIds.clear();
        }
    }

    /** Fades the realized rows in layout order, one batch-local delay curve per viewport. */
    public void staggerReveal() {
        if (!isShown()) return;
        int top = scrollY;
        int bottom = scrollY + viewportHeight;
        int rowTop = 0;
        List<Long> revealOrder = new ArrayList<>();
        for (long id : layoutIds()) {
            int rowBottom = rowTop + layoutHeight(id);
            boolean inViewport = viewportHeight <= 0 || (rowBottom > top && rowTop < bottom);
            rowTop = rowBottom;
            V view = activeViews.get(id);
            if (view == null || view.getVisibility() != VISIBLE) continue;
            if (revealMode == RevealMode.NONE || inViewport) {
                revealedIds.add(id);
                pendingRevealIds.remove(id);
                if (!runningAnimations.containsKey(id)) revealOrder.add(id);
            } else if (!revealedIds.contains(id)) {
                view.setAlpha(0f);
                pendingRevealIds.add(id);
            }
        }
        revealIds(revealOrder);
        schedulePendingReveal();
    }

    private void revealIds(List<Long> ids) {
        int count = ids.size();
        for (int i = 0; i < count; i++) {
            long id = ids.get(i);
            V view = activeViews.get(id);
            if (view == null || view.getVisibility() != VISIBLE) continue;
            cancelReveal(view);
            ObjectAnimator animator = StaggeredFadeIn.create(view, revealMode == RevealMode.TOGETHER ? 0 : i, count);
            revealAnimations.put(view, animator);
            animator.addListener(new AnimatorListener() {
                @Override
                public void onAnimationEnd(@NonNull Animator animation) {
                    if (revealAnimations.get(view) == animator) revealAnimations.remove(view);
                }
            });
            animator.start();
        }
    }

    private void cancelReveal(V view) {
        ObjectAnimator animator = revealAnimations.remove(view);
        if (animator != null) animator.cancel();
    }

    private final Runnable revealRunnable = this::flushPendingReveal;

    private void schedulePendingReveal() {
        if (revealMode == RevealMode.NONE || pendingRevealIds.isEmpty() || revealPosted || !isShown()) return;
        if (autoUpdateWindow && viewportUpdatePosted) return;
        revealPosted = true;
        post(revealRunnable);
    }

    private void flushPendingReveal() {
        revealPosted = false;
        if (revealMode == RevealMode.NONE || pendingRevealIds.isEmpty() || !isShown()) return;
        List<Long> batch = new ArrayList<>();
        for (long id : layoutIds()) {
            if (pendingRevealIds.contains(id) && activeViews.containsKey(id)
                    && !runningAnimations.containsKey(id)) batch.add(id);
        }
        if (batch.isEmpty()) return;
        batch.forEach(pendingRevealIds::remove);
        revealedIds.addAll(batch);
        revealIds(batch);
    }

    private void finishReveals() {
        removeCallbacks(revealRunnable);
        revealPosted = false;
        var animations = new ArrayList<>(revealAnimations.values());
        revealAnimations.clear();
        animations.forEach(Animator::cancel);
        for (var entry : activeViews.entrySet()) {
            entry.getValue().setAlpha(1f);
            revealedIds.add(entry.getKey());
        }
        pendingRevealIds.clear();
    }

    public void resetItems(List<T> newItems) {
        List<T> clean = filterNull(newItems);
        Map<Long, Integer> nextIndex = rebuildIndex(clean);
        finishReveals();
        revealedIds.clear();
        cachedLayoutIds = null;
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
        scheduleViewportUpdate();
        rebuildWindow();
    }

    public void syncItems(List<T> newItems) {
        syncItems(newItems, false);
    }

    public void syncItems(List<T> newItems, boolean filterChanged) {
        Map<Long, Integer> oldIndex = indexById;
        List<T> cleanItems = filterNull(newItems);
        Map<Long, Integer> newIndex = rebuildIndex(cleanItems);
        int inserted = newIndex.size();
        for (long id : oldIndex.keySet()) {
            if (!newIndex.containsKey(id)) {
                removeItem(id, oldIndex.get(id));
            } else {
                inserted--;
            }
        }
        // A rapid edit can bring a row back before its exit animation has finished.
        for (PendingRemoval<V> pending : List.copyOf(pendingRemovals)) {
            if (newIndex.containsKey(pending.id())) {
                AnimatorSet removal = runningAnimations.get(pending.id());
                if (removal != null) removal.end();
            }
        }
        for (var entry : activeViews.entrySet()) {
            Integer before = oldIndex.get(entry.getKey());
            Integer after = newIndex.get(entry.getKey());
            if (before != null && after != null && items.get(before) != cleanItems.get(after)) {
                adapter.bindItem(entry.getValue(), cleanItems.get(after));
                heightByItemId.remove(entry.getKey());
            }
        }
        cachedLayoutIds = null;
        items = cleanItems;
        indexById = newIndex;
        scheduleViewportUpdate();
        boolean fadeOnly = !filterChanged && revealMode == RevealMode.TOGETHER && inserted > 1;
        boolean staged = itemTransition != null && (filterChanged || !oldIndex.isEmpty()) && isShown();
        rebuildWindow(fadeOnly ? null : oldIndex, staged, true, true);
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
        cachedLayoutIds = null;
        items = cleanItems;
        indexById = nextIndex;
        // Keep measured heights above the viewport so progress updates don't shift the
        // scroll position. Bound rows are measured again after rebinding.
        for (Map.Entry<Long, V> entry : activeViews.entrySet()) {
            Integer index = indexById.get(entry.getKey());
            if (index != null) {
                adapter.bindItem(entry.getValue(), cleanItems.get(index));
            }
        }
        requestLayout();
        scheduleViewportUpdate();
    }

    public void updateWindow(int scrollY, int viewportHeight) {
        moveWindow(scrollY, viewportHeight);
    }

    /** Upstream 7cd9e2fb: nested scrolling ancestors are resolved from the list's visible rect. */
    public void updateWindowFromViewport() {
        if (!getLocalVisibleRect(viewportRect) || viewportRect.height() <= 0) {
            return;
        }
        updateWindow(viewportRect.top, viewportRect.height());
    }

    public void setAutoUpdateWindow(boolean enabled) {
        autoUpdateWindow = enabled;
        if (enabled) {
            if (isAttachedToWindow()) {
                observeViewport();
                updateWindowFromViewport();
            }
        } else {
            stopObservingViewport();
        }
    }

    private void scheduleViewportUpdate() {
        if (!autoUpdateWindow || viewportUpdatePosted) {
            return;
        }
        viewportUpdatePosted = true;
        OneShotPreDrawListener.add(this, () -> post(() -> {
            viewportUpdatePosted = false;
            if (autoUpdateWindow) {
                updateWindowFromViewport();
            }
        }));
    }

    private void observeViewport() {
        ViewTreeObserver tree = getViewTreeObserver();
        if (!tree.isAlive() || observedViewportTree == tree) {
            return;
        }
        stopObservingViewport();
        observedViewportTree = tree;
        tree.addOnScrollChangedListener(viewportScrollListener);
    }

    private void stopObservingViewport() {
        if (observedViewportTree != null && observedViewportTree.isAlive()) {
            observedViewportTree.removeOnScrollChangedListener(viewportScrollListener);
        }
        observedViewportTree = null;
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
            finishReveals();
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
        scheduleViewportUpdate();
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
        return rebuildWindow(null, false, requestMeasure, recycleOutsideWindow);
    }

    private boolean rebuildWindow(Map<Long, Integer> previous, boolean staged,
                                  boolean requestMeasure, boolean recycleOutsideWindow) {
        int buffer = defaultItemHeight * 2;
        int top = scrollY - buffer;
        int bottom = scrollY + viewportHeight + buffer;
        Set<Long> needed = new LinkedHashSet<>();
        // Cover both the current viewport and the space that exiting rows will free.
        int y = 0;
        int settledY = 0;
        for (long id : layoutIds()) {
            if (settledY >= bottom) break;
            int height = layoutHeight(id);
            y += height;
            if (!indexById.containsKey(id)) continue;
            if (y > top) needed.add(id);
            // Inserted rows initially measure zero. Budget their final height.
            settledY += runningAnimations.containsKey(id)
                    ? heightByItemId.getOrDefault(id, defaultItemHeight) : height;
        }
        boolean changed = false;
        for (var it = activeViews.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (recycleOutsideWindow && !needed.contains(entry.getKey())
                    && !runningAnimations.containsKey(entry.getKey())) {
                changed = true;
                pendingRevealIds.remove(entry.getKey());
                recycleView(entry.getValue());
                it.remove();
            }
        }
        for (long id : needed) {
            if (!activeViews.containsKey(id) && !isPendingRemoval(id)) {
                changed = true;
                if (animationsEnabled && isAttachedToWindow() && previous != null && !previous.containsKey(id)) {
                    if (staged || revealMode == RevealMode.NONE || !isShown()) {
                        animateNewItem(id, staged);
                        continue;
                    }
                }
                V view = obtainView(id);
                activeViews.put(id, view);
                if (revealMode != RevealMode.NONE && !revealedIds.contains(id)) {
                    view.setAlpha(0f);
                    pendingRevealIds.add(id);
                }
            }
        }
        schedulePendingReveal();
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
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp != null && lp.height != WRAP_CONTENT) {
            lp.height = WRAP_CONTENT;
            view.setLayoutParams(lp);
        }
        // recycleView already cleared both deferred and pooled bindings.
        if (data != null) {
            adapter.bindItem(view, data);
        }
        cancelReveal(view);
        view.setAlpha(1f);
        if (itemTransition != null) view.setTransitionAlpha(1f);
        return view;
    }

    /**
     * Defers recycling: removes the view on a separate post to avoid nested removeView while
     * scrolling/layout/drawing (which can break tooltip teardown).
     */
    private void recycleView(V view) {
        if (pendingRecycle.contains(view)) return;
        cancelReveal(view);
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
        cachedLayoutIds = null;
        revealedIds.remove(id);
        pendingRevealIds.remove(id);
        V view = activeViews.remove(id);
        if (view == null) {
            heightByItemId.remove(id);
            return;
        }
        cancelReveal(view);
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

    private void animateNewItem(long id, boolean staged) {
        V view = obtainView(id);
        if (staged) {
            view.setTransitionAlpha(0f);
            revealedIds.add(id);
        } else {
            view.setAlpha(0f);
        }
        int width = getWidth();
        view.measure(MeasureSpec.makeMeasureSpec(width, width > 0 ? MeasureSpec.EXACTLY : MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int targetHeight = view.getMeasuredHeight() > 0 ? view.getMeasuredHeight() : defaultItemHeight;
        heightByItemId.put(id, targetHeight);
        view.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, 0));
        activeViews.put(id, view);
        animateInsertion(id, view, targetHeight, staged);
    }

    private AnimatorSet itemAnimation(V view, int height, boolean entering, boolean staged) {
        ValueAnimator heightAnim = ValueAnimator.ofFloat(entering ? 0 : height, entering ? height : 0);
        ObjectAnimator alphaAnim;
        if (staged) {
            int phase = entering ? LayoutTransition.CHANGE_APPEARING : LayoutTransition.CHANGE_DISAPPEARING;
            heightAnim.setDuration(itemTransition.getDuration(phase));
            heightAnim.setInterpolator(itemTransition.getInterpolator(phase));
            alphaAnim = itemTransition.fade(view, entering);
        } else {
            heightAnim.setDuration(ANIMATION_DURATION);
            heightAnim.setInterpolator(Easing.EASE_IN_OUT_QUINT);
            alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, entering ? 1f : 0f);
            alphaAnim.setDuration(ANIMATION_DURATION);
        }
        heightAnim.addUpdateListener(anim -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            lp.height = Math.round((float) anim.getAnimatedValue());
            view.setLayoutParams(lp);
        });
        AnimatorSet set = new AnimatorSet();
        set.playTogether(heightAnim, alphaAnim);
        return set;
    }

    private void animateInsertion(long id, V view, int targetHeight, boolean staged) {
        AnimatorSet set = itemAnimation(view, targetHeight, true, staged);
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
                if (staged) scheduleViewportUpdate();
            }
        });
        runningAnimations.put(id, set);
        set.start();
    }

    private void animateRemoval(long id, V view) {
        int start = heightByItemId.getOrDefault(id, defaultItemHeight);
        AnimatorSet set = itemAnimation(view, start, false, itemTransition != null);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (runningAnimations.get(id) != animation) return;
                runningAnimations.remove(id);
                pendingRemovals.removeIf(pr -> pr.id() == id);
                cachedLayoutIds = null;
                heightByItemId.remove(id);
                recycleViewIfAttached(view);
                requestLayout();
                if (autoUpdateWindow) scheduleViewportUpdate();
                else if (pendingRemovals.isEmpty()) post(VirtualizedListLayout.this::rebuildWindow);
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
        if (cachedLayoutIds != null) return cachedLayoutIds;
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
        cachedLayoutIds = ids;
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
        if (view != null && view.getLayoutParams() != null && runningAnimations.containsKey(id)
                && view.getLayoutParams().height >= 0) {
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
            finishReveals();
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
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            if (autoUpdateWindow) {
                if (isAttachedToWindow()) observeViewport();
                scheduleViewportUpdate();
            }
            schedulePendingReveal();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (autoUpdateWindow) {
            observeViewport();
            scheduleViewportUpdate();
        }
        rebuildWindow();
        schedulePendingReveal();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopObservingViewport();
        viewportUpdatePosted = false;
        // Cached route pages can attach again. Preserve settled rows and their bindings.
        fastScroll = false;
        finishReveals();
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
        cachedLayoutIds = null;
        for (long id : settling) {
            V view = activeViews.get(id);
            if (view == null) continue;
            view.getLayoutParams().height = WRAP_CONTENT;
            view.setAlpha(1f);
            view.setTransitionAlpha(1f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.requestLayout();
        }
    }
}
