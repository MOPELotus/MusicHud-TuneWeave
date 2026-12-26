package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.util.ColorStateList;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import icyllis.modernui.widget.LinearLayout;
import java.util.List;
import java.util.ArrayList;
import icyllis.modernui.widget.ProgressBar;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.music.UserCategoryPlaylists;
import indi.mopelotus.musichud.client.services.LoginService;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveSession;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView.Status;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.client.ui.components.ArtistCard;
import indi.mopelotus.musichud.client.ui.components.FlexWrapLayout;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionCard;
import indi.mopelotus.musichud.client.ui.components.PlatformSelector;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.pages.CloudView;
import indi.mopelotus.musichud.client.ui.pages.PodcastRadioView;
import indi.mopelotus.musichud.client.ui.pages.PlaylistDirectoryUpdates;
import indi.mopelotus.musichud.client.ui.pages.UniPlaylistView;
import indi.mopelotus.musichud.client.ui.components.UrlImageView;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.interfaces.IClientLoginService;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import lombok.Getter;
import net.minecraft.client.resources.language.I18n;

import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud Beta 1 AccountView (LGPL-3.0), with capability-scoped TuneWeave data. */
public class AccountView extends LinearLayout {
    @Getter
    private static AccountView instance;
    private final IClientLoginService clientLoginService = LoginService.getInstance();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private boolean showingUniPlaylists;
    private boolean choosingAccount;
    private boolean addingAccount;
    private final CallbackGeneration callbacks = new CallbackGeneration();
    private final CallbackGeneration playlistCallbacks = new CallbackGeneration();
    private final CallbackGeneration albumCallbacks = new CallbackGeneration();
    private final CallbackGeneration artistCallbacks = new CallbackGeneration();
    private FlexWrapLayout myPlaylistCards;
    private FlexWrapLayout mySubscribedPlaylistCards;
    private FlexWrapLayout albumCards;
    private FlexWrapLayout artistCards;
    private final java.util.Map<ElementKey, View> elementMap = new java.util.HashMap<>();
    private final java.util.Set<FlexWrapLayout> pendingReveal = new java.util.HashSet<>();
    private record ElementKey(FlexWrapLayout grid, long id) {}
    private LinearLayout myPlaylistsContent;
    private LinearLayout mySubscribedPlaylistsContent;
    private LinearLayout mySubscribedAlbumsContent;
    private LinearLayout mySubscribedArtistsContent;
    private Unregister playlistChanges;
    private PlaylistDirectoryUpdates directory;
    private Unregister playlistAddRegister;
    private Unregister playlistRemoveRegister;
    private Unregister albumAddRegister;
    private Unregister albumRemoveRegister;
    private Unregister artistAddRegister;
    private Unregister artistRemoveRegister;
    private final FrameLayout platformHeader;
    private TuneWeavePlatform loginFormPlatform;
    private Object accountGeneration;

