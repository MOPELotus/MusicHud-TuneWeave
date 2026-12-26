package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.FrameLayout;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.utils.ui.Easing;
import lombok.Getter;
import lombok.Setter;

import java.util.*;
import java.util.function.Function;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

/*
* 相较于Fragment在切换时保留了上下文
* */
@SuppressWarnings("unused")
public class RouterContainer extends FrameLayout {
    @Getter
    private static RouterContainer instance;

    private final Map<String, View> pageCache = new HashMap<>();
    private final Map<String, Function<Context, View>> pageFactories = new HashMap<>();
    private String currentPageKey = null;
    @Setter
    @Getter
    private int animationDuration = 300;
    private AnimationStyle animationStyle = AnimationStyle.FADE;
    private TransitionType transitionType = TransitionType.CROSS;
    private AnimatorSet currentAnimation = null;
    private OnPageChangeListener pageChangeListener;

    private final Stack<String> routeStack = new Stack<>();

    private int dynamicViewCounter = 0;

    private final Map<String, View> dynamicViews = new HashMap<>();

    private boolean isTransitioning = false;
    private String pendingNavigationKey = null;
    private long transitionGeneration;
    private long navigationGeneration;
    private Object detailGeneration;
    private final List<Animator> activeAnimations = new ArrayList<>();
    private String transitionTargetKey = null;
    private final Easing defaultEasing = Easing.EASE_IN_OUT_QUINT;

    public enum TransitionType {
        CROSS,
        SERIAL
    }

    public enum AnimationStyle {
        FADE {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();

                if (fromPage != null) {
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    fadeOut.setDuration(duration);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(fadeOut);
                }

                toPage.setAlpha(0f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                fadeIn.setDuration(duration);
                fadeIn.setInterpolator(interpolator);
                animators.add(fadeIn);

                return animators;
            }
        },

        SLIDE_LEFT {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();
                int width = toPage.getWidth();

                if (fromPage != null) {
                    ObjectAnimator slideOut = ObjectAnimator.ofFloat(fromPage, View.TRANSLATION_X,
                            0f, -width);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    slideOut.setDuration(duration);
                    fadeOut.setDuration(duration);
                    slideOut.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(slideOut);
                    animators.add(fadeOut);
                }

                toPage.setTranslationX(width);
                toPage.setAlpha(0f);
                ObjectAnimator slideIn = ObjectAnimator.ofFloat(toPage, View.TRANSLATION_X,
                        width, 0f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                slideIn.setDuration(duration);
                fadeIn.setDuration(duration);
                slideIn.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(slideIn);
                animators.add(fadeIn);

                return animators;
            }
        },

        SLIDE_RIGHT {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();
                int width = toPage.getWidth();

                if (fromPage != null) {
                    ObjectAnimator slideOut = ObjectAnimator.ofFloat(fromPage, View.TRANSLATION_X,
                            0f, width);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    slideOut.setDuration(duration);
                    fadeOut.setDuration(duration);
                    slideOut.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(slideOut);
                    animators.add(fadeOut);
                }

                toPage.setTranslationX(-width);
                toPage.setAlpha(0f);
                ObjectAnimator slideIn = ObjectAnimator.ofFloat(toPage, View.TRANSLATION_X,
                        -width, 0f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                slideIn.setDuration(duration);
                fadeIn.setDuration(duration);
                slideIn.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(slideIn);
                animators.add(fadeIn);

                return animators;
            }
        },

