package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.LoginService.RestoreState;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class AccountBaseView extends LinearLayout {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    @Getter
    static volatile AccountBaseView instance;
    private AccountView accountView;

    public AccountBaseView(Context context) {
        super(context);
        try {
            instance = this;
            var baseParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
            setLayoutParams(baseParams);
            setOrientation(LinearLayout.HORIZONTAL);

            addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    instance = AccountBaseView.this;
                }
                @Override public void onViewDetachedFromWindow(View v) {
                    if (instance == AccountBaseView.this) instance = null;
                }
            });
            refresh();
        } catch (Exception e) {
            instance = null;
            throw e;
        }
    }

    /** A different account store invalidates the current login form even when both stores are empty. */
    public void refreshAfterAccountSwitch() {
        if (instance != this) return;
        accountView = null;
        refresh();
    }

    public void refresh() {
        refreshFromSession(false);
    }

    public void refreshFromSession(boolean finishAccountFlow) {
        Context context = getContext();
        boolean enabled = clientConfig.getEnable();

        boolean available = enabled && (MusicHud.getConnectStatus() == MusicHud.ConnectStatus.CONNECTED
                || clientConfig.getEnableIsolatedMode());
        if (available && accountView != null) {
            accountView.refreshFromSession(finishAccountFlow);
            return;
        }
        accountView = null;
        removeAllViews();

        var surface = new FrameLayout(context);
        addView(surface, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        var scrollView = new ClampingScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scrollView.setFillViewport(true);
        surface.addView(scrollView, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        if (!available) {
            LinearLayout view = new LinearLayout(context);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER);
            scrollView.addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            view.addView(Theme.getNotificationTextView(context, enabled));
        } else {
            setGravity(Gravity.CENTER_HORIZONTAL);
            // Keep platform navigation reachable over long libraries and login challenges.
            // Paint it last, so the glass samples the scrolling content beneath the selector.
            var header = new FrameLayout(context);
            var headerParams = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            headerParams.topMargin = dp(12);
            surface.addView(header, headerParams);
            scrollView.setClipToPadding(false);
            scrollView.setPadding(0, dp(68), 0, dp(12));
            header.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int inset = b + dp(12);
                if (scrollView.getPaddingTop() != inset) scrollView.setPadding(0, inset, 0, dp(12));
            });
            // The local Uni library belongs to the same navigation bar even on a fresh install.
            accountView = new AccountView(context, header);
            scrollView.addView(accountView,
                    new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
    }

    // Beta 1 restore controls live below the persistent platform and Uni navigation.
    static void buildLoadingView(LinearLayout view, boolean failed, Runnable retry, Runnable logout, Runnable switchAccount) {
        Context context = view.getContext();
        view.setGravity(Gravity.CENTER);

        var loadingRing = new ProgressBar(context);
        loadingRing.setIndeterminate(true);
        loadingRing.setVisibility(failed ? GONE : VISIBLE);
        view.addView(loadingRing, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        var loadingErrorText = new TextView(context);
        loadingErrorText.setText(I18n.get(MusicHud.MOD_ID + ".error.getAccountInfo"));
        loadingErrorText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        loadingErrorText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        loadingErrorText.setVisibility(failed ? VISIBLE : GONE);
        LayoutParams textParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        textParams.setMargins(0, 0, 0, view.dp(16));
        view.addView(loadingErrorText, textParams);

        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        view.addView(buttons);
        buttons.setLayoutTransition(StagedLayoutTransition.standard());

        view.addView(new View(context), new LayoutParams(MATCH_PARENT, view.dp(32)));

        InsetBackgroundFactory background = InsetBackgroundFactory.builder()
                .inset(view.dp(1)).cornerRadius(view.dp(4))
                .padding(new InsetBackgroundFactory.Padding(view.dp(16), view.dp(8), view.dp(16), view.dp(8))).build();

        var retryButton = new Button(context);
        retryButton.setText(I18n.get(MusicHud.MOD_ID + ".button.retry"));
        retryButton.setTextColor(Theme.NORMAL_TEXT_COLOR);
        retryButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        background.applyBackgroundTo(retryButton);
        retryButton.setOnClickListener(v -> retry.run());
        retryButton.setVisibility(failed ? VISIBLE : GONE);
        buttons.addView(retryButton, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        var logoutButton = new Button(context);
        logoutButton.setText(I18n.get(MusicHud.MOD_ID + ".button.logout"));
        logoutButton.setTextColor(Theme.NORMAL_TEXT_COLOR);
        logoutButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        background.applyBackgroundTo(logoutButton);
        logoutButton.setOnClickListener(v -> logout.run());
        logoutButton.setVisibility(failed ? VISIBLE : GONE);
        buttons.addView(logoutButton, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        var accounts = new Button(context);
        accounts.setText(I18n.get(MusicHud.MOD_ID + ".button.switchAccount"));
        accounts.setTextColor(Theme.NORMAL_TEXT_COLOR);
        accounts.setTextSize(Theme.TEXT_SIZE_NORMAL);
        background.applyBackgroundTo(accounts);
        accounts.setOnClickListener(v -> switchAccount.run());
        buttons.addView(accounts, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
    }

    enum Status {
        UNI, UNLOGGED, LOADING, FAILED, LOGGED;

        static Status resolve(boolean showingUni, boolean hasCredential, RestoreState state) {
            if (showingUni) return UNI;
            if (!hasCredential) return UNLOGGED;
            return switch (state) {
                case LOADING, LOGGING_OUT -> LOADING;
                case FAILED -> FAILED;
                case IDLE -> LOGGED;
            };
        }
    }
}