    AccountView(Context context, FrameLayout platformHeader) {
        super(context);
        this.platformHeader = platformHeader;
        setOrientation(LinearLayout.VERTICAL);
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                instance = AccountView.this;
                refresh(false);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                callbacks.next();
                unregisterCollectionListeners();
                if (instance == AccountView.this) instance = null;
            }
        });
    }

    private Button buildCard(Context context, InsetBackgroundFactory background, ViewGroup target,
                           String key, String icon, View.OnClickListener onClick) {
        Button button = new Button(context);
        SpannableString label = new SpannableString("  " + I18n.get(MusicHud.MOD_ID + key));
        Image image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + icon);
        if (image != null) label.setSpan(ImageUtils.getIconSpan(image), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(label);
        background.applyBackgroundTo(button);
        if (onClick != null) button.setOnClickListener(onClick);
        button.setTextSize(Theme.TEXT_SIZE_LARGE);
        target.addView(button, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return button;
    }

    private void unregisterCollectionListeners() {
        if (directory != null) {
            directory.detach();
            playlistChanges.unregister();
            directory = null;
            playlistChanges = null;
        }
        playlistCallbacks.next();
        albumCallbacks.next();
        artistCallbacks.next();
        if (playlistAddRegister != null) {
            playlistAddRegister.unregister();
            playlistAddRegister = null;
        }
        if (playlistRemoveRegister != null) {
            playlistRemoveRegister.unregister();
            playlistRemoveRegister = null;
        }
        if (albumAddRegister != null) {
            albumAddRegister.unregister();
            albumAddRegister = null;
        }
        if (albumRemoveRegister != null) {
            albumRemoveRegister.unregister();
            albumRemoveRegister = null;
        }
        if (artistAddRegister != null) {
            artistAddRegister.unregister();
            artistAddRegister = null;
        }
        if (artistRemoveRegister != null) {
            artistRemoveRegister.unregister();
            artistRemoveRegister = null;
        }
    }

    void refreshFromSession(boolean finishFlow) {
        if (finishFlow) finishAccountFlow();
        if (!isAttachedToWindow()) return;
        if (showingUniPlaylists) {
            // Uni's tasks are scoped to the collection cache, even for a local list.
            if (accountGeneration != MusicEntityCache.captureGeneration()) refresh(false);
            return;
        }
        if (choosingAccount || addingAccount) return;
        // Connection changes must not discard an SMS challenge or password form.
        if (loginFormPlatform == tuneWeave.defaultPlatform() && !tuneWeave.hasCredential(loginFormPlatform)) return;
        refresh(false);
    }

    public void refresh(boolean ignoreCache) {
        long generation = callbacks.next();
        accountGeneration = MusicEntityCache.captureGeneration();
        loginFormPlatform = null;
        elementMap.clear();
        pendingReveal.clear();
        unregisterCollectionListeners();
        removeAllViews();
        var login = LoginService.getInstance();
        boolean guest = !login.hasAnyTuneWeaveLogin() && !login.hasAnySavedAccounts();
        setGravity(guest && !showingUniPlaylists ? Gravity.CENTER : Gravity.TOP);
        Context context = getContext();

        // A delayed refresh must never restore the platform of an earlier account store.
        TuneWeavePlatform selectedPlatform = tuneWeave.defaultPlatform();
        PlatformSelector platformSelector = new PlatformSelector(context, TuneWeavePlatform.values());
        platformSelector.setSelectedPlatform(selectedPlatform);
        platformSelector.setOnPlatformSelectedListener(platform -> {
            if (!callbacks.isCurrent(generation)) return;
            showingUniPlaylists = false;
            finishAccountFlow();
            login.switchTuneWeavePlatform(platform);
            refresh(false);
        });
        Image uniIcon = ImageUtils.getImageFromResource(
                "/assets/musichud_tuneweave/textures/gui/icons/list_music.png");
        platformSelector.addAuxiliarySegment(uniIcon,
                I18n.get(MusicHud.MOD_ID + ".text.page.uniPlaylists"), showingUniPlaylists, () -> {
                    if (!callbacks.isCurrent(generation) || showingUniPlaylists) return;
                    showingUniPlaylists = true;
                    refresh(false);
                });
        platformHeader.removeAllViews();
        platformHeader.addView(AccountChrome.platformRail(platformSelector),
                new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        Status status = Status.resolve(showingUniPlaylists, tuneWeave.hasCredential(selectedPlatform),
                login.restoreState(selectedPlatform));
        if (status == Status.UNI) {
            addView(new UniPlaylistView(context), new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            return;
        }
        if (choosingAccount) {
            buildAccountPicker(context, selectedPlatform, generation);
            return;
        }
        if (addingAccount || status == Status.UNLOGGED) {
            if (!guest && (!tuneWeave.savedAccounts(selectedPlatform).isEmpty() || addingAccount)) {
                Button accounts = new Button(context);
                accounts.setText(I18n.get(MusicHud.MOD_ID + ".button.switchAccount"));
                AccountChrome.styleButton(accounts, false);
                accounts.setOnClickListener(v -> {
                    if (!callbacks.isCurrent(generation)) return;
                    tuneWeave.cancelLogins();
                    addingAccount = false;
                    choosingAccount = true;
                    refresh(false);
                });
                addView(accounts, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            }
            loginFormPlatform = selectedPlatform;
            LoginView loginView = new LoginView(context, false);
            LayoutParams loginParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            loginParams.gravity = Gravity.CENTER_HORIZONTAL;
            if (guest) loginParams.setMargins(0, dp(16), 0, dp(16));
            addView(loginView, loginParams);
            return;
        }

        // A cold account page can open before the connection handshake restores the profile.
        TuneWeaveSession sessionProfile = tuneWeave.cachedSession(selectedPlatform);
        if (status == Status.LOGGED && sessionProfile == null) {
            login.restoreSession();
            // Completion will refresh this view, even if the worker has already returned.
            status = Status.LOADING;
        }
        // Keep platform and Uni navigation usable during restoration. Do not start
        // membership or library requests until the selected session has been verified.
        if (status == Status.LOADING || status == Status.FAILED) {
            AccountBaseView.buildLoadingView(this, status == Status.FAILED,
                    () -> { if (callbacks.isCurrent(generation)) login.restoreSession(); },
                    () -> { if (callbacks.isCurrent(generation)) login.logout(); },
                    () -> {
                        if (!callbacks.isCurrent(generation)) return;
                        choosingAccount = true;
                        refresh(false);
                    });
            return;
        }
        String avatarUrl = sessionProfile != null && sessionProfile.avatarUrl() != null
                && !sessionProfile.avatarUrl().isBlank()
                ? sessionProfile.avatarUrl() : MusicHud.ICON_BASE64;
        String displayName = sessionProfile != null && sessionProfile.nickname() != null
                && !sessionProfile.nickname().isBlank()
                ? sessionProfile.nickname()
                : I18n.get(MusicHud.MOD_ID + ".platform." + selectedPlatform.apiName());
        String displayId = sessionProfile != null && sessionProfile.userId() != null
                && !sessionProfile.userId().isBlank()
                ? sessionProfile.userId() : "";
        LinearLayout topPanel = new LinearLayout(context);
        topPanel.setOrientation(LinearLayout.HORIZONTAL);
        topPanel.setGravity(Gravity.LEFT);

        UrlImageView avatar = new UrlImageView(context);
        avatar.setCircular(true);
        LayoutParams layoutParams = new LayoutParams(dp(80), dp(80));
        avatar.setLayoutParams(layoutParams);
        topPanel.addView(avatar);
        avatar.loadUrl(avatarUrl == null || avatarUrl.isBlank() ? MusicHud.ICON_BASE64 : avatarUrl);

        LayoutParams infoLp1 = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        infoLp1.setMargins(dp(8), 0, 0, 0);
        LinearLayout topBarContent = new LinearLayout(context);
        topBarContent.setOrientation(VERTICAL);
        topBarContent.setGravity(Gravity.CENTER_VERTICAL);
        topPanel.addView(topBarContent, infoLp1);

        LinearLayout topBarLine1 = new LinearLayout(context);
        topBarLine1.setGravity(Gravity.CENTER_VERTICAL);
        topBarLine1.setOrientation(HORIZONTAL);
        LayoutParams topBarLine1Params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        topBarLine1Params.setMargins(dp(8), 0, 0, 0);
        topBarContent.addView(topBarLine1, topBarLine1Params);

        LinearLayout userInfo = new LinearLayout(context);
        userInfo.setGravity(Gravity.LEFT);
        userInfo.setOrientation(VERTICAL);
        LayoutParams userInfoParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        userInfoParams.setMargins(0, 0, dp(16), 0);
        topBarLine1.addView(userInfo, userInfoParams);

        LayoutParams nameLayoutParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        nameLayoutParams.setMargins(0, 0, 0, dp(2));
        TextView nickName = new TextView(context);
        nickName.setSingleLine(true);
        nickName.setTextStyle(TextPaint.BOLD);
        nickName.setTextSize(Theme.TEXT_SIZE_LARGER);
        nickName.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        nickName.setText(displayName);
        userInfo.addView(nickName, nameLayoutParams);

        LinearLayout line2 = new LinearLayout(context);
        line2.setOrientation(HORIZONTAL);
        userInfo.addView(line2, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout membership = new LinearLayout(context);
        membership.setGravity(Gravity.CENTER_VERTICAL);
        membership.setVisibility(GONE);
        LayoutParams membershipParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        membershipParams.setMargins(0, 0, dp(8), 0);
        line2.addView(membership, membershipParams);

        LayoutParams idLayoutParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        TextView id = new TextView(context);
        id.setSingleLine(true);
        id.setTextSize(Theme.TEXT_SIZE_NORMAL);
        id.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        String platformName = I18n.get(MusicHud.MOD_ID + ".platform." + selectedPlatform.apiName());
        id.setText(displayId.isBlank() ? platformName : platformName + " · " + displayId);
        id.setEllipsize(TextUtils.TruncateAt.END);
        id.setVisibility(displayId.isBlank() && displayName.equals(platformName) ? GONE : VISIBLE);
        line2.addView(id, idLayoutParams);
        TuneWeavePlatform membershipPlatform = selectedPlatform;
        try {
            CompletableFuture.supplyAsync(tuneWeave.prepareAccountRequest(membershipPlatform,
                    () -> tuneWeave.loadMembership(membershipPlatform)), MusicHud.EXECUTOR).thenAccept(value -> post(generation, () -> {
                if (value.level() == null && value.active() == null && value.iconUrl().isBlank()) return;
                if (!value.iconUrl().isBlank()) {
                    UrlImageView icon = new UrlImageView(context);
                    icon.setAspectRatio(0);
                    icon.setSquareCrop(false);
                    icon.setCornerRadius(0);
                    membership.addView(icon, new LayoutParams(dp(48), dp(20)));
                    icon.loadUrl(value.iconUrl());
                }
                TextView badge = new TextView(context);
                badge.setSingleLine(true);
                badge.setTextSize(Theme.TEXT_SIZE_NORMAL);
                badge.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                String label = value.level() == null ? "" : I18n.get(MusicHud.MOD_ID + ".text.membershipLevel", value.level());
                if (value.active() != null) label += (label.isBlank() ? "" : " · ")
                        + I18n.get(MusicHud.MOD_ID + (value.active() ? ".text.membershipActive" : ".text.membershipInactive"));
                badge.setText(label);
                membership.addView(badge, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                membership.setVisibility(VISIBLE);
            })).exceptionally(error -> null);
        } catch (RuntimeException unavailable) { /* Optional metadata must not block account collections. */ }


        LayoutParams topPanelLayoutParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        topPanelLayoutParams.setMargins(0, dp(32), 0, dp(32));
        addView(topPanel, topPanelLayoutParams);

        InsetBackgroundFactory cardBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES).inset(dp(1)).cornerRadius(dp(4))
                .padding(new InsetBackgroundFactory.Padding(dp(8), dp(6), dp(8), dp(6))).build();
        LinearLayout primaryButtons = new LinearLayout(context);
        primaryButtons.setOrientation(HORIZONTAL);
        primaryButtons.setGravity(Gravity.CENTER_VERTICAL);
        topBarContent.addView(primaryButtons);
        Button historyButton = buildCard(context, cardBackground, primaryButtons, ".button.history", "rotate_ccw_clock.png", null);
        if (selectedPlatform == TuneWeavePlatform.NETEASE) {
            buildCard(context, cardBackground, primaryButtons, ".button.cloud", "cloud.png", view -> {
                var router = RouterContainer.getInstance();
                if (router != null) router.pushNavigate(new CloudView(context));
            });
        }
        InsetBackgroundFactory iconBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES).inset(dp(1)).cornerRadius(dp(4))
                .padding(new InsetBackgroundFactory.Padding(dp(6), dp(6), dp(6), dp(6))).build();
        buildHeaderIcon(context, iconBackground, primaryButtons, "rotate_cw.png", ".button.refresh", () -> refresh(true));
        buildHeaderIcon(context, iconBackground, primaryButtons, "log_out.png", ".button.logout", () -> {
            if (callbacks.isCurrent(generation) && accountGeneration == MusicEntityCache.captureGeneration()
                    && tuneWeave.defaultPlatform() == selectedPlatform) clientLoginService.logout();
        });

        // Fork-only actions extend the upstream header instead of replacing its common toolbar.
        FlexWrapLayout buttons = new FlexWrapLayout(context);
        buttons.setAnimationsEnabled(false);
        buttons.setLineGravity(Gravity.CENTER_VERTICAL);
        topBarContent.addView(buttons, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        buildCard(context, cardBackground, buttons, ".button.switchAccount", "square_user_round.png", view -> {
            if (!callbacks.isCurrent(generation)) return;
            choosingAccount = true;
            refresh(false);
        });
        if (selectedPlatform == TuneWeavePlatform.NETEASE) {
            buildCard(context, cardBackground, buttons, ".text.daily.title", "audio_waveform.png", view -> {
                if (!callbacks.isCurrent(generation) || tuneWeave.defaultPlatform() != TuneWeavePlatform.NETEASE) return;
                var router = RouterContainer.getInstance();
                if (router != null) router.pushNavigate(new DailyRecommendationsView(context));
            });
            buildCard(context, cardBackground, buttons, ".button.programs", "radio.png", view ->
                    RouterContainer.getInstance().pushNavigate(new PodcastRadioView(context)));
        }
        Button managerButton = buildCard(context, cardBackground, buttons, ".button.managePlaylists", "list_music.png", view ->
                RouterContainer.getInstance().pushNavigate(new PlatformPlaylistManagerView(context)));
        historyButton.setVisibility(GONE);
        managerButton.setVisibility(GONE);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setLayoutParams(new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addView(content);

        {
            myPlaylistsContent = new LinearLayout(context);
            myPlaylistsContent.setOrientation(VERTICAL);
            myPlaylistsContent.setVisibility(GONE);
            LayoutParams myPlaylistsContentParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            myPlaylistsContentParams.setMargins(0, 0, 0, dp(32));
            content.addView(myPlaylistsContent, myPlaylistsContentParams);

            TextView myPlaylistsText = new TextView(context);
            myPlaylistsText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            myPlaylistsText.setTextSize(Theme.TEXT_SIZE_LARGE);
            myPlaylistsText.setTextStyle(TextPaint.BOLD);
            myPlaylistsText.setText(I18n.get(MusicHud.MOD_ID + (tuneWeave.defaultPlatform() == TuneWeavePlatform.BILIBILI ? ".text.myBilibiliCollections" : ".text.myPlaylists")));
            LayoutParams titleParam = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            titleParam.setMargins(0, 0, 0, dp(16));
            myPlaylistsContent.addView(myPlaylistsText, titleParam);

            myPlaylistCards = new FlexWrapLayout(context);
            myPlaylistsContent.addView(myPlaylistCards, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        {
            mySubscribedPlaylistsContent = new LinearLayout(context);
            mySubscribedPlaylistsContent.setOrientation(VERTICAL);
            mySubscribedPlaylistsContent.setVisibility(GONE);
            LayoutParams mySubscribedPlaylistsContentParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            mySubscribedPlaylistsContentParams.setMargins(0, 0, 0, dp(32));
            content.addView(mySubscribedPlaylistsContent, mySubscribedPlaylistsContentParams);

            TextView subscribedPlaylistsText = new TextView(context);
            subscribedPlaylistsText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            subscribedPlaylistsText.setTextSize(Theme.TEXT_SIZE_LARGE);
            subscribedPlaylistsText.setTextStyle(TextPaint.BOLD);
            subscribedPlaylistsText.setText(I18n.get(MusicHud.MOD_ID + (tuneWeave.defaultPlatform() == TuneWeavePlatform.BILIBILI ? ".text.myCollectedBilibiliCollections" : ".text.mySubscribedPlaylists")));
            LayoutParams titleParam = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            titleParam.setMargins(0, 0, 0, dp(16));
            mySubscribedPlaylistsContent.addView(subscribedPlaylistsText, titleParam);

            mySubscribedPlaylistCards = new FlexWrapLayout(context);
            mySubscribedPlaylistsContent.addView(mySubscribedPlaylistCards, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        {
            mySubscribedAlbumsContent = new LinearLayout(context);
            mySubscribedAlbumsContent.setOrientation(VERTICAL);
            mySubscribedAlbumsContent.setVisibility(GONE);
            LayoutParams mySubscribedAlbumsContentParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            mySubscribedAlbumsContentParams.setMargins(0, 0, 0, dp(32));
            content.addView(mySubscribedAlbumsContent, mySubscribedAlbumsContentParams);

            TextView subscribedAlbumsText = new TextView(context);
            subscribedAlbumsText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            subscribedAlbumsText.setTextSize(Theme.TEXT_SIZE_LARGE);
            subscribedAlbumsText.setTextStyle(TextPaint.BOLD);
            subscribedAlbumsText.setText(I18n.get(MusicHud.MOD_ID + ".text.myAlbums"));
            LayoutParams titleParam = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            titleParam.setMargins(0, 0, 0, dp(16));
            mySubscribedAlbumsContent.addView(subscribedAlbumsText, titleParam);

            albumCards = new FlexWrapLayout(context);
            mySubscribedAlbumsContent.addView(albumCards, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        {
            mySubscribedArtistsContent = new LinearLayout(context);
            mySubscribedArtistsContent.setOrientation(VERTICAL);
            mySubscribedArtistsContent.setVisibility(GONE);
            LayoutParams mySubscribedArtistsContentParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            mySubscribedArtistsContentParams.setMargins(0, 0, 0, dp(32));
            content.addView(mySubscribedArtistsContent, mySubscribedArtistsContentParams);

            TextView artistText = new TextView(context);
            artistText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            artistText.setTextSize(Theme.TEXT_SIZE_LARGE);
            artistText.setTextStyle(TextPaint.BOLD);
            artistText.setText(I18n.get(MusicHud.MOD_ID + ".text.myArtists"));
            LayoutParams titleParam = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            titleParam.setMargins(0, 0, 0, dp(16));
            mySubscribedArtistsContent.addView(artistText, titleParam);

            artistCards = new FlexWrapLayout(context);
            mySubscribedArtistsContent.addView(artistCards, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        TuneWeavePlatform platform = selectedPlatform;
        this.<java.util.Set<String>>loadModule((refresh, partial) -> CompletableFuture.supplyAsync(
                tuneWeave.prepareViewRequest(() -> tuneWeave.capabilities(platform)), MusicHud.EXECUTOR), content, capabilities -> {
            var historyKinds = RecentHistoryView.supportedKinds(capabilities);
            historyButton.setVisibility(historyKinds.isEmpty() ? GONE : VISIBLE);
            historyButton.setOnClickListener(v -> {
                if (!callbacks.isCurrent(generation)) return;
                RouterContainer router = RouterContainer.getInstance();
                if (router != null) router.pushNavigate(new RecentHistoryView(context, platform, historyKinds));
            });
            managerButton.setVisibility(capabilities.contains("playlist_write") ? VISIBLE : GONE);
            for (var kind : indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePersonalLibrary.Kind.values()) {
                if (capabilities.contains(kind.capability))
                    buildCard(context, cardBackground, buttons, ".library." + kind.key(), switch (kind) {
                        case PURCHASED_TRACKS -> "audio_lines.png";
                        case DIGITAL_ALBUMS, PURCHASED_ALBUMS -> "disc_album.png";
                        case SUBMISSIONS -> "upload.png";
                    }, view -> {
                        if (!callbacks.isCurrent(generation)) return;
                        var router = RouterContainer.getInstance();
                        if (router != null) router.pushNavigate(new PersonalLibraryView(context, platform, kind));
                    });
            }
            MusicService musicService = MusicService.getInstance();
            if (AccountCapabilities.hasPlaylists(platform, capabilities)) {
                var updates = new PlaylistDirectoryUpdates(
                        () -> callbacks.isCurrent(generation) && accountGeneration == MusicEntityCache.captureGeneration()
                                && tuneWeave.defaultPlatform() == platform,
                        this::isShown, () -> refresh(false));
                directory = updates;
                playlistChanges = tuneWeave.onPlatformPlaylistsChanged(changed -> {
                    if (changed == platform) MuiModApi.postToUiThread(updates::changed);
                });
                this.<UserCategoryPlaylists>loadModule((refresh, partial) ->
                                musicService.loadAccountPlaylists(platform, refresh, partial), myPlaylistsContent,
                        category -> renderPlaylists(category, generation), generation, ignoreCache);
            }
            if (capabilities.contains("account_albums"))
                this.<ObservableSequencedSet<Album>>loadModule((refresh, partial) ->
                                musicService.loadAccountAlbums(platform, refresh, partial), mySubscribedAlbumsContent,
                        albums -> renderAlbums(albums, generation), generation, ignoreCache);
            if (capabilities.contains("account_following_artists"))
                this.<ObservableSequencedSet<Artist>>loadModule((refresh, partial) ->
                                musicService.loadAccountArtists(platform, refresh, partial), mySubscribedArtistsContent,
                        artists -> renderArtists(artists, generation), generation, ignoreCache);
        }, generation, ignoreCache);
    }

    private void buildHeaderIcon(Context context, InsetBackgroundFactory background, LinearLayout target,
                                 String iconName, String key, Runnable action) {
        ImageButton button = new ImageButton(context);
        background.applyBackgroundTo(button);
        Tooltip.attach(button, I18n.get(MusicHud.MOD_ID + key));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + iconName);
        if (image != null) button.setImageDrawable(new InsetDrawable(
                new ScaledImageDrawable(context.getResources(), image, dp(12), dp(16)), dp(3)));
        button.setOnClickListener(view -> action.run());
        target.addView(button, new LayoutParams(WRAP_CONTENT, MATCH_PARENT));
    }

    private void finishAccountFlow() {
        choosingAccount = false;
        addingAccount = false;
    }

    private void buildAccountPicker(Context context, TuneWeavePlatform platform, long generation) {
        LinearLayout panel = new LinearLayout(context) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(widthMeasureSpec), dp(640)),
                        MeasureSpec.EXACTLY), heightMeasureSpec);
            }
        };
        panel.setOrientation(VERTICAL);
        AccountChrome.panel(panel, 20);
        LayoutParams panelParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        panelParams.gravity = Gravity.CENTER_HORIZONTAL;
        addView(panel, panelParams);

        TextView title = new TextView(context);
        title.setText(I18n.get(MusicHud.MOD_ID + ".button.switchAccount"));
        title.setTextSize(Theme.TEXT_SIZE_LARGER);
        title.setTextStyle(TextPaint.BOLD);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        panel.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView platformName = new TextView(context);
        platformName.setText(I18n.get(MusicHud.MOD_ID + ".platform." + platform.apiName()));
        platformName.setTextSize(Theme.TEXT_SIZE_NORMAL);
        platformName.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        LayoutParams platformParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        platformParams.setMargins(0, dp(4), 0, dp(20));
        panel.addView(platformName, platformParams);

        var accounts = tuneWeave.savedAccounts(platform);
        if (accounts.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(I18n.get(MusicHud.MOD_ID + ".text.account.noSavedAccounts"));
            empty.setTextSize(Theme.TEXT_SIZE_NORMAL);
            empty.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            empty.setPadding(0, dp(16), 0, dp(24));
            panel.addView(empty, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        for (var account : accounts) {
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setMinimumHeight(dp(72));
            card.setFocusable(true);
            ColorStateList colors = new ColorStateList(new int[][]{
                    new int[]{icyllis.modernui.R.attr.state_pressed},
                    new int[]{icyllis.modernui.R.attr.state_hovered},
                    new int[]{icyllis.modernui.R.attr.state_focused}, StateSet.WILD_CARD},
                    new int[]{0x38E0BFB7, 0x28E0BFB7, 0x28E0BFB7, account.selected() ? 0x25E0BFB7 : 0x18FFFFFF});
            InsetBackgroundFactory.builder().cornerRadius(dp(12)).backgroundColor(colors)
                    .padding(new InsetBackgroundFactory.Padding(dp(12), dp(10), dp(12), dp(10))).build()
                    .applyBackgroundTo(card);

            FrameLayout avatarContainer = new FrameLayout(context);
            InsetBackgroundFactory.builder().cornerRadius(dp(28)).backgroundColor(ColorStateList.valueOf(0x20FFFFFF))
                    .build().applyBackgroundTo(avatarContainer);
            ImageView placeholder = new ImageView(context);
            placeholder.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Image icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/square_user_round.png");
            if (icon != null) placeholder.setImageDrawable(new ScaledImageDrawable(context.getResources(), icon, dp(24), dp(28)));
            avatarContainer.addView(placeholder, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            if (!account.avatarUrl().isBlank()) {
                UrlImageView avatar = new UrlImageView(context);
                avatar.setCircular(true);
                avatar.setTransitionDuration(0);
                avatarContainer.addView(avatar, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
                avatar.loadUrl(account.avatarUrl());
            }
            card.addView(avatarContainer, new LayoutParams(dp(56), dp(56)));

            LinearLayout info = new LinearLayout(context);
            info.setOrientation(VERTICAL);
            LayoutParams infoParams = new LayoutParams(0, WRAP_CONTENT, 1);
            infoParams.setMargins(dp(16), 0, dp(12), 0);
            card.addView(info, infoParams);
            TextView name = new TextView(context);
            name.setSingleLine(true);
            name.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
            name.setText(account.nickname().isBlank() ? (account.userId().isBlank()
                    ? I18n.get(MusicHud.MOD_ID + ".platform." + platform.apiName()) : account.userId()) : account.nickname());
            name.setTextSize(Theme.TEXT_SIZE_LARGE);
            name.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            info.addView(name, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView id = new TextView(context);
            id.setSingleLine(true);
            id.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
            id.setText(account.userId().isBlank() ? I18n.get(MusicHud.MOD_ID + ".platform." + platform.apiName())
                    : I18n.get(MusicHud.MOD_ID + ".platform." + platform.apiName()) + " · " + account.userId());
            id.setTextSize(Theme.TEXT_SIZE_NORMAL);
            id.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            LayoutParams idParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            idParams.setMargins(0, dp(6), 0, 0);
            info.addView(id, idParams);
            if (account.selected()) {
                TextView current = new TextView(context);
                current.setText(I18n.get(MusicHud.MOD_ID + ".text.account.current"));
                current.setTextSize(Theme.TEXT_SIZE_NORMAL);
                current.setTextColor(Theme.PRIMARY_COLOR);
                current.setGravity(Gravity.CENTER);
                InsetBackgroundFactory.builder().cornerRadius(dp(16)).backgroundColor(ColorStateList.valueOf(0x20E0BFB7))
                        .padding(new InsetBackgroundFactory.Padding(dp(12), dp(6), dp(12), dp(6))).build()
                        .applyBackgroundTo(current);
                card.addView(current, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            }
            card.setOnClickListener(v -> {
                if (!callbacks.isCurrent(generation)) return;
                try {
                    LoginService.getInstance().switchSavedAccount(platform, account.id());
                } catch (IllegalStateException | IllegalArgumentException unavailable) {
                    ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".config.credentials.failed"));
                    return;
                }
                finishAccountFlow();
                refresh(false);
            });
            LayoutParams cardParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, dp(12));
            panel.addView(card, cardParams);
        }
        FlexWrapLayout actions = new FlexWrapLayout(context);
        actions.setAnimationsEnabled(false);
        actions.setLineGravity(Gravity.CENTER_VERTICAL);
        LayoutParams actionsParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        actionsParams.setMargins(0, dp(8), 0, 0);
        panel.addView(actions, actionsParams);
        var background = InsetBackgroundFactory.builder().cornerRadius(dp(8)).backgroundColor(Theme.GHOST_BUTTON_STATES)
                .padding(new InsetBackgroundFactory.Padding(dp(12), dp(8), dp(12), dp(8))).build();
        Button addAccount = buildCard(context, background, actions, ".button.addAccount", "list_plus.png", v -> {
            if (!callbacks.isCurrent(generation)) return;
            tuneWeave.cancelLogins();
            choosingAccount = false;
            addingAccount = true;
            refresh(false);
        });
        AccountChrome.styleButton(addAccount, true);
        buildCard(context, background, actions, ".button.back", "arrow_left.png", v -> {
            if (!callbacks.isCurrent(generation)) return;
            finishAccountFlow();
            refresh(false);
        });
    }

    private void post(long generation, Runnable callback) {
        callbacks.post(MuiModApi::postToUiThread, generation, () -> {
            if (isAttachedToWindow() && accountGeneration == MusicEntityCache.captureGeneration()) callback.run();
        });
    }

    private Runnable coalescedPost(long generation, Runnable callback) {
        var pending = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (pending.compareAndSet(false, true)) post(generation, () -> {
                pending.set(false);
                callback.run();
            });
        };
    }

    private <T> void loadModule(java.util.function.BiFunction<Boolean, Consumer<T>, CompletableFuture<T>> request, LinearLayout section,
                                Consumer<T> render, long generation, boolean refresh) {
        section.setVisibility(VISIBLE);
        LinearLayout status = new LinearLayout(getContext());
        status.setOrientation(VERTICAL);
        section.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ProgressBar loading = new ProgressBar(getContext());
        loading.setIndeterminate(true);
        status.addView(loading, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        var latest = new java.util.concurrent.atomic.AtomicReference<T>();
        var completed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable publishPartial = coalescedPost(generation, () -> {
            if (!completed.get()) { render.accept(latest.get()); section.setVisibility(VISIBLE); }
        });
        CompletableFuture<T> future;
        try {
            future = request.apply(refresh, partial -> { latest.set(partial); publishPartial.run(); });
        } catch (RuntimeException error) {
            future = CompletableFuture.failedFuture(error);
        }
        future.whenComplete((value, error) -> {
            completed.set(true);
            post(generation, () -> {
                status.removeAllViews();
                if (error == null) {
                    section.removeView(status);
                    render.accept(value);
                } else {
                    section.setVisibility(VISIBLE);
                    TextView message = new TextView(getContext());
                    message.setText(I18n.get(MusicHud.MOD_ID + ".text.accountLoadError"));
                    message.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                    status.addView(message);
                    Button retry = new Button(getContext());
                    retry.setText(I18n.get(MusicHud.MOD_ID + ".button.retry"));
                    AccountChrome.styleButton(retry, true);
                    retry.setOnClickListener(view -> {
                        if (!callbacks.isCurrent(generation)) return;
                        section.removeView(status);
                        loadModule(request, section, render, generation, false);
                    });
                    status.addView(retry);
                }
            });
        });
    }

    private void renderPlaylists(UserCategoryPlaylists category, long generation) {
        long collectionGeneration = playlistCallbacks.next();
        if (playlistAddRegister != null) playlistAddRegister.unregister();
        if (playlistRemoveRegister != null) playlistRemoveRegister.unregister();
        List<Playlist> created = new ArrayList<>();
        Playlist liked = category.getLikeList();
        if (liked != null && liked != Playlist.EMPTY) created.add(liked);
        if (category.getCreatedPlaylist() != null) created.addAll(category.getCreatedPlaylist());
        syncCards(myPlaylistCards, created, item -> new MusicCollectionCard(getContext(), item,
                indi.mopelotus.musichud.beans.music.PusherInfo.EMPTY, dp(200)));
        myPlaylistCards.post(() -> revealCards(myPlaylistCards));
        myPlaylistsContent.setVisibility(created.isEmpty() ? GONE : VISIBLE);
        var subscribed = category.getSubscribedPlaylist();
        Runnable render = () -> {
            if (!playlistCallbacks.isCurrent(collectionGeneration)) return;
            syncCards(mySubscribedPlaylistCards, subscribed == null ? List.of() : List.copyOf(subscribed),
                    item -> new MusicCollectionCard(getContext(), item, indi.mopelotus.musichud.beans.music.PusherInfo.EMPTY, dp(200)));
            mySubscribedPlaylistCards.post(() -> revealCards(mySubscribedPlaylistCards));
            mySubscribedPlaylistsContent.setVisibility(subscribed == null || subscribed.isEmpty() ? GONE : VISIBLE);
        };
        render.run();
        if (subscribed != null) {
            Runnable update = coalescedPost(generation, render);
            playlistAddRegister = subscribed.registerOnAdd(item -> update.run());
            playlistRemoveRegister = subscribed.registerOnRemove(item -> update.run());
        }
    }

    private void renderAlbums(ObservableSequencedSet<Album> albums, long generation) {
        long collectionGeneration = albumCallbacks.next();
        if (albumAddRegister != null) albumAddRegister.unregister();
        if (albumRemoveRegister != null) albumRemoveRegister.unregister();
        Runnable render = () -> {
            if (!albumCallbacks.isCurrent(collectionGeneration)) return;
            syncCards(albumCards, List.copyOf(albums), item -> new MusicCollectionCard(getContext(), item,
                    indi.mopelotus.musichud.beans.music.PusherInfo.EMPTY, dp(200)));
            albumCards.post(() -> revealCards(albumCards));
            mySubscribedAlbumsContent.setVisibility(albums.isEmpty() ? GONE : VISIBLE);
        };
        render.run();
        Runnable update = coalescedPost(generation, render);
        albumAddRegister = albums.registerOnAdd(item -> update.run());
        albumRemoveRegister = albums.registerOnRemove(item -> update.run());
    }

    private void renderArtists(ObservableSequencedSet<Artist> artists, long generation) {
        long collectionGeneration = artistCallbacks.next();
        if (artistAddRegister != null) artistAddRegister.unregister();
        if (artistRemoveRegister != null) artistRemoveRegister.unregister();
        Runnable render = () -> {
            if (!artistCallbacks.isCurrent(collectionGeneration)) return;
            syncCards(artistCards, List.copyOf(artists), item -> {
                ArtistCard card = new ArtistCard(getContext()); card.bindData(item); return card;
            });
            artistCards.post(() -> revealCards(artistCards));
            mySubscribedArtistsContent.setVisibility(artists.isEmpty() ? GONE : VISIBLE);
        };
        render.run();
        Runnable update = coalescedPost(generation, render);
        artistAddRegister = artists.registerOnAdd(item -> update.run());
        artistRemoveRegister = artists.registerOnRemove(item -> update.run());
    }
    private <T extends indi.mopelotus.musichud.beans.music.IdentifiedBeans> void syncCards(
            FlexWrapLayout grid, List<T> items, java.util.function.Function<T, View> create) {
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (T item : items) ids.add(item.getId());
        elementMap.entrySet().removeIf(entry -> {
            if (entry.getKey().grid() != grid || ids.contains(entry.getKey().id())) return false;
            grid.removeView(entry.getValue());
            return true;
        });
        List<View> added = new ArrayList<>();
        for (T item : items) {
            elementMap.computeIfAbsent(new ElementKey(grid, item.getId()), key -> {
                View card = create.apply(item);
                grid.addView(card);
                added.add(card);
                return card;
            });
        }
        if (added.isEmpty()) return;
        if (grid.isShown()) grid.staggerReveal(added);
        else pendingReveal.add(grid);
    }

    private void revealCards(FlexWrapLayout grid) {
        if (grid.isShown() && pendingReveal.remove(grid)) grid.staggerReveal();
    }

    @Override protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE || !isShown() || pendingReveal == null) return;
        if (directory != null) directory.flush();
        for (FlexWrapLayout grid : List.copyOf(pendingReveal)) revealCards(grid);
    }
}