        SCALE {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();

                if (fromPage != null) {
                    ObjectAnimator scaleOutX = ObjectAnimator.ofFloat(fromPage, View.SCALE_X, 1f, 0.8f);
                    ObjectAnimator scaleOutY = ObjectAnimator.ofFloat(fromPage, View.SCALE_Y, 1f, 0.8f);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    scaleOutX.setDuration(duration);
                    scaleOutY.setDuration(duration);
                    fadeOut.setDuration(duration);
                    scaleOutX.setInterpolator(interpolator);
                    scaleOutY.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(scaleOutX);
                    animators.add(scaleOutY);
                    animators.add(fadeOut);
                }

                toPage.setScaleX(0.8f);
                toPage.setScaleY(0.8f);
                toPage.setAlpha(0f);
                ObjectAnimator scaleInX = ObjectAnimator.ofFloat(toPage, View.SCALE_X, 0.8f, 1f);
                ObjectAnimator scaleInY = ObjectAnimator.ofFloat(toPage, View.SCALE_Y, 0.8f, 1f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                scaleInX.setDuration(duration);
                scaleInY.setDuration(duration);
                fadeIn.setDuration(duration);
                scaleInX.setInterpolator(interpolator);
                scaleInY.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(scaleInX);
                animators.add(scaleInY);
                animators.add(fadeIn);

                return animators;
            }
        },

        SCALE_FADE_ROOT {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();

                if (fromPage != null) {
                    ObjectAnimator scaleOutX = ObjectAnimator.ofFloat(fromPage, View.SCALE_X, 1f, 0.97f);
                    ObjectAnimator scaleOutY = ObjectAnimator.ofFloat(fromPage, View.SCALE_Y, 1f, 0.97f);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    scaleOutX.setDuration(duration);
                    scaleOutY.setDuration(duration);
                    fadeOut.setDuration(duration);
                    scaleOutX.setInterpolator(interpolator);
                    scaleOutY.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(scaleOutX);
                    animators.add(scaleOutY);
                    animators.add(fadeOut);
                }

                toPage.setScaleX(0.97f);
                toPage.setScaleY(0.97f);
                toPage.setAlpha(0f);
                ObjectAnimator scaleInX = ObjectAnimator.ofFloat(toPage, View.SCALE_X, 0.97f, 1f);
                ObjectAnimator scaleInY = ObjectAnimator.ofFloat(toPage, View.SCALE_Y, 0.97f, 1f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                scaleInX.setDuration(duration);
                scaleInY.setDuration(duration);
                fadeIn.setDuration(duration);
                scaleInX.setInterpolator(interpolator);
                scaleInY.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(scaleInX);
                animators.add(scaleInY);
                animators.add(fadeIn);

                return animators;
            }
        },

        SCALE_FADE_PUSH {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();

                if (fromPage != null) {
                    ObjectAnimator scaleOutX = ObjectAnimator.ofFloat(fromPage, View.SCALE_X, 1f, 1.02f);
                    ObjectAnimator scaleOutY = ObjectAnimator.ofFloat(fromPage, View.SCALE_Y, 1f, 1.02f);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    scaleOutX.setDuration(duration);
                    scaleOutY.setDuration(duration);
                    fadeOut.setDuration(duration);
                    scaleOutX.setInterpolator(interpolator);
                    scaleOutY.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(scaleOutX);
                    animators.add(scaleOutY);
                    animators.add(fadeOut);
                }

                toPage.setScaleX(1.02f);
                toPage.setScaleY(1.02f);
                toPage.setAlpha(0f);
                ObjectAnimator scaleInX = ObjectAnimator.ofFloat(toPage, View.SCALE_X, 0.97f, 1f);
                ObjectAnimator scaleInY = ObjectAnimator.ofFloat(toPage, View.SCALE_Y, 0.97f, 1f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                scaleInX.setDuration(duration);
                scaleInY.setDuration(duration);
                fadeIn.setDuration(duration);
                scaleInX.setInterpolator(interpolator);
                scaleInY.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(scaleInX);
                animators.add(scaleInY);
                animators.add(fadeIn);

                return animators;
            }
        },

