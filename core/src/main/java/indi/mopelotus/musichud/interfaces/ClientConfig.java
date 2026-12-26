package indi.mopelotus.musichud.interfaces;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.AutoConnectServerFilterType;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.beans.music.QualityPriority;
import indi.mopelotus.musichud.beans.music.ScrobbleMode;
import indi.mopelotus.musichud.beans.user.ProfileConfigData;
import indi.mopelotus.musichud.platform.Environment;

import java.util.List;
import java.util.function.Supplier;

public interface ClientConfig {
    static ClientConfig getInstance() {
        Environment.Platform platform = MusicHud.getCurrentEnvironment().getPlatform();
        Supplier<ClientConfig> supplier = platform.getClientConfigSupplier();
        if (supplier != null) {
            ClientConfig clientConfig = supplier.get();
            if (clientConfig != null) {
                return clientConfig;
            }
        }
        throw new UnsupportedOperationException();
    }

    boolean getEnable();

    void setEnable(boolean enable);

    boolean getEnableLyricBlur();

    void setEnableLyricBlur(boolean enabled);

    default boolean getDefaultEnableLyricBlur() { return true; }

    boolean getShowTranslatedCnLyrics();

    void setShowTranslatedCnLyrics(boolean showTranslatedCnLyrics);

    boolean getDisableVanillaMusic();

    void setDisableVanillaMusic(boolean disableVanillaMusic);

    boolean getHideHudWhenNotPlaying();

    void setHideHudWhenNotPlaying(boolean hideHudWhenNotPlaying);

    default boolean getCompanionEnabled() { return false; }
    default void setCompanionEnabled(boolean enabled) {}
    default int getCompanionFps() { return 60; }
    default void setCompanionFps(int fps) {}
    default int getCompanionScale() { return 2; }
    default void setCompanionScale(int scale) {}

    boolean getEnableHud();

    void setEnableHud(boolean enableHud);

    boolean getHudOnTop();

    void setHudOnTop(boolean hudOnTop);

    default boolean getDefaultHudOnTop() { return true; }

    default QualityPriority getQualityPriority() { return QualityPriority.orderFromLegacy(getPrimaryChosenQuality()); }

    default void setQualityPriority(QualityPriority priority) { setPrimaryChosenQuality(priority.first()); }

    Quality getPrimaryChosenQuality();

    void setPrimaryChosenQuality(Quality primaryChosenQuality);

    default indi.mopelotus.musichud.beans.music.AudioOutputMode getAudioOutputMode() { return indi.mopelotus.musichud.beans.music.AudioOutputMode.MULTICHANNEL; }
    default void setAudioOutputMode(indi.mopelotus.musichud.beans.music.AudioOutputMode mode) {}

    ScrobbleMode getScrobbleMode();
    void setScrobbleMode(ScrobbleMode mode);

    String getHudVerticalPosition();

    void setHudVerticalPosition(String hudVerticalPosition);

    boolean getMixWithVanillaSoundVolume();

    void setMixWithVanillaSoundVolume(boolean mixWithVanillaSoundVolume);

    boolean getMuted();

    void setMuted(boolean muted);

    int getSoundVolume();

    void setSoundVolume(int soundVolume);

    void forceSetSoundVolume(int soundVolume);

    int getSoundVolumeInterval();

    void setSoundVolumeInterval(int soundVolumeInterval);

    String getHudHorizontalPosition();

    void setHudHorizontalPosition(String hudHorizontalPosition);

    int getHudOffsetX();

    void setHudOffsetX(int hudOffsetX);

    int getHudOffsetY();

    void setHudOffsetY(int hudOffsetY);

    int getHudWidth();

    void setHudWidth(int hudWidth);

    int getHudHeight();

    void setHudHeight(int hudHeight);

    default String getDefaultActiveLayout() { return "horizontal"; }
    String getActiveLayout();
    void setActiveLayout(String id);
    boolean isHudLayoutMigrated();
    void setHudLayoutMigrated(boolean migrated);

    int getHudCornerRadius();

    void setHudCornerRadius(int hudCornerRadius);

    ProfileConfigData getClientAccountConfig();

    void setClientAccountConfig(ProfileConfigData clientAccountConfig);

    String getTuneWeaveBaseUrl();

    void setTuneWeaveBaseUrl(String baseUrl);

    String getTuneWeaveCredential(String platform);

    void setTuneWeaveCredential(String platform, String credential);

    void clearTuneWeaveCredential(String platform);

    default java.util.List<indi.mopelotus.musichud.beans.user.SavedAccount> getSavedAccounts(String platform) { return java.util.List.of(); }

    default void selectSavedAccount(String platform, String id) { throw new IllegalArgumentException("Saved account is unavailable"); }

    default void storeLoginCredential(String platform, String credential) { setTuneWeaveCredential(platform, credential); }

    default void storeAccountProfile(String platform, String userId, String nickname, String avatarUrl) {}

    /** Commit a fully validated login together, reusing the same saved identity when available. */
    default void storeLoginAccount(String platform, String credential, String userId, String nickname, String avatarUrl) {
        storeLoginCredential(platform, credential);
        storeAccountProfile(platform, userId, nickname, avatarUrl);
    }

    String getDefaultMusicPlatform();

    void setDefaultMusicPlatform(String platform);

    boolean getEnabledInIntegratedServer();

