package indi.mopelotus.musichud.client.services;

import icyllis.modernui.mc.MuiModApi;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.AutoConnectServerFilterType;
import indi.mopelotus.musichud.beans.user.Profile;
import indi.mopelotus.musichud.beans.user.ProfileConfigData;
import indi.mopelotus.musichud.client.interfaces.IClientEventService;
import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveSession;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.collections.ListenerDispatch;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class LoginService implements IClientLoginService {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final Logger logger = MusicHud.getLogger(LoginService.class);
    private static final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private static volatile LoginService instance = null;
    private final LoginNotifications notifications = new LoginNotifications(getLoginState(), MusicEntityCache.captureGeneration());
    public enum RestoreState { IDLE, LOADING, FAILED, LOGGING_OUT }

    // A fresh object also retires queued UI updates on a rapid A -> B -> A switch.
    record SessionChange(TuneWeavePlatform platform, RestoreState state) {
        boolean canRestore(TuneWeavePlatform target) {
            return (platform == null || platform == target)
                    && state != RestoreState.LOADING && state != RestoreState.LOGGING_OUT;
        }

        boolean isCurrent(SessionChange active, TuneWeavePlatform selected) {
            return this == active && platform == selected;
        }
    }
    private volatile SessionChange current = new SessionChange(null, RestoreState.IDLE);

    public RestoreState restoreState(TuneWeavePlatform platform) {
        SessionChange change = current;
        return change.platform() == platform ? change.state() : RestoreState.IDLE;
    }

    public static LoginService getInstance() {
        if (instance == null) {
            synchronized (LoginService.class) {
                if (instance == null) {
                    instance = new LoginService();
                }
            }
        }
        return instance;
    }

    @Override
    public boolean isLogined() {
        return getLoginState() == LoginState.LOGGED_IN;
    }

    @Override
    public LoginState getLoginState() {
        Profile current = Profile.getCurrent();
        boolean tuneWeaveCredential = tuneWeave.hasCredential(tuneWeave.defaultPlatform());
        boolean realProfile = current != null && !current.equals(Profile.ANONYMOUS);
        if (tuneWeaveCredential && realProfile) {
            return LoginState.LOGGED_IN;
        }
        if (Profile.ANONYMOUS.equals(current)) {
            return LoginState.ANONYMOUS;
        }
        return LoginState.UNLOGGED;
    }

    @Override
    public Unregister addLoginStateListener(Consumer<LoginState> listener) {
        return notifications.add(listener);
    }

    private void notifyLoginStateChanged() {
        notifications.publish(getLoginState(), MusicEntityCache.captureGeneration());
    }

    /** A reconnect can replace the collection cache while the same account remains logged in. */
    static final class LoginNotifications {
        private final List<Consumer<LoginState>> listeners = new CopyOnWriteArrayList<>();
        private LoginState state;
        private Object generation;

        LoginNotifications(LoginState state, Object generation) {
            this.state = state;
            this.generation = generation;
        }

        Unregister add(Consumer<LoginState> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        // LoginService serializes publication after the account and its caches have settled.
        void publish(LoginState next, Object account) {
            if (state == next && generation == account) return;
            state = next;
            generation = account;
            ListenerDispatch.notifyEach(listeners, listener -> listener.accept(next));
        }
    }

    @Override
    public boolean hasStoredSession() {
        return availableTuneWeavePlatform() != null;
    }

    public boolean hasAnyTuneWeaveLogin() {
        for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
            if (tuneWeave.hasCredential(platform)) return true;
        }
        return false;
    }

    public boolean hasAnySavedAccounts() {
        for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
            if (!tuneWeave.savedAccounts(platform).isEmpty()) return true;
        }
        return false;
    }

    @Override
    public void restoreSession() {
        restoreTuneWeaveSession();
    }

    @Override
    public synchronized void logout() {
        TuneWeavePlatform platform = tuneWeave.defaultPlatform();
        if (restoreState(platform) == RestoreState.LOGGING_OUT) return;
        SessionChange change = current = new SessionChange(platform, RestoreState.LOGGING_OUT);
        Runnable logout = tuneWeave.prepareLogout(platform);
        refreshAccountView(false);
        MusicHud.EXECUTOR.execute(() -> {
            try {
                logout.run();
            } catch (RuntimeException error) {
                logger.warn("TuneWeave logout did not finish; only the original local session may be discarded");
            }
            synchronized (LoginService.this) {
                if (!change.isCurrent(current, tuneWeave.defaultPlatform())) return;
                current = new SessionChange(platform, tuneWeave.hasCredential(platform) ? RestoreState.FAILED : RestoreState.IDLE);
                MusicService.getInstance().invalidateUserCollections();
                // Retire the old account's playback engine without clearing the server's public state.
                MusicService.getInstance().recoverPlaybackAfterLogout();
                Profile.setCurrent(Profile.ANONYMOUS);
                notifyLoginStateChanged();
                refreshAccountView(false);
            }
        });
    }

    private void completeTuneWeaveLogin(TuneWeaveSession sessionProfile, boolean finishAccountFlow) {
        if (sessionProfile == null || !sessionProfile.authenticated()) {
            throw new IllegalArgumentException("TuneWeave did not return an authenticated profile");
        }
        if (tuneWeave.defaultPlatform() != sessionProfile.platform()) tuneWeave.setDefaultPlatform(sessionProfile.platform());
        MusicService.getInstance().invalidateUserCollections();
        Profile profile = sessionProfile.toMusicHudProfile();
        ProfileConfigData profileConfigData = ProfileConfigData.getInstance();
        Profile previous = profileConfigData.getProfile();
        profileConfigData.setProfile(profile);
        try {
            profileConfigData.saveToConfig();
        } catch (RuntimeException unavailable) {
            // The authenticated account is already committed. A simultaneous shared-store
            // edit must not leave the UI waiting for the optional display profile to save.
            profileConfigData.setProfile(previous);
            logger.warn("Could not persist the current account's display profile");
        }
        current = new SessionChange(sessionProfile.platform(), RestoreState.IDLE);
        Profile.setCurrent(profile);
        notifyLoginStateChanged();
        refreshAccountView(finishAccountFlow);
    }

    public synchronized void switchSavedAccount(TuneWeavePlatform platform, String id) {
        tuneWeave.selectAccount(platform, id);
        switchTuneWeavePlatform(platform);
    }

    public synchronized boolean switchAccountStorage(boolean shared) {
        if (clientConfig.getUseGlobalCredentials() == shared) return true;
        var local = MusicService.getInstance().getIdlePlaySourceState().local();
        synchronized (local) {
            try {
                tuneWeave.switchAccountStorage(shared);
            } catch (RuntimeException unavailable) {
                logger.warn("Could not switch account storage. Keeping the current accounts.");
                return false;
            }
            local.clearForAccountSwitch();
        }
        TuneWeavePlatform preferred = availableTuneWeavePlatform();
        activatePlatform(preferred != null ? preferred : tuneWeave.defaultPlatform(), true);
        local.loadFromConfig();
        return true;
    }

    public synchronized void switchTuneWeavePlatform(TuneWeavePlatform platform) {
        tuneWeave.cancelLogins();
        activatePlatform(platform, false);
    }

    private void activatePlatform(TuneWeavePlatform platform, boolean storageChanged) {
        current = new SessionChange(platform, RestoreState.IDLE);
        if (tuneWeave.defaultPlatform() != platform) tuneWeave.setDefaultPlatform(platform);
        MusicService.getInstance().invalidateUserCollections();
        Profile.setCurrent(Profile.ANONYMOUS);
        if (tuneWeave.hasCredential(platform)) loadSessionAsync(platform);
        notifyLoginStateChanged();
        if (storageChanged) {
            var view = AccountBaseView.getInstance();
            if (view != null) view.refreshAfterAccountSwitch();
        }
    }

    public synchronized void restoreTuneWeaveSession() {
        TuneWeavePlatform platform = availableTuneWeavePlatform();
        // Only the initial restore may choose a fallback. Reconnects must not move
        // an open login form to another platform merely because it has credentials.
        if (platform == null || !current.canRestore(platform)) return;
        if (tuneWeave.defaultPlatform() != platform) tuneWeave.setDefaultPlatform(platform);
        loadSessionAsync(platform);
        refreshAccountView(false);
    }

    private void loadSessionAsync(TuneWeavePlatform platform) {
        var load = tuneWeave.prepareSessionLoad(platform);
        SessionChange change = current = new SessionChange(platform, RestoreState.LOADING);
        MusicHud.EXECUTOR.execute(() -> {
            try {
                var profile = load.get();
                synchronized (LoginService.this) {
                    if (!change.isCurrent(current, tuneWeave.defaultPlatform())) return;
                    completeTuneWeaveLogin(profile, false);
                }
            } catch (RuntimeException error) {
                synchronized (LoginService.this) {
                    if (!change.isCurrent(current, tuneWeave.defaultPlatform())) return;
                    current = new SessionChange(platform, RestoreState.FAILED);
                    if (!(error instanceof java.util.concurrent.CancellationException)) {
                        MusicService.getInstance().invalidateUserCollections();
                        logger.warn("Failed to restore the client-owned TuneWeave session");
                    }
                    Profile.setCurrent(Profile.ANONYMOUS);
                    notifyLoginStateChanged();
                    refreshAccountView(false);
                }
            }
        });
    }

    private static TuneWeavePlatform availableTuneWeavePlatform() {
        TuneWeavePlatform preferred = tuneWeave.defaultPlatform();
        if (tuneWeave.hasCredential(preferred)) return preferred;
        for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
            if (tuneWeave.hasCredential(platform)) return platform;
        }
        return null;
    }

    private void refreshAccountView(boolean finishAccountFlow) {
        SessionChange change = current;
        AccountBaseView accountBaseView = AccountBaseView.getInstance();
        if (accountBaseView != null) {
            MuiModApi.postToUiThread(() -> {
                if (change.isCurrent(current, tuneWeave.defaultPlatform()) && AccountBaseView.getInstance() == accountBaseView)
                    accountBaseView.refreshFromSession(finishAccountFlow);
            });
        }
    }

    @RegisterMark
    public static final class RegisterImpl implements ClientRegister {
        @Override
        public void register() {
            IClientEventService eventService = IClientEventService.getInstance();
            Runnable restoreAfterApiStart = ApiLoginLifecycle.register(() -> {
                Minecraft minecraft = Minecraft.getInstance();
                return minecraft != null && minecraft.player != null;
            }, () -> {
                LoginService loginService = LoginService.getInstance();
                if (loginService.hasStoredSession() && !loginService.isLogined()) {
                    loginService.restoreSession();
                }
            });
            eventService.registerClientPlayerJoin((player) -> {
                ConnectionManager.getInstance().onPlayerJoin(player, () -> {
                    ServerData currentServer = Minecraft.getInstance().getCurrentServer();
                    if (currentServer != null) {
                        boolean autoConnectToServer = clientConfig.getEnableAutoConnect();
                        if (autoConnectToServer) {
                            AutoConnectServerFilterType connectServerFilterType = clientConfig.getConnectServerFilterType();
                            if ((connectServerFilterType == AutoConnectServerFilterType.BLACK_LIST
                                    && clientConfig.getBlackList().stream().noneMatch(i -> Pattern.matches(i, currentServer.ip)))
                                    || (connectServerFilterType == AutoConnectServerFilterType.WHITE_LIST
                                    && clientConfig.getWhiteList().stream().anyMatch(i -> Pattern.matches(i, currentServer.ip)))) {
                                IConnectionManager.getInstance().autoConnectToExternalServer();
                            } else {
                                IConnectionManager.getInstance().launchIsolated();
                            }
                        } else {
                            IConnectionManager.getInstance().launchIsolated();
                        }
                    } else {
                        // Single Player: try external first, fall back to isolated on timeout
                        IConnectionManager.getInstance().autoConnectToExternalServer();
                    }
                });
            });
            eventService.registerClientPlayerQuit(player -> ConnectionManager.getInstance().onPlayerQuit(player));
            eventService.registerClientTickPost(() -> {
                restoreAfterApiStart.run();
                ConnectionManager.getInstance().onClientTick();
            });
        }
    }

    public synchronized void completeTuneWeaveLogin(
            indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveLoginAttempt attempt, TuneWeaveSession profile) {
        tuneWeave.publishLogin(attempt, () -> completeTuneWeaveLogin(profile, true));
    }
}