        SCALE_FADE_POP {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                List<Animator> animators = new ArrayList<>();

                if (fromPage != null) {
                    ObjectAnimator scaleOutX = ObjectAnimator.ofFloat(fromPage, View.SCALE_X, 1f, 0.97f);
                    ObjectAnimator scaleOutY = ObjectAnimator.ofFloat(fromPage, View.SCALE_Y, 1f, 0.97f);
                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(fromPage, View.ALPHA,
                            fromPage.getAlpha(), 0f);
                    scaleOutX.setDuration(duration);
                    scaleOutY.setDuration(duration);
                    fadeOut.setDuration(duration);
                    scaleOutX.setInterpolator(interpolator);
                    scaleOutY.setInterpolator(interpolator);
                    fadeOut.setInterpolator(interpolator);
                    animators.add(scaleOutX);
                    animators.add(scaleOutY);
                    animators.add(fadeOut);
                }

                toPage.setScaleX(0.97f);
                toPage.setScaleY(0.97f);
                toPage.setAlpha(0f);
                ObjectAnimator scaleInX = ObjectAnimator.ofFloat(toPage, View.SCALE_X, 1.02f, 1f);
                ObjectAnimator scaleInY = ObjectAnimator.ofFloat(toPage, View.SCALE_Y, 1.02f, 1f);
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(toPage, View.ALPHA, 0f, 1f);
                scaleInX.setDuration(duration);
                scaleInY.setDuration(duration);
                fadeIn.setDuration(duration);
                scaleInX.setInterpolator(interpolator);
                scaleInY.setInterpolator(interpolator);
                fadeIn.setInterpolator(interpolator);
                animators.add(scaleInX);
                animators.add(scaleInY);
                animators.add(fadeIn);

                return animators;
            }
        },

        NONE {
            @Override
            public List<Animator> createAnimators(View fromPage, View toPage,
                                                  int duration, TimeInterpolator interpolator) {
                return Collections.emptyList();
            }
        };