    void setEnabledInIntegratedServer(boolean enabledInIntegratedServer);

    boolean getEnableAutoConnect();

    void setEnableAutoConnect(boolean autoConnect);

    boolean getEnableIsolatedMode();

    void setEnableIsolatedMode(boolean autoConnect);

    AutoConnectServerFilterType getConnectServerFilterType();

    void setConnectServerFilterType(AutoConnectServerFilterType autoConnectServerFilterType);

    List<String> getBlackList();

    void setBlackList(List<String> blackList);

    List<String> getWhiteList();

    void setWhiteList(List<String> whiteList);

    void save();

    boolean isConfigured();

    void setConfigured(boolean configured);

    /** Requested storage is bound once at startup. In-flight logins keep their original destination. */
    boolean getUseGlobalCredentials();
    default boolean getDefaultUseGlobalCredentials() { return false; }
    void setUseGlobalCredentials(boolean enabled);
    java.nio.file.Path activeAccountDirectory();

    boolean getForceGL32Path();
    default boolean getDefaultForceGL32Path() { return false; }
    void setForceGL32Path(boolean force);
    boolean getForceRgba8Fallback();
    default boolean getDefaultForceRgba8Fallback() { return false; }
    void setForceRgba8Fallback(boolean force);
    boolean getDebugLogRenderStats();
    default boolean getDefaultDebugLogRenderStats() { return false; }
    void setDebugLogRenderStats(boolean enabled);


    int getGuiBackgroundBlurRadius();
    default int getDefaultGuiBackgroundBlurRadius() { return 256; }
    void setGuiBackgroundBlurRadius(int value);

    int getHudBackgroundBlurRadius();
    default int getDefaultHudBackgroundBlurRadius() { return 64; }
    void setHudBackgroundBlurRadius(int value);

    double getGuiBackgroundFluidOpacity();
    default double getDefaultGuiBackgroundFluidOpacity() { return 1.0; }
    void setGuiBackgroundFluidOpacity(double value);

    double getHudBackgroundFluidOpacity();
    default double getDefaultHudBackgroundFluidOpacity() { return 1.0; }
    void setHudBackgroundFluidOpacity(double value);

    double getGuiBackgroundSamplingBlackOverlay();
    default double getDefaultGuiBackgroundSamplingBlackOverlay() { return 0.7; }
    void setGuiBackgroundSamplingBlackOverlay(double value);

    double getHudBackgroundSamplingBlackOverlay();
    default double getDefaultHudBackgroundSamplingBlackOverlay() { return 0.7; }
    void setHudBackgroundSamplingBlackOverlay(double value);

    double getPanelOpacity();
    default double getDefaultPanelOpacity() { return 0.2; }
    void setPanelOpacity(double value);

    double getPanelBrightness();
    default double getDefaultPanelBrightness() { return 0.25; }
    void setPanelBrightness(double value);

    double getMainScreenAdditionalBackgroundDarken();

    void setMainScreenAdditionalBackgroundDarken(double additionalBackgroundDarken);

    double getHudBackgroundMixAlpha();

    void setHudBackgroundMixAlpha(double hudBackgroundMixAlpha);

    boolean getEnableMarqueeText();

    void setEnableMarqueeText(boolean aBoolean);

    // Reset values are shared by the configuration backend and the upstream preference controls.
    default boolean getDefaultEnable() { return true; }
    default boolean getDefaultShowTranslatedCnLyrics() { return true; }
    default boolean getDefaultDisableVanillaMusic() { return true; }
    default boolean getDefaultHideHudWhenNotPlaying() { return true; }
    default boolean getDefaultEnableHud() { return true; }
    default boolean getDefaultEnableMarqueeText() { return true; }
    default boolean getDefaultEnableLyricsSidebar() { return true; }
    default boolean getDefaultMixWithVanillaSoundVolume() { return true; }
    default int getDefaultSoundVolume() { return 100; }
    default int getDefaultSoundVolumeInterval() { return 10; }
    default Quality getDefaultPrimaryChosenQuality() { return Quality.LOSSLESS; }
    default ScrobbleMode getDefaultScrobbleMode() { return ScrobbleMode.ONLY_SELF; }
    default double getDefaultMainScreenAdditionalBackgroundDarken() { return 0.5; }
    default double getDefaultHudBackgroundMixAlpha() { return 0.5; }
    default String getDefaultHudVerticalPosition() { return "TOP"; }
    default String getDefaultHudHorizontalPosition() { return "LEFT"; }
    default int getDefaultHudOffsetX() { return 16; }
    default int getDefaultHudOffsetY() { return 16; }
    default int getDefaultHudWidth() { return 152; }
    default int getDefaultHudHeight() { return 52; }
    default int getDefaultHudCornerRadius() { return 8; }
    default boolean getDefaultEnabledInIntegratedServer() { return true; }
    default boolean getDefaultEnableAutoConnect() { return true; }
    default boolean getDefaultEnableIsolatedMode() { return true; }
    default AutoConnectServerFilterType getDefaultConnectServerFilterType() { return AutoConnectServerFilterType.BLACK_LIST; }
    default List<String> getDefaultBlackList() { return List.of(); }
    default List<String> getDefaultWhiteList() { return List.of(); }

    boolean getEnableLyricsSidebar();
    void setEnableLyricsSidebar(boolean enabled);
}
