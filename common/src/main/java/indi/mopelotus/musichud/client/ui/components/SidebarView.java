package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Choreographer;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import net.minecraft.sounds.SoundSource;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionCard;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.*;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.interfaces.Unregister;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import indi.mopelotus.musichud.client.ui.FrameProgressUpdater;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class SidebarView extends LinearLayout {

    private final int cardPadding = dp(4);
    private LinearLayout nextToPlayRow;
    private LinearLayout queueRow;

    public enum Mode {
        PLAYER,
        LIBRARY
    }

    private static final int SIDE_WIDTH_DP = 280;
    private static final int SIDE_MARGIN_DP = 20;
    private static final int PANEL_ANIMATION_DURATION = 300;
    private static final SpringInterpolator PANEL_SWITCH_INTERPOLATOR =
            new SpringInterpolator((float) PANEL_ANIMATION_DURATION / 1000, 1);
    private static final float CARD_COVER_MIN_SCALE = 0.8f;
    private static final int CARD_ANIM_DURATION_MS = 350;
    private static final SpringInterpolator MUSIC_SWITCH_INTERPOLATOR =
            new SpringInterpolator((float) CARD_ANIM_DURATION_MS / 1000, 1);
    private static final SpringInterpolator NEXT_TO_PLAY_INTERPOLATOR = new SpringInterpolator(0.25f, 1);
    private static final int NEXT_TO_PLAY_ANIM_DURATION_MS =
            Math.round(NEXT_TO_PLAY_INTERPOLATOR.getDuration() * 1000);
    private static final float NEXT_TO_PLAY_MIN_SCALE = 0.95f;

    // Morph springs use normalized positions: 0 = expanded player, 1 = compact library header.
    private static final float MORPH_TIME_SCALE = 1f;
    private static final float MORPH_DAMPING = 1f;
    private static final float EXPAND_TEXT_X_RESPONSE = 0.32f;
    private static final float EXPAND_TEXT_Y_RESPONSE = 0.28f;
    private static final float EXPAND_COVER_RESPONSE = 0.38f;
    private static final float EXPAND_SLIDE_RESPONSE = 0.24f;
    private static final float COLLAPSE_COVER_RESPONSE = 0.2f;
    private static final float COLLAPSE_TEXT_X_RESPONSE = 0.26f;
    private static final float COLLAPSE_TEXT_Y_RESPONSE = 0.38f;
    private static final float COLLAPSE_SLIDE_RESPONSE = 0.24f;
    private static final float MORPH_SETTLE_EPSILON = 1e-3f;
    private static final float MORPH_SETTLE_VELOCITY = 0.05f;

    private static final MusicService musicService = MusicService.getInstance();
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private final FrameProgressUpdater progressUpdater = new FrameProgressUpdater(
            frame -> Choreographer.getInstance().postFrameCallback((choreographer, nanos) -> frame.run()),
            () -> System.nanoTime() / 1_000_000);

    private final int sideWidth;

    private final PanelTransition panel = new PanelTransition(this, this::applyPendingPlayerGone);
    @Getter
    private Mode mode = Mode.LIBRARY;
    private final CollapsibleHeader headerContainer;
    private final LowerPageViewport lowerViewport;
    private LinearLayout sideContent;
    private LayoutTransition sideContentTransition;
    private final SpringValue coverSpring = new SpringValue(0.3f, 1f);
    private final SpringValue textXSpring = new SpringValue(0.3f, 1f);
    private final SpringValue textYSpring = new SpringValue(0.3f, 1f);
    private final SpringValue slideSpring = new SpringValue(0.3f, 1f);
    private final Choreographer.FrameCallback morphFrameCallback =
            (choreographer, frameTimeNanos) -> advanceMorph(frameTimeNanos);
    private boolean morphRunning;
    private boolean modeAnimating;
    private ValueAnimator headerAnimator;
    private float headerVisibleFraction = 1f;
    private boolean playerVisible = true;
    /** Queued until the sliding-out panel leaves the screen, so the header never reflows mid-move. */
    private boolean pendingPlayerGone;
    private ScrollView libraryPage;
    private StaggeredLyricScrollView lyricsScrollView;
    private MusicInfoCard activeCard;
    private MusicInfoCard stagedCard;
    private MediaControlBar mediaControlBar;
    private AnimatorSet cardAnimator;
    private AnimatorSet coverScaleAnimator;
    private boolean cardSwitching;
    private MusicDetail pendingSwitch;
    private MusicDetail displayedDetail;

    // Match ExternalIdlePlaySourceState replacements, including name changes for the same UUID.
    record CardKey(boolean local, long id, Class<?> type, UUID playerId, String playerName) {
        static CardKey of(boolean local, MusicCollection source) {
            PusherInfo pusher = local ? PusherInfo.EMPTY : source.getPusherInfo();
            return new CardKey(local, source.getId(), source.getClass(), pusher.getPlayerUUID(), pusher.getPlayerName());
        }

        boolean isPresent(Set<MusicCollection> sources) {
            return sources.stream().anyMatch(source -> equals(of(local, source)));
        }
    }

    private final Set<MusicCollection> serverIdlePlaySources =
            musicService.getIdlePlaySourceState().external().getSources();
    private final Set<MusicCollection> clientIdlePlaySources =
            musicService.getIdlePlaySourceState().local().getSources();
    private final Map<CardKey, MusicCollectionCard> idlePlaySourceCardMap = new ConcurrentHashMap<>();
    private MusicListItem nextToPlayItem;
    private AnimatorSet nextToPlayAnimator;
    private MusicDetail pendingNextToPlay;
    private ImageButton rotateNextToPlayButton;
    private LinearLayout playQueueListView;
    private LinearLayout clientIdlePlaySourceView;
    private LinearLayout serverIdlePlaySourceView;
    private LinearLayout clientIdlePlaySourceCardsList;
    private LinearLayout serverIdlePlaySourceCardsList;
    private LocalPlayer localPlayer = Minecraft.getInstance().player;
    private Consumer<QueueItem> musicQueuePushListener;
    private BiConsumer<Integer, QueueItem> musicQueueRemoveListener;
    private Unregister localAddRegister;
    private Unregister localRemoveRegister;
    private Unregister serverAddRegister;
    private Unregister serverRemoveRegister;
    private boolean audioListenerRegistered;

    private final CallbackGeneration callbacks = new CallbackGeneration();
    private volatile long generation;
    private void postSidebar(Runnable action) {
        callbacks.post(MuiModApi::postToUiThread, generation, () -> {
            if (isAttachedToWindow()) action.run();
        });
    }
    private final Consumer<StreamAudioPlayer.Status> statusListener =
            status -> postSidebar(() -> setAudioStatus(StreamAudioPlayer.getInstance().getStatus()));

    private final Consumer<MusicCollection> localAddListener = collection -> {
        postSidebar(() -> {
            CardKey key = CardKey.of(true, collection);
            if (clientIdlePlaySources.contains(collection) && !idlePlaySourceCardMap.containsKey(key)) {
                addIdlePlaySourceTo(collection, clientIdlePlaySourceCardsList, true);
                checkIdlePlaySources(clientIdlePlaySources, clientIdlePlaySourceView);
            }
        });
    };
    private final Consumer<MusicCollection> localRemoveListener = collection -> {
        postSidebar(() -> {
            CardKey key = CardKey.of(true, collection);
            if (key.isPresent(clientIdlePlaySources)) return;
            MusicCollectionCard view = idlePlaySourceCardMap.remove(key);
            if (view != null) {
                clientIdlePlaySourceCardsList.removeView(view);
                checkIdlePlaySources(clientIdlePlaySources, clientIdlePlaySourceView);
            }
        });
    };
    private final Consumer<MusicCollection> serverRemoveListener = idlePlaySource -> {
        postSidebar(() -> {
            CardKey key = CardKey.of(false, idlePlaySource);
            if (key.isPresent(serverIdlePlaySources)) return;
            MusicCollectionCard view = idlePlaySourceCardMap.remove(key);
            if (view != null) {
                serverIdlePlaySourceCardsList.removeView(view);
                checkIdlePlaySources(serverIdlePlaySources, serverIdlePlaySourceView);
            }
        });
    };
    private final Consumer<MusicCollection> serverAddListener = collection -> {
        postSidebar(() -> {
            CardKey key = CardKey.of(false, collection);
            if ((localPlayer != null && !collection.getPusherInfo().getPlayerUUID().equals(localPlayer.getUUID()))
                    && key.isPresent(serverIdlePlaySources) && !idlePlaySourceCardMap.containsKey(key)) {
                addIdlePlaySourceTo(collection, serverIdlePlaySourceCardsList, false);
                checkIdlePlaySources(serverIdlePlaySources, serverIdlePlaySourceView);
            }
        });
    };

    public SidebarView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        sideWidth = dp(SIDE_WIDTH_DP + SIDE_MARGIN_DP * 2);
        PanelStyle.applyDynamically(this, dp(16),
                new InsetBackgroundFactory.Padding(0, 0, 0, 0),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);

        headerContainer = new CollapsibleHeader(context);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        headerParams.setMargins(dp(SIDE_MARGIN_DP), 0, dp(SIDE_MARGIN_DP), 0);
        addView(headerContainer, headerParams);

        lowerViewport = new LowerPageViewport(context);
        LinearLayout.LayoutParams lowerParams = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1);
        lowerParams.setMargins(0, 0, 0, dp(SIDE_MARGIN_DP));
        addView(lowerViewport, lowerParams);

        buildPlayerHeader(context);
        buildLibraryPage(context);
        LinearLayout lyricsWrapper = new LinearLayout(context);
        LayoutParams params = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
        int margin = dp(SIDE_MARGIN_DP) - lyricsScrollView.getBlurMargin();
        params.setMargins(margin, 0, margin, 0);
        lyricsWrapper.addView(lyricsScrollView, params);
        LayoutTransition lyricsTransition = new LayoutTransition();
        lyricsTransition.disableTransitionType(LayoutTransition.CHANGING);
        lyricsTransition.disableTransitionType(LayoutTransition.CHANGE_APPEARING);
        lyricsTransition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
        lyricsTransition.setDuration(LayoutTransition.APPEARING, PANEL_ANIMATION_DURATION);
        lyricsTransition.setDuration(LayoutTransition.DISAPPEARING, PANEL_ANIMATION_DURATION);
        lyricsTransition.setStartDelay(LayoutTransition.APPEARING, 0);
        lyricsTransition.setStartDelay(LayoutTransition.DISAPPEARING, 0);
        lyricsTransition.setInterpolator(LayoutTransition.APPEARING, PANEL_SWITCH_INTERPOLATOR);
        lyricsTransition.setInterpolator(LayoutTransition.DISAPPEARING, PANEL_SWITCH_INTERPOLATOR);
        lyricsWrapper.setLayoutTransition(lyricsTransition);
        lowerViewport.setPages(lyricsWrapper, libraryPage);
        settleMode();
    }

    /**
     * Header visibility is independent from the player/library mode: Home hides the whole player
     * while the lower area stays on the library.
     *
     * <p>The header never animates out. With {@code withPanelTransition} it stays intact while the
     * panel slides away and is dropped once the panel is gone; a reveal animates only when the
     * panel is already open and stays open, otherwise it is placed before the panel slides in.</p>
     */
    public void setPlayerVisible(boolean visible, boolean withPanelTransition) {
        boolean unchanged = playerVisible == visible;
        playerVisible = visible;
        if (!visible) {
            updateProgressUpdaterForMode();
            if (withPanelTransition && (isVisible() || panel.running != null)) {
                pendingPlayerGone = true;
                cancelHeaderAnimator();
                // Freeze a partially revealed header so it does not reflow while the panel moves.
                if (headerContainer != null && headerContainer.getVisibility() == VISIBLE) {
                    applyHeaderVisibleFraction(1f);
                }
                releaseLowerHold();
                return;
            }
            pendingPlayerGone = false;
            cancelHeaderAnimator();
            hidePlayerHeader();
            releaseLowerHold();
            return;
        }
        pendingPlayerGone = false;
        if (headerAnimator != null) {
            updateProgressUpdaterForMode();
            return;
        }
        boolean animateInPlace = withPanelTransition && isVisible()
                && panel.running == null && getHeight() > 0;
        if (!animateInPlace) {
            cancelHeaderAnimator();
            showPlayerHeader();
            releaseLowerHold();
            updateProgressUpdaterForMode();
            return;
        }
        if (unchanged && Math.abs(headerVisibleFraction - 1f) < 1e-4f) {
            updateProgressUpdaterForMode();
            return;
        }
        cancelHeaderAnimator();
        holdLowerSizes();
        updateProgressUpdaterForMode();
        headerContainer.setVisibility(VISIBLE);
        ValueAnimator animator = ValueAnimator.ofFloat(headerVisibleFraction, 1f);
        animator.setDuration(PANEL_ANIMATION_DURATION);
        animator.setInterpolator(PANEL_SWITCH_INTERPOLATOR);
        animator.addUpdateListener(a -> applyHeaderVisibleFraction((Float) a.getAnimatedValue()));
        headerAnimator = animator;
        animator.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (headerAnimator != animator) {
                    return;
                }
                headerAnimator = null;
                applyHeaderVisibleFraction(1f);
                releaseLowerHold();
                updateProgressUpdaterForMode();
            }
        });
        animator.start();
    }

    private void hidePlayerHeader() {
        if (headerContainer == null) {
            return;
        }
        applyHeaderVisibleFraction(0f);
        headerContainer.setVisibility(GONE);
    }

    private void showPlayerHeader() {
        if (headerContainer == null) {
            return;
        }
        headerContainer.setVisibility(VISIBLE);
        applyHeaderVisibleFraction(1f);
    }

    private void applyPendingPlayerGone() {
        if (!pendingPlayerGone) {
            return;
        }
        pendingPlayerGone = false;
        // Leaving Home may have revived the player before the panel finished hiding.
        if (playerVisible) {
            return;
        }
        cancelHeaderAnimator();
        hidePlayerHeader();
        releaseLowerHold();
    }

    private void holdLowerSizes() {
        if (!modeAnimating && lowerViewport != null) {
            lowerViewport.holdSizes();
        }
    }

    private void releaseLowerHold() {
        if (!modeAnimating && lowerViewport != null) {
            lowerViewport.releaseSizes();
        }
    }

    private void applyHeaderVisibleFraction(float fraction) {
        headerVisibleFraction = Math.clamp(fraction, 0f, 1f);
        if (headerContainer != null) {
            headerContainer.setVisibleFraction(headerVisibleFraction);
        }
    }

    private void cancelHeaderAnimator() {
        ValueAnimator animator = headerAnimator;
        headerAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    /** Width the docked panel takes in the parent layout (margins + padding + content). */
    public int getDockedWidth() {
        return dp(SIDE_MARGIN_DP) * 2 + getPanelWidth();
    }

    /** Panel width including its own horizontal padding, excluding the outer margins. */
    public int getPanelWidth() {
        return getPaddingLeft() + getPaddingRight() + sideWidth;
    }

    public boolean isVisible() {
        return panel.visible;
    }

    public void show(boolean animate) {
        if (!panel.show(animate, panelSlideDistance())) {
            return;
        }
        pendingPlayerGone = false;
        if (animate) {
            ObjectAnimator slideIn = ObjectAnimator.ofFloat(this, View.TRANSLATION_X, getTranslationX(), 0f);
            slideIn.setDuration(PANEL_ANIMATION_DURATION);
            slideIn.setInterpolator(PANEL_SWITCH_INTERPOLATOR);
            ObjectAnimator fadeIn = ObjectAnimator.ofFloat(this, View.ALPHA, getAlpha(), 1f);
            fadeIn.setDuration(PANEL_ANIMATION_DURATION);
            fadeIn.setInterpolator(PANEL_SWITCH_INTERPOLATOR);
            AnimatorSet shown = new AnimatorSet();
            shown.playTogether(slideIn, fadeIn);
            panel.start(shown);
        }
        if (lyricsScrollView != null && lyricsScrollView.getVisibility() == VISIBLE) {
            lyricsScrollView.reinitialize();
        }
    }

    public void hide(boolean animate) {
        boolean slide = animate && getWidth() > 0;
        if (!panel.request(false, slide)) {
            return;
        }
        if (lyricsScrollView != null) {
            lyricsScrollView.suspendLyricFollowingAndHide();
        }
        if (!slide) {
            return;
        }
        float distance = getWidth();
        ObjectAnimator slideOut = ObjectAnimator.ofFloat(this, View.TRANSLATION_X,
                getTranslationX(), -distance);
        slideOut.setDuration(PANEL_ANIMATION_DURATION);
        slideOut.setInterpolator(Easing.EASE_IN_QUINT);
        ObjectAnimator fadeOut = ObjectAnimator.ofFloat(this, View.ALPHA, getAlpha(), 0f);
        fadeOut.setDuration(PANEL_ANIMATION_DURATION);
        fadeOut.setInterpolator(Easing.EASE_IN_OUT_CUBIC);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(slideOut, fadeOut);
        panel.start(set);
    }

    static final class PanelTransition implements AnimatorListener {
        private final View view;
        private final Runnable onHidden;
        private boolean visible;
        private Animator running;

        PanelTransition(View view, Runnable onHidden) {
            this.view = view;
            this.onHidden = onHidden;
        }

        boolean show(boolean animate, float distance) {
            // Reverse a slide-out from its current position, even if the new tab is already docked.
            boolean reversing = running != null && !visible;
            if (!request(true, animate)) return false;
            if (animate && !reversing) {
                view.setTranslationX(-distance);
                view.setAlpha(0f);
            }
            return true;
        }

        /** Returns whether the target changed, so lyrics are suspended or resumed only once. */
        boolean request(boolean show, boolean animate) {
            boolean changed = visible != show;
            // The router can request the same target twice, first animated and then at swap time.
            if (!changed && animate) {
                if (!show && running == null) {
                    onHidden.run();
                }
                return false;
            }
            cancel();
            visible = show;
            if (!animate) {
                settle();
            } else if (show) {
                view.setVisibility(VISIBLE);
            }
            return changed;
        }

        void start(Animator animator) {
            running = animator;
            animator.addListener(this);
            animator.start();
        }

        void finish() {
            if (running == null) return;
            cancel();
            settle();
        }

        private void cancel() {
            Animator old = running;
            running = null;
            if (old != null) {
                old.cancel();
            }
        }

        @Override
        public void onAnimationEnd(@NonNull Animator animation) {
            if (running == animation) {
                running = null;
                settle();
            }
        }

        private void settle() {
            view.setVisibility(visible ? VISIBLE : GONE);
            view.setTranslationX(0f);
            view.setAlpha(1f);
            if (!visible) {
                onHidden.run();
            }
        }
    }

    private float panelSlideDistance() {
        int width = getWidth();
        return width > 0 ? width : getPanelWidth();
    }

    public void setMode(Mode mode) {
        setMode(mode, false);
    }

    /**
     * Switches the lower half between lyrics and library. The player header stays in place and
     * only morphs to its compact layout while the two lower pages slide.
     */
    public void setMode(Mode mode, boolean animate) {
        boolean sameTarget = this.mode == mode;
        this.mode = mode;
        if (lowerViewport == null) {
            return;
        }
        // Morphing is only meaningful in a settled, on-screen panel; anything else settles so the
        // panel opens straight into its final layout.
        if (!animate || !isVisible() || panel.running != null || getHeight() <= 0) {
            settleMode();
            return;
        }
        float target = targetProgress();
        if (sameTarget && !morphRunning && springsAt(target)) {
            return;
        }
        startMorphAnimation(target);
    }

    private float targetProgress() {
        return mode == Mode.LIBRARY ? 1f : 0f;
    }

    private boolean springsAt(float target) {
        return isAtTarget(coverSpring, target)
                && isAtTarget(textXSpring, target)
                && isAtTarget(textYSpring, target)
                && isAtTarget(slideSpring, target);
    }

    private static boolean isAtTarget(SpringValue spring, float target) {
        return Math.abs(spring.getValue() - target) < MORPH_SETTLE_EPSILON
                && Math.abs(spring.getVelocity()) < MORPH_SETTLE_VELOCITY;
    }

    private void startMorphAnimation(float target) {
        prepareLowerAnimation(target);
        setContentTransitionsEnabled(false);
        if (!modeAnimating) {
            modeAnimating = true;
            updateProgressUpdaterForMode();
        }
        configureMorphSprings(target);
        long now = MuiModApi.getFrameTimeNanos();
        coverSpring.setTarget(target, now);
        textXSpring.setTarget(target, now);
        textYSpring.setTarget(target, now);
        slideSpring.setTarget(target, now);
        if (!morphRunning) {
            morphRunning = true;
            Choreographer.getInstance().postFrameCallback(morphFrameCallback);
        }
    }

    /** Expand uses fast text springs and a slow cover; collapse leads with the cover. */
    private void configureMorphSprings(float target) {
        if (target < 0.5f) {
            coverSpring.setResponse(morphResponse(EXPAND_COVER_RESPONSE));
            textXSpring.setResponse(morphResponse(EXPAND_TEXT_X_RESPONSE));
            textYSpring.setResponse(morphResponse(EXPAND_TEXT_Y_RESPONSE));
            slideSpring.setResponse(morphResponse(EXPAND_SLIDE_RESPONSE));
        } else {
            coverSpring.setResponse(morphResponse(COLLAPSE_COVER_RESPONSE));
            textXSpring.setResponse(morphResponse(COLLAPSE_TEXT_X_RESPONSE));
            textYSpring.setResponse(morphResponse(COLLAPSE_TEXT_Y_RESPONSE));
            slideSpring.setResponse(morphResponse(COLLAPSE_SLIDE_RESPONSE));
        }
        coverSpring.setDamping(MORPH_DAMPING);
        textXSpring.setDamping(MORPH_DAMPING);
        textYSpring.setDamping(MORPH_DAMPING);
        slideSpring.setDamping(MORPH_DAMPING);
    }

    private void advanceMorph(long frameTimeNanos) {
        if (!morphRunning) {
            return;
        }
        coverSpring.update(frameTimeNanos);
        textXSpring.update(frameTimeNanos);
        textYSpring.update(frameTimeNanos);
        slideSpring.update(frameTimeNanos);
        applyMorph();
        boolean settled = coverSpring.isSettled(MORPH_SETTLE_EPSILON, MORPH_SETTLE_VELOCITY)
                && textXSpring.isSettled(MORPH_SETTLE_EPSILON, MORPH_SETTLE_VELOCITY)
                && textYSpring.isSettled(MORPH_SETTLE_EPSILON, MORPH_SETTLE_VELOCITY)
                && slideSpring.isSettled(MORPH_SETTLE_EPSILON, MORPH_SETTLE_VELOCITY);
        if (settled) {
            settleMode();
        } else {
            Choreographer.getInstance().postFrameCallback(morphFrameCallback);
        }
    }

    /**
     * Freezes both lower pages at the height they will have once the switch settles, so neither
     * the lyrics nor the library list reflows while the viewport grows or shrinks with the header.
     */
    private void prepareLowerAnimation(float target) {
        boolean targetShowsLyrics = target < 0.5f && notAbsoluteMusicLyric();
        boolean lyricsVisibleNow = lyricsScrollView.getVisibility() == VISIBLE;
        if (targetShowsLyrics) {
            lyricsScrollView.setVisibility(VISIBLE);
            lyricsScrollView.reinitialize();
        }
        libraryPage.setVisibility(VISIBLE);

        int contentHeight = getContentHeight();
        int bottomMargin = dp(SIDE_MARGIN_DP);
        int lyricsRest = Math.max(0, contentHeight - measureHeaderHeight(false) - bottomMargin);
        int libraryRest = Math.max(0, contentHeight - measureHeaderHeight(true) - bottomMargin);
        lowerViewport.freeze(lyricsRest, libraryRest);
        if (!lyricsVisibleNow && !targetShowsLyrics) {
            lyricsScrollView.setVisibility(GONE);
        }
        applyMorph();
    }

    /** Measures the header at a static end state without disturbing the running springs. */
    private int measureHeaderHeight(boolean compact) {
        if (sideContent == null) {
            return 0;
        }
        float value = compact ? 1f : 0f;
        activeCard.setMorph(value, value, value);
        stagedCard.setMorph(value, value, value);
        sideContent.measure(
                MeasureSpec.makeMeasureSpec(dp(SIDE_WIDTH_DP), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return sideContent.getMeasuredHeight();
    }

    private int getContentHeight() {
        return getHeight() - getPaddingTop() - getPaddingBottom();
    }

    private void applyMorph() {
        float cover = coverSpring.getValue();
        float x = textXSpring.getValue();
        float y = textYSpring.getValue();
        if (activeCard != null) {
            activeCard.setMorph(cover, x, y);
        }
        if (stagedCard != null) {
            stagedCard.setMorph(cover, x, y);
        }
        if (lowerViewport != null) {
            lowerViewport.setSlideProgress(slideSpring.getValue());
        }
    }

    private void snapMorphTo(float target) {
        coverSpring.jumpTo(target);
        textXSpring.jumpTo(target);
        textYSpring.jumpTo(target);
        slideSpring.jumpTo(target);
        applyMorph();
    }

    private void stopMorphLoop() {
        modeAnimating = false;
        if (morphRunning) {
            morphRunning = false;
            Choreographer.getInstance().removeFrameCallback(morphFrameCallback);
        }
    }

    /** Applies the exact final state: the inactive page leaves the layout/render pipeline. */
    private void settleMode() {
        stopMorphLoop();
        snapMorphTo(targetProgress());
        if (lowerViewport != null) {
            lowerViewport.settle(mode == Mode.LIBRARY);
        }
        if (lyricsScrollView != null) {
            applyLyricsVisibility(shouldShowLyrics());
            libraryPage.setVisibility(mode == Mode.LIBRARY ? VISIBLE : GONE);
        }
        setContentTransitionsEnabled(true);
        updateProgressUpdaterForMode();
    }

    private void setContentTransitionsEnabled(boolean enabled) {
        if (sideContent != null) {
            sideContent.setLayoutTransition(enabled ? sideContentTransition : null);
        }
        if (activeCard != null) {
            activeCard.setContentTransitionsEnabled(enabled);
        }
        if (stagedCard != null) {
            stagedCard.setContentTransitionsEnabled(enabled);
        }
    }

    private void updateProgressUpdaterForMode() {
        if (!playerVisible) {
            progressUpdater.stop();
            return;
        }
        MusicDetail current = nowPlayingInfo.getCurrentlyPlayingMusicDetail();
        if (current != null && !current.equals(MusicDetail.NONE)) {
            startProgressUpdater(current);
        } else {
            progressUpdater.stop();
        }
    }

    private void buildPlayerHeader(Context context) {
        int availableWidth = dp(SIDE_WIDTH_DP);
        int margin = dp(SIDE_MARGIN_DP);

        sideContent = new LinearLayout(context);
        sideContent.setOrientation(VERTICAL);
        headerContainer.addView(sideContent, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        sideContent.addView(new View(context), new LinearLayout.LayoutParams(MATCH_PARENT, margin));

        FrameLayout cardWrapper = new FrameLayout(context);
        activeCard = new MusicInfoCard(context);
        stagedCard = new MusicInfoCard(context);
        cardWrapper.addView(activeCard, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        cardWrapper.addView(stagedCard, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        stagedCard.setVisibility(INVISIBLE);
        stagedCard.setTranslationY(dp(64));
        stagedCard.setAlpha(0f);
        stagedCard.getAlbumImage().setScaleX(CARD_COVER_MIN_SCALE);
        stagedCard.getAlbumImage().setScaleY(CARD_COVER_MIN_SCALE);
        sideContent.addView(cardWrapper, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout actionsRow = new LinearLayout(context);
        actionsRow.setOrientation(HORIZONTAL);
        actionsRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        sideContent.addView(actionsRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        mediaControlBar = new MediaControlBar(context, 34);
        actionsRow.addView(mediaControlBar, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        sideContentTransition = StagedLayoutTransition.standard();
        LayoutTransitionReflow.attach(sideContentTransition);
        sideContent.setLayoutTransition(sideContentTransition);

        lyricsScrollView = new StaggeredLyricScrollView(context);
        lyricsScrollView.setMainLyricSize(Theme.SIDEBAR_MAIN_LYRIC_SIZE);
        lyricsScrollView.setSubLyricSize(Theme.SIDEBAR_SUB_LYRIC_SIZE);
        lyricsScrollView.setPlainLyricSize(Theme.TEXT_SIZE_LARGE);

        stagedCard.bind(MusicDetail.NONE, availableWidth);
    }

    public void bindMusic(MusicDetail musicDetail, MusicDetail nextToPlay,
                          Collection<LyricLine> lines, boolean animate) {
        if (musicDetail == null) musicDetail = MusicDetail.NONE;
        if (animate && !cardSwitching && displayedDetail == musicDetail
                && lyricsScrollView != null && (lyricsScrollView.isShowing(musicDetail, lines)
                || (!StaggeredLyricScrollView.hasDisplayableLyrics(lines)
                && lyricsScrollView.isShowing(MusicDetail.NONE, List.of())))) {
            checkNextToPlay(nextToPlay);
            updateProgressUpdaterForMode();
            return;
        }
        if ((!animate && !cardSwitching) || activeCard == null || stagedCard == null) {
            // Initial display (or cards not built yet): bind in place without animating.
            if (activeCard != null) {
                activeCard.bind(musicDetail, sideWidth);
                displayedDetail = musicDetail;
                updateCoverScale(false);
            }
        } else if (cardSwitching) {
            // Keep only the newest request; it plays once the running transition settles.
            pendingSwitch = musicDetail;
        } else if (isSameMusic(displayedDetail, musicDetail)) {
            // Same track re-synced (startAt / reconnect / config refresh): refresh contents in place.
            activeCard.bind(musicDetail, sideWidth);
            displayedDetail = musicDetail;
        } else {
            startCardSwitch(musicDetail);
        }
        if (lyricsScrollView != null) {
            if (StaggeredLyricScrollView.hasDisplayableLyrics(lines)) {
                if (!lyricsScrollView.isShowing(musicDetail, lines)) lyricsScrollView.switchLyrics(musicDetail, lines);
            } else {
                lyricsScrollView.clearLyrics();
            }
        }
        updateProgressUpdaterForMode();
        mediaControlBar.bind(displayedDetail);
        checkNextToPlay(nextToPlay);
        updateLyricsVisibility();
    }

    private static boolean isSameMusic(MusicDetail a, MusicDetail b) {
        MusicDetail normalizedA = a == null ? MusicDetail.NONE : a;
        MusicDetail normalizedB = b == null ? MusicDetail.NONE : b;
        return sameNextTrack(normalizedA, normalizedB);
    }

    /**
     * Slides the active card up as the next card enters from below. Both cards share the same
     * timing so their covers scale in sync.
     */
    private void startCardSwitch(MusicDetail musicDetail) {
        cardSwitching = true;
        if (coverScaleAnimator != null) {
            coverScaleAnimator.cancel();
            coverScaleAnimator = null;
        }
        float targetCoverScale = isCoverExpanded() ? 1 : CARD_COVER_MIN_SCALE;

        // Prepare the incoming card off-screen right; visible before bind so image lazy-load triggers.
        stagedCard.setVisibility(VISIBLE);
        stagedCard.setTranslationY(dp(64));
        stagedCard.setAlpha(0f);
        stagedCard.setMorph(coverSpring.getValue(), textXSpring.getValue(), textYSpring.getValue());
        UrlImageView activeAlbumImageView = activeCard.getAlbumImage();
        UrlImageView stagedAlbumImageView = stagedCard.getAlbumImage();
        stagedAlbumImageView.setScaleX(CARD_COVER_MIN_SCALE);
        stagedAlbumImageView.setScaleY(CARD_COVER_MIN_SCALE);
        stagedCard.bind(musicDetail, sideWidth);

        ObjectAnimator outX = ObjectAnimator.ofFloat(activeCard, View.TRANSLATION_Y, 0f, -dp(64));
        ObjectAnimator outA = ObjectAnimator.ofFloat(activeCard, View.ALPHA, 1f, 0f);
        ObjectAnimator outSx = ObjectAnimator.ofFloat(activeAlbumImageView, View.SCALE_X,
                activeAlbumImageView.getScaleX(), CARD_COVER_MIN_SCALE);
        ObjectAnimator outSy = ObjectAnimator.ofFloat(activeAlbumImageView, View.SCALE_Y,
                activeAlbumImageView.getScaleY(), CARD_COVER_MIN_SCALE);
        ObjectAnimator inX = ObjectAnimator.ofFloat(stagedCard, View.TRANSLATION_Y, dp(64), 0f);
        ObjectAnimator inA = ObjectAnimator.ofFloat(stagedCard, View.ALPHA, 0f, 1f);
        ObjectAnimator inSx = ObjectAnimator.ofFloat(stagedAlbumImageView, View.SCALE_X,
                CARD_COVER_MIN_SCALE, targetCoverScale);
        ObjectAnimator inSy = ObjectAnimator.ofFloat(stagedAlbumImageView, View.SCALE_Y,
                CARD_COVER_MIN_SCALE, targetCoverScale);
        List<ObjectAnimator> animators = List.of(outX, outA, outSx, outSy, inX, inA, inSx, inSy);
        for (ObjectAnimator animator : animators) {
            animator.setInterpolator(MUSIC_SWITCH_INTERPOLATOR);
            animator.setDuration(CARD_ANIM_DURATION_MS);
        }

        AnimatorSet set = new AnimatorSet();
        set.playTogether(outX, outA, outSx, outSy, inX, inA, inSx, inSy);
        final AnimatorSet thisAnimator = set;
        cardAnimator = set;
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                // Stale callbacks (canceled / replaced) must not settle the newer transition.
                if (cardAnimator != thisAnimator) {
                    return;
                }
                settleCardSwitch(musicDetail);
            }
        });
        set.start();
    }

    private void settleCardSwitch(MusicDetail newDetail) {
        cardAnimator = null;

        MusicInfoCard oldCard = activeCard;
        oldCard.setVisibility(INVISIBLE);
        oldCard.setTranslationY(0f);
        oldCard.setAlpha(0f);
        oldCard.getAlbumImage().setScaleX(1f);
        oldCard.getAlbumImage().setScaleY(1f);

        activeCard = stagedCard;
        stagedCard = oldCard;
        activeCard.setTranslationY(0f);
        activeCard.setAlpha(1f);
        activeCard.setVisibility(VISIBLE);
        displayedDetail = newDetail;
        cardSwitching = false;
        // Recycle the outgoing card immediately so no stale content leaks into its next slide-in.
        stagedCard.clear();
        updateCoverScale(true);

        // Drain the latest-wins slot, if any switch arrived while animating.
        if (pendingSwitch != null) {
            MusicDetail pending = pendingSwitch;
            pendingSwitch = null;
            if (isSameMusic(displayedDetail, pending)) {
                activeCard.bind(pending, sideWidth);
                displayedDetail = pending;
            } else {
                startCardSwitch(pending);
            }
        }
        mediaControlBar.bind(displayedDetail);
    }

    private static boolean isCoverExpanded() {
        MusicDetail detail = NowPlayingInfo.getInstance().getCurrentlyPlayingMusicDetail();
        // Match playback: use slider values rather than Dynamic FPS focus/idle multipliers.
        float targetGain = indi.mopelotus.musichud.client.audio.PlaybackGain.calculate(
                (float)clientConfig.getSoundVolume(), clientConfig.getMixWithVanillaSoundVolume(),
                clientConfig.getMuted(), Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).get().floatValue(),
                Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MUSIC).get().floatValue(), 1);
        if (detail == null || detail.equals(MusicDetail.NONE) || targetGain == 0) {
            return false;
        }
        StreamAudioPlayer.Status status = StreamAudioPlayer.getInstance().getStatus();
        return status == StreamAudioPlayer.Status.PLAYING;
    }

    public void updateCoverScale(boolean animate) {
        if (activeCard == null) {
            return;
        }
        View cover = activeCard.getAlbumImage();
        float target = isCoverExpanded() ? 1f : CARD_COVER_MIN_SCALE;
        if (!animate) {
            cover.setScaleX(target);
            cover.setScaleY(target);
            return;
        }
        if (coverScaleAnimator != null) {
            coverScaleAnimator.cancel();
        }
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(cover, View.SCALE_X, target);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(cover, View.SCALE_Y, target);
        scaleX.setInterpolator(MUSIC_SWITCH_INTERPOLATOR);
        scaleY.setInterpolator(MUSIC_SWITCH_INTERPOLATOR);
        scaleX.setDuration(CARD_ANIM_DURATION_MS);
        scaleY.setDuration(CARD_ANIM_DURATION_MS);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(scaleX, scaleY);
        coverScaleAnimator = set;
        set.start();
    }

    private void startProgressUpdater(MusicDetail musicDetail) {
        var snapshot = nowPlayingInfo.snapshot();
        if (snapshot.musicDetail() != musicDetail) return;
        long duration = snapshot.duration() == null ? musicDetail.getDurationMillis() : snapshot.duration().toMillis();
        progressUpdater.start(() -> playerVisible && isAttachedToWindow() && nowPlayingInfo.snapshot() == snapshot,
                () -> nowPlayingInfo.getPlayedDuration().toMillis(), duration, refreshText -> {
                    if (isSameMusic(displayedDetail, musicDetail)) activeCard.updateProgress(snapshot, refreshText);
                    if (cardSwitching && pendingSwitch == null) stagedCard.updateProgress(snapshot, refreshText);
                });
    }

    public void setAudioStatus(StreamAudioPlayer.Status status) {
        if (activeCard != null && activeCard.getProgressBar() != null) {
            activeCard.getProgressBar().setIndeterminate(
                    status == StreamAudioPlayer.Status.BUFFERING || status == StreamAudioPlayer.Status.RETRYING);
        }
        updateCoverScale(true);
    }

    private static boolean notAbsoluteMusicLyric() {
        return StaggeredLyricScrollView.hasDisplayableLyrics(nowPlayingInfo.snapshot().lyrics());
    }

    public void updateLyricsVisibility() {
        // The switch settles lyrics itself; external refreshes must not resize the moving page.
        if (lyricsScrollView == null || modeAnimating) {
            return;
        }
        applyLyricsVisibility(shouldShowLyrics());
        libraryPage.setVisibility(mode == Mode.LIBRARY ? VISIBLE : GONE);
    }

    private boolean shouldShowLyrics() {
        return mode == Mode.PLAYER && notAbsoluteMusicLyric();
    }

    private void applyLyricsVisibility(boolean show) {
        if (lyricsScrollView == null) {
            return;
        }
        boolean visibleNow = lyricsScrollView.getVisibility() == VISIBLE;
        if (show == visibleNow) {
            return;
        }
        if (show) {
            lyricsScrollView.setVisibility(VISIBLE);
            lyricsScrollView.reinitialize();
        } else {
            lyricsScrollView.suspendLyricFollowingAndHide();
            lyricsScrollView.setVisibility(GONE);
        }
    }

    public void refreshLyrics() {
        if (lyricsScrollView != null) {
            lyricsScrollView.refreshLinesStyle();
        }
    }

    private static final class LibraryColumn extends LinearLayout {
        private final LibraryColumn sections;

        LibraryColumn(Context context, LibraryColumn sections) {
            super(context);
            this.sections = sections;
            setOrientation(VERTICAL);
        }

        @Override
        protected void onViewAdded(View child) {
            super.onViewAdded(child);
            interruptSectionResize();
        }

        @Override
        protected void onViewRemoved(View child) {
            super.onViewRemoved(child);
            interruptSectionResize();
        }

        private void interruptSectionResize() {
            if (sections == null) return;
            // ViewGroup skips layout during bounds animations.
            LayoutTransition transition = sections.getLayoutTransition();
            if (transition != null && transition.isChangingLayout()) {
                transition.cancel(LayoutTransition.CHANGING);
                sections.requestLayout();
            }
        }

        @Override
        protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility != VISIBLE) {
                setLayoutTransition(null);
            } else if (isShown()) {
                requestLayout();
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (getLayoutTransition() == null && isShown()) {
                var transition = sections == null ? StagedLayoutTransition.forListSections()
                        : StagedLayoutTransition.standard();
                LayoutTransitionReflow.attach(transition);
                setLayoutTransition(transition);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            setLayoutTransition(null);
            super.onDetachedFromWindow();
        }
    }

    private void buildLibraryPage(Context context) {
        libraryPage = new ScrollView(context);
        libraryPage.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        libraryPage.setFillViewport(true);
        libraryPage.setVisibility(GONE);
        int margin = dp(SIDE_MARGIN_DP);

        var scrollViewContainer = new LibraryColumn(context, null);
        libraryPage.addView(scrollViewContainer, new LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        int dp24 = dp(24);
        int dp100 = dp(100);
        Button radio = new Button(context);
        radio.setText(I18n.get(MusicHud.MOD_ID + ".radio.title"));
        radio.setOnClickListener(view -> ServerPlaylistDialog.open(view, "", java.util.List.of()));
        var radioParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        radioParams.setMargins(margin, dp(6), margin, 0);
        scrollViewContainer.addView(radio, radioParams);
        {
            nextToPlayRow = new LinearLayout(context);
            nextToPlayRow.setOrientation(VERTICAL);
            nextToPlayRow.setVisibility(GONE);
            nextToPlayRow.setMinimumHeight(dp100);
            LayoutParams params1 = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params1.setMargins(margin, dp(10), margin, 0);
            scrollViewContainer.addView(nextToPlayRow, params1);

            LinearLayout nextToPlayHeader = new LinearLayout(context);
            nextToPlayHeader.setOrientation(HORIZONTAL);
            nextToPlayHeader.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams nextToPlayHeaderParams = new LinearLayout.LayoutParams(MATCH_PARENT, dp24);
            nextToPlayHeaderParams.setMargins(0, 0, 0, dp(8));
            nextToPlayRow.addView(nextToPlayHeader, nextToPlayHeaderParams);

            TextView nextToPlayTitle = new TextView(context);
            nextToPlayTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            nextToPlayTitle.setTextSize(Theme.TEXT_SIZE_NORMAL);
            nextToPlayTitle.setTextStyle(TextPaint.BOLD);
            nextToPlayTitle.setText(I18n.get(MusicHud.MOD_ID + ".text.nextToPlay"));
            nextToPlayHeader.addView(nextToPlayTitle, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

            rotateNextToPlayButton = new ImageButton(context);
            rotateNextToPlayButton.setVisibility(GONE);
            rotateNextToPlayButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Tooltip.attach(rotateNextToPlayButton, I18n.get(MusicHud.MOD_ID + ".button.rotateNextToPlay"));
            Image rotateIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/refresh_ccw_dot.png");
            rotateNextToPlayButton.setImageDrawable(
                    new ScaledImageDrawable(context.getResources(), rotateIcon, dp(16), dp(16)));
            InsetBackgroundFactory.builder()
                    .inset(0)
                    .cornerRadius(dp(4))
                    .build()
                    .applyBackgroundTo(rotateNextToPlayButton);
            rotateNextToPlayButton.setOnClickListener(v -> rotateNextToPlay());
            LinearLayout.LayoutParams rotateButtonParams = new LinearLayout.LayoutParams(dp24, dp24);
            rotateButtonParams.setMargins(dp(8), 0, 0, 0);
            nextToPlayHeader.addView(rotateNextToPlayButton, rotateButtonParams);

            nextToPlayItem = new MusicListItem(context);
            nextToPlayRow.addView(nextToPlayItem, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        {
            queueRow = new LinearLayout(context);
            queueRow.setOrientation(VERTICAL);
            queueRow.setMinimumHeight(dp100);
            LayoutParams params1 = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params1.setMargins(margin, dp(10), margin, 0);
            scrollViewContainer.addView(queueRow, params1);

            TextView queueTitle = new TextView(context);
            queueTitle.setGravity(Gravity.CENTER);
            queueTitle.setTextAlignment(TEXT_ALIGNMENT_CENTER);
            queueTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            queueTitle.setText(I18n.get(MusicHud.MOD_ID + ".text.playQueue"));
            queueTitle.setTextSize(Theme.TEXT_SIZE_NORMAL);
            queueTitle.setTextStyle(TextPaint.BOLD);
            queueTitle.setSingleLine();
            queueRow.addView(queueTitle, new LayoutParams(WRAP_CONTENT, dp24));

            // The list already has its final height during removal.
            queueRow.setClipChildren(false);
            playQueueListView = new LibraryColumn(context, scrollViewContainer);
            LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(0, dp(8), 0, -dp(2));
            queueRow.addView(playQueueListView, params);
        }
        {
            clientIdlePlaySourceView = new LinearLayout(context);
            clientIdlePlaySourceView.setVisibility(GONE);
            clientIdlePlaySourceView.setOrientation(VERTICAL);
            LayoutParams params1 = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            int marginOffset = cardPadding + dp(1);
            params1.setMargins(margin - marginOffset, 0, margin - marginOffset, 0);
            scrollViewContainer.addView(clientIdlePlaySourceView, params1);

            TextView clientIdlePlaySourceViewTitle = new TextView(context);
            clientIdlePlaySourceViewTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            clientIdlePlaySourceViewTitle.setTextSize(Theme.TEXT_SIZE_NORMAL);
            clientIdlePlaySourceViewTitle.setTextStyle(TextPaint.BOLD);
            clientIdlePlaySourceViewTitle.setText(I18n.get(MusicHud.MOD_ID + ".text.idlePlaySources"));
            Tooltip.attach(clientIdlePlaySourceViewTitle, I18n.get(MusicHud.MOD_ID + ".text.idlePlaySourcesDescription"));
            LinearLayout.LayoutParams clientTitleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            clientTitleParams.setMargins(marginOffset, dp(16), marginOffset, 0);
            clientIdlePlaySourceView.addView(clientIdlePlaySourceViewTitle, clientTitleParams);

            clientIdlePlaySourceView.setClipChildren(false);
            clientIdlePlaySourceCardsList = new LibraryColumn(context, scrollViewContainer);
            LinearLayout.LayoutParams clientCardsParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            clientCardsParams.setMargins(0, dp(4), 0, 0);
            clientIdlePlaySourceView.addView(clientIdlePlaySourceCardsList, clientCardsParams);
        }
        {
            serverIdlePlaySourceView = new LinearLayout(context);
            serverIdlePlaySourceView.setVisibility(GONE);
            serverIdlePlaySourceView.setOrientation(VERTICAL);
            LayoutParams params1 = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            int marginOffset = cardPadding + dp(1);
            params1.setMargins(margin - marginOffset, 0, margin - marginOffset, 0);
            serverIdlePlaySourceView.setLayoutParams(params1);
            scrollViewContainer.addView(serverIdlePlaySourceView, params1);

            TextView serverIdlePlaySourceViewTitle = new TextView(context);
            serverIdlePlaySourceViewTitle.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            serverIdlePlaySourceViewTitle.setTextSize(Theme.TEXT_SIZE_NORMAL);
            serverIdlePlaySourceViewTitle.setTextStyle(TextPaint.BOLD);
            serverIdlePlaySourceViewTitle.setText(I18n.get(MusicHud.MOD_ID + ".text.othersIdlePlaySources"));
            Tooltip.attach(serverIdlePlaySourceViewTitle, I18n.get(MusicHud.MOD_ID + ".text.idlePlaySourcesDescription"));
            LinearLayout.LayoutParams serverTitleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            serverTitleParams.setMargins(marginOffset, dp(16), marginOffset, 0);
            serverIdlePlaySourceView.addView(serverIdlePlaySourceViewTitle, serverTitleParams);

            serverIdlePlaySourceView.setClipChildren(false);
            serverIdlePlaySourceCardsList = new LibraryColumn(context, scrollViewContainer);
            LinearLayout.LayoutParams serverCardsParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            serverCardsParams.setMargins(0, dp(4), 0, 0);
            serverIdlePlaySourceView.addView(serverIdlePlaySourceCardsList, serverCardsParams);
        }
    }

    /** Rebuilds the library lists from the current queue / idle play source state. */
    private void refreshLibrary() {
        if (playQueueListView == null) {
            return;
        }
        playQueueListView.removeAllViews();
        idlePlaySourceCardMap.clear();
        clientIdlePlaySourceCardsList.removeAllViews();
        serverIdlePlaySourceCardsList.removeAllViews();
        if (!clientConfig.getEnable()) {
            clientIdlePlaySourceView.setVisibility(GONE);
            serverIdlePlaySourceView.setVisibility(GONE);
            queueRow.setVisibility(GONE);
            applyNextToPlay(false, null);
            return;
        }
        localPlayer = Minecraft.getInstance().player;

        clientIdlePlaySources.forEach(idlePlaySource -> {
            if (!idlePlaySourceCardMap.containsKey(CardKey.of(true, idlePlaySource))) {
                addIdlePlaySourceTo(idlePlaySource, clientIdlePlaySourceCardsList, true);
            }
        });
        serverIdlePlaySources.forEach(idlePlaySource -> {
            if (localPlayer != null && !idlePlaySource.getPusherInfo().getPlayerUUID().equals(localPlayer.getUUID())
                    && !idlePlaySourceCardMap.containsKey(CardKey.of(false, idlePlaySource))) {
                addIdlePlaySourceTo(idlePlaySource, serverIdlePlaySourceCardsList, false);
            }
        });
        checkIdlePlaySources(clientIdlePlaySources, clientIdlePlaySourceView);
        checkIdlePlaySources(serverIdlePlaySources, serverIdlePlaySourceView);

        Queue<QueueItem> queue = musicService.getMusicQueue();
        checkQueueVisibility(queue);
        // Network listeners may append or remove entries while the sidebar is being attached.
        for (QueueItem item : List.copyOf(queue)) {
            addMusicQueueItem(item, playQueueListView);
        }
    }

    private void addIdlePlaySourceTo(MusicCollection musicCollection, ViewGroup targetView, boolean local) {
        if (!clientConfig.getEnable()) return;
        MusicCollectionCard child = new MusicCollectionCard(getContext(), musicCollection, musicCollection.getPusherInfo(), dp(58));
        child.setImageCornerRadius(dp(4));
        child.setBackgroundPadding(cardPadding);
        child.setOrientation(HORIZONTAL);
        targetView.addView(child, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        idlePlaySourceCardMap.put(CardKey.of(local, musicCollection), child);
    }

    private void checkQueueVisibility(Queue<QueueItem> queue) {
        if (!clientConfig.getEnable()) {
            queueRow.setVisibility(GONE);
            applyNextToPlay(false, null);
            return;
        }
        if (queue.isEmpty()) {
            queueRow.setVisibility(GONE);
            checkNextToPlay(nowPlayingInfo.snapshot().nextToPlay());
        } else {
            queueRow.setVisibility(VISIBLE);
            QueueItem peek = queue.peek();
            checkNextToPlay(peek == null ? MusicDetail.NONE : peek.musicDetail());
        }
    }

    private void checkIdlePlaySources(Set<MusicCollection> idlePlaySources, View targetView) {
        boolean hasCards = targetView == serverIdlePlaySourceView
                ? serverIdlePlaySourceCardsList.getChildCount() > 0 : !idlePlaySources.isEmpty();
        int visibility = clientConfig.getEnable() && hasCards ? VISIBLE : GONE;
        if (targetView.getVisibility() != visibility) {
            targetView.setVisibility(visibility);
        }
        checkQueueVisibility(musicService.getMusicQueue());
    }

    private void checkNextToPlay(MusicDetail nextIdle) {
        if (!clientConfig.getEnable()) {
            applyNextToPlay(false, null);
            return;
        }
        Queue<QueueItem> musicQueue = musicService.getMusicQueue();
        boolean hasIdlePlaySources = !musicService.getIdlePlaySourceState().local().getSources().isEmpty()
                || !musicService.getIdlePlaySourceState().external().getSources().isEmpty();
        MusicDetail next = hasIdlePlaySources && nextIdle != null ? nextIdle : null;
        boolean show = musicQueue.isEmpty() && next != null && !next.equals(MusicDetail.NONE);
        applyNextToPlay(show, show ? nextIdle : null);
    }

    /**
     * Drives visibility and content of the "next to play" row. When the row is already showing a
     * different track, the switch is animated: the old content shrinks to {@link #NEXT_TO_PLAY_MIN_SCALE}
     * and fades out, then the new content is bound and enters in reverse.
     */
    private void applyNextToPlay(boolean show, MusicDetail nextIdle) {
        if (!show) {
            pendingNextToPlay = null;
            cancelNextToPlayAnimation();
            nextToPlayRow.setVisibility(GONE);
            resetNextToPlayItemVisual();
            return;
        }
        if (nextToPlayAnimator != null) {
            // A switch is already in flight: keep only the newest target.
            pendingNextToPlay = nextIdle;
            return;
        }
        boolean itemShown = nextToPlayRow.getVisibility() == VISIBLE;
        nextToPlayRow.setVisibility(VISIBLE);
        if (itemShown && sameNextTrack(nextToPlayItem.getMusicDetail(), nextIdle)) {
            if (nextToPlayItem.getMusicDetail() != nextIdle) nextToPlayItem.bindData(nextIdle);
            updateNextToPlayRotateButton(nextIdle);
            return;
        }
        if (!itemShown) {
            // First appearance: bind in place, no outgoing content to animate.
            nextToPlayRow.setVisibility(VISIBLE);
            nextToPlayItem.bindData(nextIdle);
            resetNextToPlayItemVisual();
            updateNextToPlayRotateButton(nextIdle);
            return;
        }
        startNextToPlaySwitch(nextIdle);
    }

    private void startNextToPlaySwitch(MusicDetail target) {
        pendingNextToPlay = null;
        ObjectAnimator outAlpha = ObjectAnimator.ofFloat(nextToPlayItem, View.ALPHA,
                nextToPlayItem.getAlpha(), 0f);
        ObjectAnimator outScaleX = ObjectAnimator.ofFloat(nextToPlayItem, View.SCALE_X,
                nextToPlayItem.getScaleX(), NEXT_TO_PLAY_MIN_SCALE);
        ObjectAnimator outScaleY = ObjectAnimator.ofFloat(nextToPlayItem, View.SCALE_Y,
                nextToPlayItem.getScaleY(), NEXT_TO_PLAY_MIN_SCALE);
        AnimatorSet outSet = new AnimatorSet();
        outSet.playTogether(outAlpha, outScaleX, outScaleY);
        outSet.setDuration(NEXT_TO_PLAY_ANIM_DURATION_MS);
        outSet.setInterpolator(NEXT_TO_PLAY_INTERPOLATOR);
        nextToPlayAnimator = outSet;
        outSet.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                // Stale callbacks (canceled / replaced) must not settle a newer transition.
                if (nextToPlayAnimator != outSet) {
                    return;
                }
                MusicDetail bindTarget = target;
                // A newer target may have arrived during the fade-out; skip the stale one entirely.
                if (pendingNextToPlay != null) {
                    bindTarget = pendingNextToPlay;
                    pendingNextToPlay = null;
                }
                nextToPlayItem.clearData();
                nextToPlayItem.bindData(bindTarget);
                updateNextToPlayRotateButton(bindTarget);
                postSidebar(() -> {
                    if (nextToPlayAnimator == outSet) startNextToPlayEnter();
                });
            }
        });
        outSet.start();
    }

    private void startNextToPlayEnter() {
        nextToPlayItem.setAlpha(0f);
        nextToPlayItem.setScaleX(NEXT_TO_PLAY_MIN_SCALE);
        nextToPlayItem.setScaleY(NEXT_TO_PLAY_MIN_SCALE);
        ObjectAnimator inAlpha = ObjectAnimator.ofFloat(nextToPlayItem, View.ALPHA, 0f, 1f);
        ObjectAnimator inScaleX = ObjectAnimator.ofFloat(nextToPlayItem, View.SCALE_X,
                NEXT_TO_PLAY_MIN_SCALE, 1f);
        ObjectAnimator inScaleY = ObjectAnimator.ofFloat(nextToPlayItem, View.SCALE_Y,
                NEXT_TO_PLAY_MIN_SCALE, 1f);
        AnimatorSet inSet = new AnimatorSet();
        inSet.playTogether(inAlpha, inScaleX, inScaleY);
        inSet.setDuration(NEXT_TO_PLAY_ANIM_DURATION_MS);
        inSet.setInterpolator(NEXT_TO_PLAY_INTERPOLATOR);
        nextToPlayAnimator = inSet;
        inSet.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (nextToPlayAnimator != inSet) {
                    return;
                }
                nextToPlayAnimator = null;
                resetNextToPlayItemVisual();
                if (pendingNextToPlay != null) {
                    MusicDetail pending = pendingNextToPlay;
                    pendingNextToPlay = null;
                    applyNextToPlay(true, pending);
                }
            }
        });
        inSet.start();
    }

    private void cancelNextToPlayAnimation() {
        AnimatorSet animator = nextToPlayAnimator;
        // Clear the field first so the cancel callback is treated as stale and does not advance.
        nextToPlayAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private void resetNextToPlayItemVisual() {
        nextToPlayItem.setAlpha(1f);
        nextToPlayItem.setScaleX(1f);
        nextToPlayItem.setScaleY(1f);
    }

    private void updateNextToPlayRotateButton(MusicDetail nextIdle) {
        MusicDetail next = nextIdle;
        rotateNextToPlayButton.setVisibility(
                next != null && isLocalPlayer(next.getPusherInfo().getPlayerUUID()) ? VISIBLE : GONE);
    }

    private static boolean isLocalPlayer(UUID playerUUID) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getUUID().equals(playerUUID);
    }

    private static boolean sameNextTrack(MusicDetail left, MusicDetail right) {
        return left == right || left != null && right != null && left.getId() == right.getId()
                && Objects.equals(left.getSourceRef(), right.getSourceRef())
                && Objects.equals(left.getSourcePartRef(), right.getSourcePartRef())
                && Objects.equals(left.getSourceKind(), right.getSourceKind())
                && Objects.equals(left.getPlaybackSource(), right.getPlaybackSource())
                && Objects.equals(left.getPusherInfo(), right.getPusherInfo());
    }

    private void rotateNextToPlay() {
        ImageButton button = rotateNextToPlayButton;
        long ticket = generation;
        button.setEnabled(false);
        musicService.rotateNextToPlay().thenAccept(result -> callbacks.post(MuiModApi::postToUiThread, ticket, () -> {
            if (!isAttachedToWindow() || button != rotateNextToPlayButton) return;
            button.setEnabled(true);
            if (!Boolean.TRUE.equals(result.extraData())) {
                indi.mopelotus.musichud.client.ui.ToastUtil.show(Toast.makeText(getContext(),
                        I18n.get(result.message()), Toast.LENGTH_SHORT));
            }
        }));
    }

    private void addMusicQueueItem(QueueItem item, LinearLayout playQueueView) {
        MusicDetail musicDetail = item.musicDetail();
        var musicListItem = new MusicListItem(getContext());
        musicListItem.bindData(musicDetail);
        musicListItem.setTag(item.queueUniqueID());
        LayoutParams layoutParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, WRAP_CONTENT);
        layoutParams.setMargins(0, 0, 0, dp(10));
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && musicDetail.getPusherInfo().getPlayerUUID().equals(player.getUUID())) {
            musicListItem.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/trash_2.png",
                    I18n.get(MusicHud.MOD_ID + ".button.remove"), v -> {
                        int index = playQueueView.indexOfChild(musicListItem);
                        if (index >= 0) MusicService.getInstance().sendRemoveMusicFromQueue(index, item);
                    });
        }
        musicListItem.setLayoutParams(layoutParams);
        playQueueView.addView(musicListItem, layoutParams);
    }

    private View findQueueItem(QueueItem item) {
        if (playQueueListView == null) return null;
        for (int i = 0; i < playQueueListView.getChildCount(); i++) {
            View row = playQueueListView.getChildAt(i);
            if (item.queueUniqueID().equals(row.getTag())) return row;
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        // The panel can float above the page; consume taps on empty areas so they never reach it.
        return true;
    }

    private void registerLibraryListeners() {
        if (localAddRegister != null) {
            return;
        }
        localAddRegister = musicService.getIdlePlaySourceState().local().onAdd(localAddListener);
        localRemoveRegister = musicService.getIdlePlaySourceState().local().onRemove(localRemoveListener);
        serverAddRegister = musicService.getIdlePlaySourceState().external().onAdd(serverAddListener);
        serverRemoveRegister = musicService.getIdlePlaySourceState().external().onRemove(serverRemoveListener);
        Queue<QueueItem> queue = musicService.getMusicQueue();
        musicQueuePushListener = item -> postSidebar(() -> {
            if (queue.stream().anyMatch(value -> value.queueUniqueID().equals(item.queueUniqueID()))
                    && findQueueItem(item) == null) addMusicQueueItem(item, playQueueListView);
            checkQueueVisibility(queue);
        });
        musicQueueRemoveListener = (removeIndex, item) -> postSidebar(() -> {
            View row = findQueueItem(item);
            if (row != null && queue.stream().noneMatch(value -> value.queueUniqueID().equals(item.queueUniqueID())))
                playQueueListView.removeView(row);
            checkQueueVisibility(queue);
        });
        musicService.getMusicQueuePushListeners().add(musicQueuePushListener);
        musicService.getMusicQueueRemoveListeners().add(musicQueueRemoveListener);
    }

    private void unregisterLibraryListeners() {
        if (localAddRegister != null) {
            localAddRegister.unregister();
            localAddRegister = null;
        }
        if (localRemoveRegister != null) {
            localRemoveRegister.unregister();
            localRemoveRegister = null;
        }
        if (serverAddRegister != null) {
            serverAddRegister.unregister();
            serverAddRegister = null;
        }
        if (serverRemoveRegister != null) {
            serverRemoveRegister.unregister();
            serverRemoveRegister = null;
        }
        if (musicQueuePushListener != null) {
            musicService.getMusicQueuePushListeners().remove(musicQueuePushListener);
            musicQueuePushListener = null;
        }
        if (musicQueueRemoveListener != null) {
            musicService.getMusicQueueRemoveListeners().remove(musicQueueRemoveListener);
            musicQueueRemoveListener = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        generation = callbacks.next();
        rotateNextToPlayButton.setEnabled(true);
        registerLibraryListeners();
        refreshLibrary();
        if (!audioListenerRegistered) {
            StreamAudioPlayer.getInstance().getStatusChangeListener().add(statusListener);
            audioListenerRegistered = true;
        }
        setAudioStatus(StreamAudioPlayer.getInstance().getStatus());
        updateProgressUpdaterForMode();
    }

    @Override
    protected void onDetachedFromWindow() {
        generation = callbacks.next();
        unregisterLibraryListeners();
        panel.finish();
        stopMorphLoop();
        cancelHeaderAnimator();
        snapMorphTo(targetProgress());
        if (lowerViewport != null) {
            lowerViewport.settle(mode == Mode.LIBRARY);
        }
        setContentTransitionsEnabled(true);
        if (audioListenerRegistered) {
            StreamAudioPlayer.getInstance().getStatusChangeListener().remove(statusListener);
            audioListenerRegistered = false;
        }
        cancelNextToPlayAnimation();
        resetNextToPlayItemVisual();
        if (cardAnimator != null) {
            AnimatorSet running = cardAnimator;
            cardAnimator = null;
            running.cancel();
            activeCard.setTranslationY(0f);
            activeCard.setAlpha(1f);
            stagedCard.setVisibility(INVISIBLE);
            stagedCard.clear();
        }
        if (coverScaleAnimator != null) {
            coverScaleAnimator.cancel();
            coverScaleAnimator = null;
        }
        cardSwitching = false;
        pendingSwitch = null;
        pendingNextToPlay = null;
        pendingPlayerGone = false;
        progressUpdater.stop();
        super.onDetachedFromWindow();
    }

    /** Re-reads all sidebar content after a global refresh (config / login / reconnect). */
    public void refresh() {
        refreshLibrary();
        updateCoverScale(true);
        refreshLyrics();
        updateLyricsVisibility();
    }

    private static float morphResponse(float seconds) {
        return seconds * MORPH_TIME_SCALE;
    }

    /**
     * Collapses by scaling its measured height and alpha; the child keeps its natural height so the
     * header contents never reflow while the footer expands.
     */
    private static final class CollapsibleHeader extends ViewGroup {
        private float visibleFraction = 1f;

        CollapsibleHeader(Context context) {
            super(context);
            setClipChildren(true);
        }

        void setVisibleFraction(float fraction) {
            float clamped = Math.clamp(fraction, 0f, 1f);
            if (visibleFraction == clamped) {
                return;
            }
            visibleFraction = clamped;
            setAlpha(clamped);
            requestLayout();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int widthMode = MeasureSpec.getMode(widthMeasureSpec);
            int width = widthMode == MeasureSpec.UNSPECIFIED
                    ? Math.max(getSuggestedMinimumWidth(), getWidth())
                    : MeasureSpec.getSize(widthMeasureSpec);
            int childWidth = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            int naturalHeight = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) {
                    continue;
                }
                child.measure(MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                naturalHeight = Math.max(naturalHeight, child.getMeasuredHeight());
            }
            int height = Math.round(naturalHeight * visibleFraction);
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int childLeft = getPaddingLeft();
            int childTop = getPaddingTop();
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) {
                    continue;
                }
                child.layout(childLeft, childTop,
                        childLeft + child.getMeasuredWidth(), childTop + child.getMeasuredHeight());
            }
        }
    }

    /**
     * Holds the lyrics and library pages. During a switch the pages keep the heights they will have
     * at the end of the animation and are only translated, so the viewport clipping changes while
     * the page contents themselves never reflow.
     */
    private static final class LowerPageViewport extends ViewGroup {
        private View lyricsPage;
        private View libraryPage;
        private int lyricsRestHeight = -1;
        private int libraryRestHeight = -1;
        private boolean frozen;
        private float slideProgress;

        LowerPageViewport(Context context) {
            super(context);
            setClipChildren(true);
        }

        void setPages(View lyrics, View library) {
            lyricsPage = lyrics;
            libraryPage = library;
            addView(lyrics, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
            addView(library, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }

        void freeze(int lyricsHeight, int libraryHeight) {
            lyricsRestHeight = Math.max(0, lyricsHeight);
            libraryRestHeight = Math.max(0, libraryHeight);
            frozen = true;
            measureRest(lyricsPage, lyricsRestHeight);
            measureRest(libraryPage, libraryRestHeight);
            setSlideProgress(slideProgress);
            requestLayout();
        }

        void holdSizes() {
            if (frozen) {
                return;
            }
            frozen = true;
            requestLayout();
        }

        void releaseSizes() {
            if (!frozen) {
                return;
            }
            frozen = false;
            lyricsRestHeight = -1;
            libraryRestHeight = -1;
            requestLayout();
        }

        void settle(boolean libraryActive) {
            frozen = false;
            lyricsRestHeight = -1;
            libraryRestHeight = -1;
            slideProgress = libraryActive ? 1f : 0f;
            applyTranslations();
            requestLayout();
        }

        void setSlideProgress(float progress) {
            slideProgress = Math.clamp(progress, 0f, 1f);
            applyTranslations();
        }

        private void applyTranslations() {
            int width = getWidth();
            if (lyricsPage != null) {
                lyricsPage.setTranslationX(-slideProgress * width);
            }
            if (libraryPage != null) {
                libraryPage.setTranslationX((1f - slideProgress) * width);
            }
        }

        private void measureRest(View page, int height) {
            if (page == null || page.getVisibility() == GONE) {
                return;
            }
            int width = getWidth();
            if (width <= 0) {
                return;
            }
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            if (!frozen) {
                measureFull(lyricsPage, width, height);
                measureFull(libraryPage, width, height);
            }
            setMeasuredDimension(width, height);
        }

        private static void measureFull(View page, int width, int height) {
            if (page == null || page.getVisibility() == GONE) {
                return;
            }
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            layoutPage(lyricsPage);
            layoutPage(libraryPage);
        }

        private static void layoutPage(View page) {
            if (page == null || page.getVisibility() == GONE) {
                return;
            }
            page.layout(0, 0, page.getMeasuredWidth(), page.getMeasuredHeight());
        }
    }
}