        /**
         * 创建过渡动画
         * @param fromPage 当前页面,可能为 null
         * @param toPage 目标页面
         * @param duration 动画持续时间
         * @param interpolator 缓动函数
         * @return 动画列表
         */
        public abstract List<Animator> createAnimators(@Nullable View fromPage, View toPage,
                                                       int duration, TimeInterpolator interpolator);
    }

    public interface OnPageChangeListener {
        void onPageChangeStart(@Nullable String fromKey, @NonNull String toKey);
        void onPageChangeEnd(@NonNull String pageKey);

        /**
         * 在页面结构发生变更（旧页面退出/删除、新页面添加）的前一帧同步触发，
         * 供外部对会影响布局的操作做帧对齐（例如侧边栏的 show/hide）。
         */
        default void onBeforeSwap(@Nullable String fromKey, @NonNull String toKey, @NonNull TransitionType type) {}

        /**
         * 过渡刚开始（两帧对齐钩子 {@link #onBeforeSwap} 之前、离场动画播放前）触发，
         * 供外部提前启动某些动画（例如提前进行右侧歌词栏的隐藏动画）。
         */
        default void onTransitionStart(@Nullable String fromKey, @NonNull String toKey, @NonNull TransitionType type) {}
    }

    public interface RouteAware {
        default void onRoutePushed() {}

        default void onRoutePopped() {}
    }

    /** Dynamic pages that rebind their own data when the login session changes. */
    public interface RefreshesOnLogin {}

    private boolean hasAccountBoundDetails() {
        for (String key : routeStack) {
            View page = dynamicViews.get(key);
            if (page != null && !(page instanceof RefreshesOnLogin)) return true;
        }
        return false;
    }

    /** Leave the selected tab in place and let its root refresh for the current account. */
    public void discardStaleDetails() {
        if (detailGeneration == MusicEntityCache.captureGeneration() || !hasAccountBoundDetails()) return;
        String root = routeStack.firstElement();
        if (!pageFactories.containsKey(root)) return;
        // Do not animate an old account's data or attach a pending stale page for its exit.
        clearRoutes();
        navigateToRoot(root, AnimationStyle.NONE);
    }

    private static void notifyRoutePushed(@Nullable View view) {
        if (view instanceof RouteAware aware) {
            aware.onRoutePushed();
        }
    }

    private static void notifyRoutePopped(@Nullable View view) {
        if (view instanceof RouteAware aware) {
            aware.onRoutePopped();
        }
    }

    public RouterContainer(Context context) {
        super(context);
        RouterContainer thisInstance = this;
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                instance = thisInstance;
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (instance == thisInstance) instance = null;
                cancelTransition(true);
            }
        });
    }

    public void registerPage(@NonNull String key, @NonNull Function<Context, View> factory) {
        pageFactories.put(key, factory);
    }

    public void navigateToRoot(@NonNull String key) {
        navigateToRoot(key, null);
    }

    public void navigateToRoot(@NonNull String key, @Nullable AnimationStyle animationStyle) {
        if (!pageFactories.containsKey(key)) {
            throw new IllegalArgumentException("Page not registered: " + key);
        }

        // A tab click supersedes queued detail actions, even when reselecting the incoming tab.
        navigationGeneration++;
        applyRootNavigation(key, animationStyle);
    }

    private void applyRootNavigation(@NonNull String key, @Nullable AnimationStyle animationStyle) {
        if (key.equals(currentPageKey) && !isTransitioning) {
            return;
        }

        // Ignore a duplicate navigation while the same target is transitioning or already pending,
        // so the page cannot interrupt itself and flicker.
        if (isTransitioning && (key.equals(transitionTargetKey) || key.equals(pendingNavigationKey))) {
            return;
        }

        // Keep the visible sub-page as the exit page so the outgoing animation has something to
        // animate; the deeper ones are not visible and can go right away. finishTransition removes it.
        boolean animateExit = !isTransitioning;
        View exitPage = null;
        while (!routeStack.empty()) {
            String popKey = routeStack.pop();
            View view = dynamicViews.get(popKey);
            if (view != null) {
                notifyRoutePopped(view);
                if (animateExit && exitPage == null) {
                    exitPage = view;
                } else {
                    removeView(view);
                }
            }
        }

        if (isTransitioning) {
            pendingNavigationKey = key;
            transitionTargetKey = key;
            if (currentAnimation != null && currentAnimation.isRunning()) {
                currentAnimation.end();
            }
            return;
        }

        isTransitioning = true;
        transitionTargetKey = key;

        if (pageChangeListener != null) {
            pageChangeListener.onPageChangeStart(currentPageKey, key);
        }

        View targetPage = getOrCreatePage(key);
        View currentPage = exitPage != null ? exitPage
                : currentPageKey != null ? pageCache.get(currentPageKey) : null;
        routeStack.push(key);

        AnimationStyle effectiveStyle = animationStyle != null ? animationStyle : this.animationStyle;

        driveTransition(currentPage, targetPage, key, effectiveStyle, null);
    }

    public void pushNavigate(@NonNull View view) {
        pushNavigate(view, AnimationStyle.SCALE_FADE_PUSH);
    }

    public void pushNavigate(@NonNull View view, @Nullable AnimationStyle animationStyle) {
        Object account = MusicEntityCache.captureGeneration();
        if (isTransitioning) {
            long generation = navigationGeneration;
            deferEnter(() -> {
                if (generation == navigationGeneration && account == MusicEntityCache.captureGeneration()) {
                    pushNavigate(view, animationStyle);
                }
            });
            return;
        }

        if (!hasAccountBoundDetails()) detailGeneration = account;
        String dynamicKey = "dynamic_" + (dynamicViewCounter++);

        view.setVisibility(GONE);
        view.setAlpha(0f);
        dynamicViews.put(dynamicKey, view);

        isTransitioning = true;

        View currentPage = getCurrentViewFromStack();

        if (pageChangeListener != null) {
            pageChangeListener.onPageChangeStart(currentPageKey, dynamicKey);
        }

        routeStack.push(dynamicKey);
        notifyRoutePushed(view);

        AnimationStyle effectiveStyle = animationStyle != null ? animationStyle : AnimationStyle.SCALE_FADE_PUSH;

        driveTransition(currentPage, view, dynamicKey, effectiveStyle, null);
    }

    public void popNavigate() {
        popNavigate(AnimationStyle.SCALE_FADE_POP);
    }

    public void popNavigate(@Nullable AnimationStyle animationStyle) {
        if (routeStack.size() <= 1) {
            return;
        }

        if (isTransitioning) {
            long generation = navigationGeneration;
            deferEnter(() -> {
                if (generation == navigationGeneration) popNavigate(animationStyle);
            });
            return;
        }

        isTransitioning = true;

        String currentKey = routeStack.pop();
        View currentPage = getViewByKey(currentKey);

        String parentKey = routeStack.peek();
        View parentPage = getViewByKey(parentKey);

        if (parentPage == null) {
            routeStack.push(currentKey);
            isTransitioning = false;
            return;
        }

        notifyRoutePopped(currentPage);
        if (pageChangeListener != null) {
            pageChangeListener.onPageChangeStart(currentKey, parentKey);
        }

        AnimationStyle effectiveStyle = animationStyle != null ? animationStyle : AnimationStyle.SCALE_FADE_POP;

        driveTransition(currentPage, parentPage, parentKey, effectiveStyle, null);
    }

    private View getViewByKey(Object key) {
        if (key instanceof String keyStr) {
            if (keyStr.startsWith("dynamic_")) {
                return dynamicViews.get(keyStr);
            } else {
                return pageCache.get(keyStr);
            }
        }
        return null;
    }

    private View getCurrentViewFromStack() {
        if (routeStack.isEmpty()) {
            return null;
        }
        String currentKey = routeStack.peek();
        return getViewByKey(currentKey);
    }

    private View getOrCreatePage(@NonNull String key) {
        View page = pageCache.get(key);
        if (page == null) {
            Function<Context, View> factory = pageFactories.get(key);
            if (factory != null) {
                page = factory.apply(getContext());
                page.setVisibility(GONE);
                page.setAlpha(0f);
                pageCache.put(key, page);
            }
        }
        return page;
    }

    /**
     * 帧对齐的页面结构变更驱动。
     * <p>通过 {@link OnPageChangeListener#onBeforeSwap} 钩子做帧对齐，并把新视图的
     * addView 用 post 推迟到下一帧，避免影响布局的切换与页面 addView 同帧重排：
     * <ul>
     *     <li>SERIAL：先播旧视图离场；离场结束、旧视图 GONE（删除）的前一帧触发钩子，
     *         post 下一帧再 addView 并入场。</li>
     *     <li>CROSS：第一帧触发钩子并让旧视图开始淡出，post 下一帧再 addView 并入场（重叠即交叉）。</li>
     * </ul>
     */
    private void driveTransition(@Nullable View fromPage, @NonNull View toPage, String toKey,
                                 @Nullable AnimationStyle customStyle, @Nullable Easing customEasing) {
        AnimationStyle style = customStyle != null ? customStyle : animationStyle;
        Easing easing = customEasing != null ? customEasing : defaultEasing;
        TransitionType type = transitionType;
        final String fromKey = currentPageKey;
        final long generation = ++transitionGeneration;
        transitionTargetKey = toKey;

        if (pageChangeListener != null) {
            pageChangeListener.onTransitionStart(fromKey, toKey, type);
        }

        List<Animator> all = style.createAnimators(fromPage, toPage, animationDuration, easing);
        List<Animator> exitAnims = filterExit(all, fromPage);
        List<Animator> enterAnims = filterEnter(all, toPage);

        if (type == TransitionType.SERIAL) {
            if (exitAnims.isEmpty()) {
                fireBeforeSwap(fromKey, toKey, type);
                runEnter(fromPage, toPage, toKey, enterAnims, generation);
                return;
            }
            AnimatorSet exitSet = new AnimatorSet();
            exitSet.playTogether(exitAnims);
            final View finalFromPage = fromPage;
            exitSet.addListener(new AnimatorListener() {
                @Override
                public void onAnimationEnd(@NonNull Animator animation) {
                    if (generation != transitionGeneration) return;
                    // SERIAL：钩子须在删除旧视图、添加新视图的前一帧触发（旧页离场结束后）
                    fireBeforeSwap(fromKey, toKey, type);
                    hideView(finalFromPage);
                    deferEnter(() -> runEnter(finalFromPage, toPage, toKey, enterAnims, generation));
                }
            });
            currentAnimation = exitSet;
            activeAnimations.add(exitSet);
            exitSet.start();
        } else {
            // CROSS：第一帧触发钩子并让旧视图开始淡出，addView 推迟到下一帧
            fireBeforeSwap(fromKey, toKey, type);
            if (!exitAnims.isEmpty()) {
                AnimatorSet exitSet = new AnimatorSet();
                exitSet.playTogether(exitAnims);
                activeAnimations.add(exitSet);
                exitSet.start();
            }
            deferEnter(() -> runEnter(fromPage, toPage, toKey, enterAnims, generation));
        }
    }

    void deferEnter(Runnable enter) {
        post(enter);
    }

    private void fireBeforeSwap(@Nullable String fromKey, @NonNull String toKey, @NonNull TransitionType type) {
        if (pageChangeListener != null) {
            pageChangeListener.onBeforeSwap(fromKey, toKey, type);
        }
    }

    private List<Animator> filterExit(List<Animator> animators, @Nullable View fromPage) {
        if (fromPage == null) {
            return Collections.emptyList();
        }
        List<Animator> result = new ArrayList<>();
        for (Animator animator : animators) {
            if (animator instanceof ObjectAnimator oa && oa.getTarget() == fromPage) {
                result.add(animator);
            }
        }
        return result;
    }

    private List<Animator> filterEnter(List<Animator> animators, View toPage) {
        List<Animator> result = new ArrayList<>();
        for (Animator animator : animators) {
            if (animator instanceof ObjectAnimator oa && oa.getTarget() == toPage) {
                result.add(animator);
            }
        }
        return result;
    }

    private void runEnter(@Nullable View fromPage, @NonNull View toPage, String toKey,
                          List<Animator> enterAnims, long generation) {
        if (generation != transitionGeneration) return;
        addViewIfNeeded(toPage);
        if (enterAnims.isEmpty()) {
            toPage.setAlpha(1f);
            toPage.setVisibility(VISIBLE);
            finishTransition(fromPage, toPage, toKey);
            return;
        }
        // 页面在缓存区被置为 GONE/alpha=0，必须在入场动画开始前设为 VISIBLE，
        // 否则 alpha 0→1 的淡入会在不可见视图上进行，直到动画结束才闪现 → 入场动画"消失"。
        toPage.setVisibility(VISIBLE);
        AnimatorSet enterSet = new AnimatorSet();
        enterSet.playTogether(enterAnims);
        final View finalFromPage = fromPage;
        enterSet.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (generation == transitionGeneration) finishTransition(finalFromPage, toPage, toKey);
            }
        });
        currentAnimation = enterSet;
        activeAnimations.add(enterSet);
        enterSet.start();
    }

    private void addViewIfNeeded(View view) {
        if (view.getParent() == null) {
            addView(view, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
    }

    private void hideView(@Nullable View view) {
        if (view == null) return;
        view.setVisibility(GONE);
        view.setTranslationX(0f);
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setAlpha(0f);
    }

    private void finishTransition(@Nullable View fromPage, @NonNull View toPage, String toKey) {
        hideView(fromPage);
        String fromKey = fromPage != null ? findKeyForView(fromPage) : null;
        if (fromKey != null && fromKey.startsWith("dynamic_") && !routeStack.contains(fromKey)) {
            dynamicViews.remove(fromKey);
            removeView(fromPage);
        }

        toPage.setVisibility(VISIBLE);
        toPage.setTranslationX(0f);
        toPage.setScaleX(1f);
        toPage.setScaleY(1f);
        toPage.setAlpha(1f);

        currentAnimation = null;
        activeAnimations.clear();
        isTransitioning = false;
        transitionTargetKey = null;
        currentPageKey = toKey;
        if (pageChangeListener != null) {
            pageChangeListener.onPageChangeEnd(toKey);
        }

        for (String key : new ArrayList<>(dynamicViews.keySet())) {
            if (!routeStack.contains(key)) removeView(dynamicViews.remove(key));
        }
        // An interrupted root transition may have cleared the stack before its deferred entry.
        // Retain the settled root even if the pending target is this same page.
        if (routeStack.empty()) routeStack.push(toKey);
        if (pendingNavigationKey != null) {
            String pendingKey = pendingNavigationKey;
            pendingNavigationKey = null;
            // Keep detail actions requested after the pending tab was selected.
            applyRootNavigation(pendingKey, null);
        }
    }

    private String findKeyForView(View view) {
        for (Map.Entry<String, View> entry : pageCache.entrySet()) {
            if (entry.getValue() == view) {
                return entry.getKey();
            }
        }
        for (Map.Entry<String, View> entry : dynamicViews.entrySet()) {
            if (entry.getValue() == view) {
                return entry.getKey();
            }
        }
        return null;
    }

    @Nullable
    public String getCurrentPageKey() {
        return currentPageKey;
    }

    /** Incoming page owns visibility decisions before the transition animation finishes. */
    @Nullable
    public String getEffectivePageKey() {
        return isTransitioning && transitionTargetKey != null ? transitionTargetKey : currentPageKey;
    }

    @Nullable
    public View getCurrentPage() {
        if (currentPageKey == null) {
            return null;
        }
        View page = pageCache.get(currentPageKey);
        if (page == null && currentPageKey.startsWith("dynamic_")) {
            page = dynamicViews.get(currentPageKey);
        }
        return page;
    }

    @Nullable
    public View getEffectivePage() {
        String key = getEffectivePageKey();
        return key != null ? getViewByKey(key) : null;
    }

    public void setAnimationStyle(@NonNull AnimationStyle style) {
        animationStyle = style;
    }

    public void setTransitionType(@NonNull TransitionType type) {
        transitionType = type;
    }

    @NonNull
    public TransitionType getTransitionType() {
        return transitionType;
    }

    public void setOnPageChangeListener(@Nullable OnPageChangeListener listener) {
        pageChangeListener = listener;
    }

    private void cancelTransition(boolean keepCurrent) {
        transitionGeneration++;
        navigationGeneration++;
        List<Animator> cancelled = new ArrayList<>(activeAnimations);
        activeAnimations.clear();
        currentAnimation = null;
        pendingNavigationKey = null;
        transitionTargetKey = null;
        isTransitioning = false;
        for (Animator animation : cancelled) animation.cancel();
        View current = keepCurrent ? getCurrentViewFromStack() : null;
        for (int i = 0; i < getChildCount(); i++) hideView(getChildAt(i));
        if (current != null) {
            currentPageKey = routeStack.peek();
            addViewIfNeeded(current);
            current.setVisibility(VISIBLE);
            current.setAlpha(1f);
        }
    }

    private void clearRoutes() {
        cancelTransition(false);
        for (int i = routeStack.size() - 1; i >= 0; i--) {
            notifyRoutePopped(dynamicViews.get(routeStack.get(i)));
        }
        for (View page : dynamicViews.values()) {
            removeView(page);
        }
        dynamicViews.clear();
        routeStack.clear();
        currentPageKey = null;
        detailGeneration = null;
    }

    public void clearAllPageCache() {
        clearRoutes();
        for (View page : pageCache.values()) {
            removeView(page);
        }
        pageCache.clear();
    }

    public boolean isPageRegistered(@NonNull String key) {
        return pageFactories.containsKey(key);
    }

    @NonNull
    public Set<String> getRegisteredPageKeys() {
        return new HashSet<>(pageFactories.keySet());
    }
}
