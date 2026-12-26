package indi.mopelotus.musichud.client.ui.screen;

import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.animation.ValueAnimator;
import icyllis.modernui.fragment.Fragment;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.Drawable;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.util.DataSet;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.services.ConnectionManager;
import indi.mopelotus.musichud.client.services.LoginService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.*;
import indi.mopelotus.musichud.client.ui.components.volume.VolumeUiController;
import indi.mopelotus.musichud.client.ui.pages.ConfigView;
import indi.mopelotus.musichud.client.ui.pages.HomeView;
import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView;
import indi.mopelotus.musichud.client.ui.pages.search.SearchView;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import indi.mopelotus.musichud.client.utils.ui.Easing;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.LayoutTransitionReflow;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.function.Consumer;
import indi.mopelotus.musichud.interfaces.Unregister;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MainFragment extends Fragment {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final ConnectionManager connectionManager = ConnectionManager.getInstance();
    private static final String PAGE_HOME = "Home";
    private static final String ICON_LIBRARY = "/assets/musichud_tuneweave/textures/gui/icons/square_library.png";
    private static final String ICON_TURNTABLE = "/assets/musichud_tuneweave/textures/gui/icons/turntable.png";
    private static final int NAVIGATOR_BACKGROUND_ANIMATION_DURATION = 300;
    private static volatile MainFragment instance = null;

    static {
        MusicHud.getConnectStatusListeners().add(status -> {
            MainFragment target = instance;
            if (target != null) MuiModApi.postToUiThread(() -> {
                if (instance == target && target.visible) target.refreshServerConnectStatus();
            });
        });
    }

    private final NowPlayingInfo playingInfo = NowPlayingInfo.getInstance();
    private volatile boolean visible = false;
    private Unregister playbackStateRegister;
    private Unregister loginStateRegister;
    private final Consumer<NowPlayingInfo.PlaybackSnapshot> playbackStateListener = snapshot ->
            MuiModApi.postToUiThread(() -> {
                if (instance == this && visible && playingInfo.snapshot() == snapshot) applySnapshot(snapshot, true);
            });
    private indi.mopelotus.musichud.client.update.ClientUpdateUi updateUi;
    @Setter
    private int defaultSelectedIndex = 0;
    private Button switchServerConnectButton;
    @Getter
    private RouterContainer routerContainer;
    private Button sidebarButton;
    private SidebarView sidebar;
    private LinearLayout contentRow;
    private LinearLayout navigatorWrapper;
    private ValueAnimator navigatorBackgroundAnimator;
    private SidebarView.Mode otherPageMode = SidebarView.Mode.LIBRARY;
    private LinearLayout connectLayout;

    public MainFragment() {
    }

    public static void refresh() {
        HomeView homeView = HomeView.getInstance();
        if (homeView != null) {
            homeView.refresh();
        }
        SearchView searchView = SearchView.getInstance();
        if (searchView != null) {
            searchView.refresh();
        }
        AccountBaseView accountBaseView = AccountBaseView.getInstance();
        if (accountBaseView != null) {
            accountBaseView.refresh();
        }
        MainFragment target = instance;
        if (target != null && target.visible) {
            if (target.sidebar != null) target.sidebar.refresh();
            target.applySnapshot(target.playingInfo.snapshot(), false);
            target.refreshServerConnectStatus();
        }
    }

    public static void refreshCoverScale() {
        MainFragment target = instance;
        if (target == null) {
            return;
        }
        try {
            MuiModApi.postToUiThread(() -> {
                if (instance != target || !target.visible) return;
                VolumeUiController.getInstance().refresh();
                if (target.sidebar != null) {
                    target.sidebar.updateCoverScale(true);
                }
                HomeView homeView = HomeView.getInstance();
                if (homeView != null) {
                    homeView.updateCoverScale(true);
                }
            });
        } catch (IllegalStateException ignored) {
            // UI not ready or shutting down
        }
    }

    public static void refreshLyricViews() {
        HomeView homeView = HomeView.getInstance();
        if (homeView != null) {
            StaggeredLyricScrollView staggeredLyricScrollView = homeView.getStaggeredLyricScrollView();
            if (staggeredLyricScrollView != null) {
                MuiModApi.postToUiThread(() -> {
                    if (HomeView.getInstance() == homeView && homeView.getStaggeredLyricScrollView() == staggeredLyricScrollView) {
                        staggeredLyricScrollView.refreshLinesStyle();
                    }
                });
            }
        }
        MainFragment target = instance;
        if (target != null && target.visible && target.sidebar != null) {
            MuiModApi.postToUiThread(() -> {
                if (instance == target && target.visible && target.sidebar != null) target.sidebar.refreshLyrics();
            });
        }
    }

    public static @Nullable MainFragment getInstance() {
        return instance;
    }

    private void applySnapshot(NowPlayingInfo.PlaybackSnapshot snapshot, boolean animate) {
        if (sidebar != null) {
            sidebar.bindMusic(snapshot.musicDetail(), snapshot.nextToPlay(), snapshot.lyrics(), animate);
        }
    }

    public static void refreshLyricsSidebarVisibility() {
        MainFragment target = instance;
        if (target == null) return;
        MuiModApi.postToUiThread(() -> {
            if (instance == target && target.visible && target.sidebar != null) target.sidebar.updateLyricsVisibility();
        });
    }

    private void reset() {
        visible = false;
        defaultSelectedIndex = 0;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable DataSet savedInstanceState) {
        try {
            instance = this;
            visible = true;
            var context = requireContext();

            var root = new FrameLayout(context);
            root.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            root.addView(new MinecraftBackgroundView(context),
                    new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

            FrameLayout base = new FrameLayout(context);
            PlatformIconUtils.prepare(base.dp(PlatformSelector.ICON_SIZE_DP));
            int dp12 = base.dp(12);
            base.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            root.addView(base, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

            // Everything except the floating control bar keeps its original row arrangement.
            contentRow = new LinearLayout(context);
            contentRow.setOrientation(LinearLayout.HORIZONTAL);
            // Allow the account shelves to draw into the sidebar padding and outside the router.
            contentRow.setClipChildren(false);
            contentRow.setClipToPadding(false);
            base.addView(contentRow, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

            boolean inGame = Minecraft.getInstance().player != null;

            routerContainer = new RouterContainer(context);
            RouterContainer owner = routerContainer;
            loginStateRegister = LoginService.getInstance().addLoginStateListener(ignored ->
                    MuiModApi.postToUiThread(() -> {
                        if (instance == this && visible && routerContainer == owner) owner.discardStaleDetails();
                    }));
            routerContainer.setClipChildren(false);
            routerContainer.setAnimationStyle(RouterContainer.AnimationStyle.SCALE_FADE_ROOT);
            routerContainer.setAnimationDuration(300);
            LinearLayout.LayoutParams params1 = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
            if (!inGame) {
                params1.setMargins(routerContainer.dp(128), 0, routerContainer.dp(128), 0);
            }
            contentRow.addView(routerContainer, params1);

            if (inGame) {
                sidebar = new SidebarView(context);
                sidebar.setVisibility(View.GONE);
                FrameLayout.LayoutParams sidebarParams =
                        new FrameLayout.LayoutParams(sidebar.getPanelWidth(), MATCH_PARENT);
                sidebarParams.gravity = Gravity.TOP | Gravity.START;
                sidebarParams.setMargins(dp12, base.dp(64), 0, dp12);
                base.addView(sidebar, sidebarParams);
            }
            {
                LinearLayout controlBar = new LinearLayout(context);
                var params = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
                params.gravity = Gravity.TOP | Gravity.START;
                params.setMargins(dp12, dp12, 0, 0);
                // Added after the content row so its blur can sample what is painted underneath.
                base.addView(controlBar, params);

                {
                    navigatorWrapper = new LinearLayout(context);
                    navigatorWrapper.setOrientation(LinearLayout.HORIZONTAL);
                    var layoutTransition = StagedLayoutTransition.standard();
                    LayoutTransitionReflow.attach(layoutTransition);
                    navigatorWrapper.setLayoutTransition(layoutTransition);
                    int dp2 = navigatorWrapper.dp(2);
                    PanelStyle.applyDynamically(navigatorWrapper, navigatorWrapper.dp(16),
                            new InsetBackgroundFactory.Padding(dp2, dp2, dp2, dp2),
                            InsetBackgroundFactory.BackdropBlur.UI_LAYER);
                    // Runs after PanelStyle's attach listener, which rebuilds the background on re-attach.
                    navigatorWrapper.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        @Override
                        public void onViewAttachedToWindow(View v) {
                            updateNavigatorBackground(false);
                        }

                        @Override
                        public void onViewDetachedFromWindow(View v) {
                            cancelNavigatorBackgroundAnimator();
                        }
                    });
                    controlBar.addView(navigatorWrapper, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                    InsetBackgroundFactory factory = InsetBackgroundFactory.builder()
                            .padding(new InsetBackgroundFactory.Padding(controlBar.dp(2), controlBar.dp(1), controlBar.dp(2), controlBar.dp(1)))
                            .cornerRadius(controlBar.dp(14)).inset(controlBar.dp(1)).build();
                    {
                        sidebarButton = new Button(context) {
                            @Override
                            protected boolean dispatchHoverEvent(@NotNull MotionEvent event) {
                                Tooltip.handleHover(this, event);
                                return super.dispatchHoverEvent(event);
                            }
                        };
                        sidebarButton.setTextSize(Theme.TEXT_SIZE_LARGE);
                        sidebarButton.setTextColor(Theme.NORMAL_TEXT_COLOR);
                        sidebarButton.setGravity(Gravity.CENTER);
                        factory.applyBackgroundTo(sidebarButton);
                        sidebarButton.setOnClickListener(b -> toggleSidebar());
                        sidebarButton.setWidth(sidebarButton.dp(40));
                        sidebarButton.setHeight(sidebarButton.dp(40));

                        navigatorWrapper.addView(sidebarButton, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                        refreshSidebarStatus();
                    }
                    {
                        View divider = new View(context);
                        ShapeDrawable dividerBg = new ShapeDrawable();
                        dividerBg.setShape(ShapeDrawable.VLINE);
                        dividerBg.setSize(divider.dp(1), divider.dp(1));
                        dividerBg.setColor(Theme.DIVIDER_COLOR);
                        divider.setBackground(dividerBg);
                        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(divider.dp(1), MATCH_PARENT);
                        dividerParams.setMargins(divider.dp(2), divider.dp(8), divider.dp(2), divider.dp(8));
                        navigatorWrapper.addView(divider, dividerParams);
                    }
                    {
                        NavigatorWidget navigator = new NavigatorWidget(context, routerContainer);
                        if (inGame) {
                            var homeNav = navigator.createNavigationPage("Home", "/assets/musichud_tuneweave/textures/gui/icons/house.png",
                                    I18n.get(MusicHud.MOD_ID + ".text.page.home"), HomeView::new);
                            var searchNav = navigator.createNavigationPage("Search", "/assets/musichud_tuneweave/textures/gui/icons/search.png",
                                    I18n.get(MusicHud.MOD_ID + ".text.page.search"), SearchView::new);
                            var accountNav = navigator.createNavigationPage("Account", "/assets/musichud_tuneweave/textures/gui/icons/square_user_round.png",
                                    I18n.get(MusicHud.MOD_ID + ".text.page.account"), AccountBaseView::new);
                            var settingsNav = navigator.createNavigationPage("Settings", "/assets/musichud_tuneweave/textures/gui/icons/settings.png",
                                    I18n.get(MusicHud.MOD_ID + ".text.page.setting"), ConfigView::new);
                            NavigatorWidget.NavigationMeta defaultMeta = List.of(homeNav, searchNav, accountNav, settingsNav).get(defaultSelectedIndex);
                            defaultMeta.select();
                        } else {
                            var settingsNav = navigator.createNavigationPage("Settings", "/assets/musichud_tuneweave/textures/gui/icons/settings.png",
                                    I18n.get(MusicHud.MOD_ID + ".text.page.setting"), ConfigView::new);
                            settingsNav.select();
                            navigatorWrapper.setVisibility(View.GONE);
                        }
                        navigatorWrapper.addView(navigator, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                    }
                    {
                        connectLayout = new LinearLayout(context);
                        connectLayout.setOrientation(LinearLayout.HORIZONTAL);
                        navigatorWrapper.addView(connectLayout, new LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT));

                        View divider = new View(context);
                        ShapeDrawable dividerBg = new ShapeDrawable();
                        dividerBg.setShape(ShapeDrawable.VLINE);
                        dividerBg.setSize(divider.dp(1), divider.dp(1));
                        dividerBg.setColor(Theme.DIVIDER_COLOR);
                        divider.setBackground(dividerBg);
                        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(divider.dp(1), MATCH_PARENT);
                        dividerParams.setMargins(divider.dp(2), divider.dp(8), divider.dp(2), divider.dp(8));
                        connectLayout.addView(divider, dividerParams);

                        switchServerConnectButton = new Button(context) {
                            @Override
                            protected boolean dispatchHoverEvent(@NotNull MotionEvent event) {
                                Tooltip.handleHover(this, event);
                                return super.dispatchHoverEvent(event);
                            }
                        };
                        switchServerConnectButton.setTextSize(Theme.TEXT_SIZE_LARGE);
                        switchServerConnectButton.setTextColor(Theme.NORMAL_TEXT_COLOR);
                        switchServerConnectButton.setGravity(Gravity.CENTER);
                        factory.applyBackgroundTo(switchServerConnectButton);
                        switchServerConnectButton.setOnClickListener(b -> connectionManager.toggleConnection());
                        switchServerConnectButton.setWidth(switchServerConnectButton.dp(40));
                        switchServerConnectButton.setHeight(switchServerConnectButton.dp(40));

                        connectLayout.addView(switchServerConnectButton, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                        refreshServerConnectStatus();
                    }
                }
            }
            routerContainer.setOnPageChangeListener(new RouterContainer.OnPageChangeListener() {
                @Override
                public void onPageChangeStart(@Nullable String fromKey, @NonNull String toKey) {
                    // Only a Home transition changes the sidebar's docked state, so serialize those.
                    boolean sidebarChanges = PAGE_HOME.equals(fromKey) || PAGE_HOME.equals(toKey);
                    routerContainer.setTransitionType(
                            sidebarChanges ? RouterContainer.TransitionType.SERIAL : RouterContainer.TransitionType.CROSS
                    );
                }

                @Override
                public void onPageChangeEnd(@NonNull String pageKey) {
                    // Late safety net: the panel may have been built after the initial navigation.
                    updateSidebarForPage();
                    updateNavigatorBackground(false);
                    refreshSidebarStatus();
                }

                @Override
                public void onTransitionStart(@Nullable String fromKey, @NonNull String toKey,
                                              @NonNull RouterContainer.TransitionType type) {
                    VolumeUiController.getInstance().dismiss();
                    // transitionTargetKey is already set, so isHomePage() resolves the incoming page.
                    updateNavigatorBackground(true);
                    if ("Home".equals(toKey)) {
                        HomeView homeView = HomeView.getInstance();
                        if (homeView != null) {
                            StaggeredLyricScrollView scrollView = homeView.getStaggeredLyricScrollView();
                            if (scrollView != null) {
                                scrollView.reinitialize();
                            }
                        }
                        // The panel docks on every other page; entering Home always closes it.
                        if (sidebar != null) {
                            sidebar.setPlayerVisible(false, fromKey != null);
                            sidebar.hide(fromKey != null);
                        }
                    }
                }

                @Override
                public void onBeforeSwap(@Nullable String fromKey, @NonNull String toKey,
                                         @NonNull RouterContainer.TransitionType type) {
                    if (!"Home".equals(toKey)) {
                        HomeView homeView = HomeView.getInstance();
                        if (homeView != null) {
                            StaggeredLyricScrollView scrollView = homeView.getStaggeredLyricScrollView();
                            if (scrollView != null) {
                                scrollView.suspendLyricFollowingAndHide();
                            }
                        }
                    }
                    syncSidebarBeforeSwap();
                }
            });

            playbackStateRegister = playingInfo.addPlaybackStateListener(playbackStateListener);
            applySnapshot(playingInfo.snapshot(), false);
            updateSidebarForPage();
            updateNavigatorBackground(false);

            // Added last so the volume flyout draws above every page and the docked sidebar.
            VolumeUiController.getInstance().attachLayer(base);
            updateUi = indi.mopelotus.musichud.client.update.ClientUpdateUi.attach(base);
            return root;
        } catch (Exception e) {
            onDestroyView();
            throw e;
        }
    }

    /**
     * Current page key; a null router or an unterminated initial navigation counts as Home.
     */
    private boolean isHomePage() {
        if (routerContainer == null) {
            return true;
        }
        String pageKey = routerContainer.getEffectivePageKey();
        return pageKey == null || PAGE_HOME.equals(pageKey);
    }

    /**
     * Applies the sidebar state for the current page: Home floats it (library only, visibility is
     * user controlled), every other page docks it and always shows it.
     */
    private void updateSidebarForPage() {
        if (sidebar == null) {
            return;
        }
        VolumeUiController.getInstance().dismiss();
        if (isHomePage()) {
            setContentLeftPadding(0);
            sidebar.setMode(SidebarView.Mode.LIBRARY);
            sidebar.setPlayerVisible(false, false);
        } else {
            setContentLeftPadding(sidebar.getDockedWidth());
            sidebar.setPlayerVisible(true, false);
            sidebar.setMode(otherPageMode);
            sidebar.show(false);
        }
        refreshSidebarStatus();
    }

    /**
     * Frame-aligned variant for the router's swap hook: the incoming page must be laid out at its
     * final size, so a hide is applied immediately instead of sliding out into a reflow.
     */
    private void syncSidebarBeforeSwap() {
        if (sidebar == null) {
            return;
        }
        VolumeUiController.getInstance().dismiss();
        if (isHomePage()) {
            setContentLeftPadding(0);
            sidebar.setMode(SidebarView.Mode.LIBRARY, true);
            sidebar.setPlayerVisible(false, true);
            sidebar.hide(false);
        } else {
            setContentLeftPadding(sidebar.getDockedWidth());
            sidebar.setMode(otherPageMode, true);
            sidebar.setPlayerVisible(true, true);
            sidebar.show(true);
        }
        sidebar.updateLyricsVisibility();
    }

    private void setContentLeftPadding(int left) {
        if (contentRow != null && contentRow.getPaddingLeft() != left) {
            contentRow.setPadding(left, 0, contentRow.getPaddingRight(), 0);
        }
    }

    /**
     * Home hides the navigator panel so its icons float over the content; other pages always show it.
     */
    private void updateNavigatorBackground(boolean animate) {
        if (navigatorWrapper == null) {
            return;
        }
        cancelNavigatorBackgroundAnimator();
        float target = isHomePage() ? 0f : 1f;
        float current = getNavigatorBackgroundAlpha();
        if (!animate || Math.abs(current - target) < 0.001f) {
            setNavigatorBackgroundAlpha(target);
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(current, target);
        animator.setDuration(NAVIGATOR_BACKGROUND_ANIMATION_DURATION);
        animator.setInterpolator(Easing.EASE_IN_OUT_CUBIC);
        animator.addUpdateListener(a -> setNavigatorBackgroundAlpha((Float) a.getAnimatedValue()));
        navigatorBackgroundAnimator = animator;
        animator.start();
    }

    private void cancelNavigatorBackgroundAnimator() {
        if (navigatorBackgroundAnimator != null) {
            navigatorBackgroundAnimator.cancel();
            navigatorBackgroundAnimator = null;
        }
    }

    private float getNavigatorBackgroundAlpha() {
        Drawable background = navigatorWrapper != null ? navigatorWrapper.getBackground() : null;
        return background != null ? background.getAlpha() : 1f;
    }

    private void setNavigatorBackgroundAlpha(float alpha) {
        Drawable background = navigatorWrapper != null ? navigatorWrapper.getBackground() : null;
        if (background != null) {
            background.setAlpha(alpha);
        }
    }

    /**
     * Toggles the sidebar: open/close on Home, player/library content elsewhere.
     */
    private void toggleSidebar() {
        if (sidebar == null) {
            return;
        }
        VolumeUiController.getInstance().dismiss();
        if (isHomePage()) {
            // Home never shows the player page, even if the mode switch raced the page transition.
            sidebar.setMode(SidebarView.Mode.LIBRARY, true);
            sidebar.setPlayerVisible(false, false);
            if (sidebar.isVisible()) {
                sidebar.hide(true);
            } else {
                sidebar.show(true);
            }
        } else {
            otherPageMode = sidebar.getMode() == SidebarView.Mode.PLAYER
                    ? SidebarView.Mode.LIBRARY : SidebarView.Mode.PLAYER;
            sidebar.setMode(otherPageMode, true);
        }
        refreshSidebarStatus();
    }

    private void refreshSidebarStatus() {
        if (sidebarButton == null) {
            return;
        }
        sidebarButton.setVisibility(View.VISIBLE);
        String icon;
        String tooltip;
        if (isHomePage()) {
            icon = ICON_LIBRARY;
            boolean open = sidebar != null && sidebar.isVisible();
            tooltip = I18n.get(MusicHud.MOD_ID + (open
                    ? ".text.sidebar.closeLibrary" : ".text.sidebar.openLibrary"));
        } else if (sidebar != null && sidebar.getMode() == SidebarView.Mode.PLAYER) {
            icon = ICON_TURNTABLE;
            tooltip = I18n.get(MusicHud.MOD_ID + ".text.sidebar.switchToLibrary");
        } else {
            icon = ICON_LIBRARY;
            tooltip = I18n.get(MusicHud.MOD_ID + ".text.sidebar.switchToPlayer");
        }
        Tooltip.attach(sidebarButton, tooltip);
        SpannableString string = new SpannableString(" ");
        Image imageFromResource = ImageUtils.getImageFromResource(icon);
        if (imageFromResource != null) {
            string.setSpan(ImageUtils.getIconSpan(imageFromResource), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sidebarButton.setText(string);
    }

    private void refreshServerConnectStatus() {
        if (Minecraft.getInstance().player != null && clientConfig.getEnable()) {
            connectLayout.setVisibility(View.VISIBLE);
            boolean singlePlayer = Minecraft.getInstance().getCurrentServer() == null;
            String buttonText = "";
            String icon = "";
            switch (MusicHud.getConnectStatus()) {
                case CONNECTED -> {
                    icon = "/assets/musichud_tuneweave/textures/gui/icons/link.png";
                    if (singlePlayer) {
                        buttonText = I18n.get(MusicHud.MOD_ID + ".text.connected.integrated");
                        switchServerConnectButton.setEnabled(false);
                        Tooltip.attach(switchServerConnectButton, buttonText);
                    } else {
                        buttonText = I18n.get(MusicHud.MOD_ID + ".text.connected");
                        switchServerConnectButton.setEnabled(true);
                        Tooltip.attach(switchServerConnectButton, buttonText + "\n" + I18n.get(MusicHud.MOD_ID + ".button.disconnect"));
                    }
                }
                case NOT_CONNECTED -> {
                    icon = "/assets/musichud_tuneweave/textures/gui/icons/unlink.png";
                    if (clientConfig.getEnableIsolatedMode()) {
                        buttonText = I18n.get(MusicHud.MOD_ID + ".text.notConnected.isolated");
                    } else {
                        buttonText = I18n.get(MusicHud.MOD_ID + ".text.notConnected");
                    }
                    switchServerConnectButton.setEnabled(true);
                    Tooltip.attach(switchServerConnectButton, buttonText + "\n" + I18n.get(MusicHud.MOD_ID + ".button.connect"));
                }
                case INCOMPATIBLE -> {
                    icon = "/assets/musichud_tuneweave/textures/gui/icons/unlink.png";
                    buttonText = I18n.get(indi.mopelotus.musichud.client.services.ConnectionHandshake
                            .incompatibleMessageKey(connectionManager.getMode()));
                    switchServerConnectButton.setEnabled(false);
                    Tooltip.attach(switchServerConnectButton, buttonText);
                }
            }
            SpannableString string = new SpannableString(" ");
            Image imageFromResource = ImageUtils.getImageFromResource(icon);
            if (imageFromResource != null) {
                string.setSpan(ImageUtils.getIconSpan(imageFromResource), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            switchServerConnectButton.setText(string);
        } else {
            connectLayout.setVisibility(View.GONE);
        }
    }

    @Override
    public void onDestroyView() {
        visible = false;
        if (updateUi != null) { updateUi.close(); updateUi = null; }
        if (playbackStateRegister != null) { playbackStateRegister.unregister(); playbackStateRegister = null; }
        if (loginStateRegister != null) { loginStateRegister.unregister(); loginStateRegister = null; }
        if (instance == this) {
            instance = null;
            VolumeUiController.getInstance().detachLayer();
        }
        super.onDestroyView();
        cancelNavigatorBackgroundAnimator();
        navigatorWrapper = null;
        connectLayout = null;
        switchServerConnectButton = null;
        sidebarButton = null;
        sidebar = null;
        contentRow = null;
        if (routerContainer != null) routerContainer.clearAllPageCache();
        routerContainer = null;
        reset();
    }
}
