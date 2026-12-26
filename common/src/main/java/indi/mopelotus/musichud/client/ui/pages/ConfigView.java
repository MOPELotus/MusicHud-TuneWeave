package indi.mopelotus.musichud.client.ui.pages;

import com.mojang.blaze3d.Blaze3D;
import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.BuiltinIconDrawable;
import icyllis.modernui.graphics.drawable.StateListDrawable;
import icyllis.modernui.mc.ConfigItem;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.AutoConnectServerFilterType;
import indi.mopelotus.musichud.beans.music.ScrobbleMode;
import indi.mopelotus.musichud.beans.music.AudioOutputMode;
import indi.mopelotus.musichud.client.companion.CompanionPreferences;
import indi.mopelotus.musichud.client.services.ConnectionManager;
import indi.mopelotus.musichud.client.services.LoginService;
import indi.mopelotus.musichud.client.network.vanilla.VanillaPlayerProxy;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.AdaptiveFloatOption;
import indi.mopelotus.musichud.client.ui.components.AdaptiveIntegerOption;
import indi.mopelotus.musichud.client.ui.components.MinecraftBackgroundView;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.client.ui.components.options.QualityPriorityOption;
import indi.mopelotus.musichud.client.ui.screen.MainFragment;
import indi.mopelotus.musichud.client.update.ClientUpdateUi;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.server.api.MusicPlayerServerService;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.apache.commons.lang3.Range;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Settings layout ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0), with TuneWeave extensions. */
public class ConfigView extends LinearLayout {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final ServerConfig serverConfig = ServerConfig.getInstance();
    private final ConnectionManager connectionManager = ConnectionManager.getInstance();

    public ConfigView(Context context) {
        super(context);
        setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        var scrollView = new ScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scrollView.setFillViewport(true);
        addView(scrollView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        view.setLayoutTransition(StagedLayoutTransition.standard());
        scrollView.addView(view, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        view.addView(new View(context), new LayoutParams(MATCH_PARENT, dp(20)));
        general(view);
        credentials(view);
        ApiSettingsUi.create(context, view, serverConfig);
        servers(view);
        var desktop = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.tabs.desktop"));
        desktop.addView(new CompanionPreferences(context));
        view.addView(desktop);
        var actions = SettingsPanel.actions(view);
        SettingsPanel.action(actions, ClientUpdateUi.tr("check"), ClientUpdateUi::manualCheck);
        var debugCategory = SettingsPanel.category(view, null);
        {
            debugCategory.setLayoutTransition(StagedLayoutTransition.standard());

            final Button title = new ToggleButton(context, null, R.attr.borderlessButtonStyle);
            title.setText(I18n.get(MusicHud.MOD_ID + ".config.category.debug"));
            title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            {
                var icon = new StateListDrawable();
                icon.addState(new int[]{R.attr.state_checked}, new BuiltinIconDrawable(
                        context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_UP
                ));
                icon.addState(StateSet.WILD_CARD, new BuiltinIconDrawable(
                        context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_DOWN
                ));
                icon.setTintList(title.getTextColors());
                title.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null);
            }
            title.setOnClickListener(new DebugAccordion(debugCategory));
            debugCategory.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        LayoutParams debugParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        debugParams.setMargins(0, dp(6), 0, dp(128));
        view.addView(debugCategory, debugParams);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Util.ioPool().execute(() -> { clientConfig.save(); serverConfig.save(); });
    }

    private static void enableReflow(LinearLayout layout) {
        layout.setLayoutTransition(StagedLayoutTransition.standard());
    }

    private void credentials(LinearLayout view) {
        Context context = view.getContext();
        var credentialsCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.credentials"));
        {
            TextView credentialsPath = new TextView(context);
            credentialsPath.setTextSize(Theme.TEXT_SIZE_NORMAL);
            credentialsPath.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            Runnable refreshCredentialsPath = () -> credentialsPath.setText(
                    I18n.get(MusicHud.MOD_ID + ".config.credentials.path")
                            .replace("{path}", clientConfig.activeAccountDirectory().toString()));
            refreshCredentialsPath.run();

            final Switch[] toggle = {null};
            var globalCredentialsOption = new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.credentials.useGlobal"),
                    clientConfig::getUseGlobalCredentials,
                    enabled -> {
                        if (clientConfig.getUseGlobalCredentials() == enabled) return;
                        boolean switched = LoginService.getInstance().switchAccountStorage(enabled);
                        refreshCredentialsPath.run();
                        if (!switched) {
                            if (toggle[0] != null) toggle[0].setChecked(clientConfig.getUseGlobalCredentials());
                            credentialsPath.setText(I18n.get(MusicHud.MOD_ID + ".config.credentials.failed")
                                    + "\n" + credentialsPath.getText());
                        }
                    });
            globalCredentialsOption.setDefaultValue(clientConfig.getDefaultUseGlobalCredentials());
            LinearLayout toggleRow = globalCredentialsOption.create(credentialsCategory);
            toggle[0] = toggleRow.findViewById(R.id.button1);
            SettingsPanel.caption(credentialsCategory, I18n.get(MusicHud.MOD_ID + ".config.credentials.sharing"));

            LinearLayout credentialsInfoRow = new LinearLayout(context);
            credentialsInfoRow.setOrientation(LinearLayout.HORIZONTAL);
            credentialsInfoRow.setGravity(Gravity.LEFT);
            credentialsInfoRow.setVerticalGravity(Gravity.CENTER);
            credentialsInfoRow.setMinimumHeight(dp(40));
            LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(dp(6), 0, dp(6), 0);
            credentialsCategory.addView(credentialsInfoRow, params);

            Button openCredentialsDirButton = new Button(context);
            openCredentialsDirButton.setText(I18n.get(MusicHud.MOD_ID + ".button.openCredentialsDir"));
            openCredentialsDirButton.setTextColor(Theme.PRIMARY_COLOR);
            openCredentialsDirButton.setTextSize(14);
            InsetBackgroundFactory credentialsDirBackground = InsetBackgroundFactory.builder()
                    .inset(0).cornerRadius(dp(4))
                    .padding(new InsetBackgroundFactory.Padding(dp(8), dp(4), dp(8), dp(4))).build();
            credentialsDirBackground.applyBackgroundTo(openCredentialsDirButton);
            openCredentialsDirButton.setOnClickListener(v -> {
                Path dir = clientConfig.activeAccountDirectory();
                try {
                    Files.createDirectories(dir);
                } catch (IOException ignored) {
                    return;
                }
                Blaze3D.openPath(dir);
            });

            credentialsInfoRow.addView(credentialsPath, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
            LayoutParams openButtonParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            openButtonParams.setMargins(dp(8), 0, 0, 0);
            credentialsInfoRow.addView(openCredentialsDirButton, openButtonParams);
        }
        view.addView(credentialsCategory);
    }

    private void general(LinearLayout view) {
        Context context = view.getContext();
        var commonCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.common"));
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enable"),
                clientConfig::getEnable,
                clientConfig::setEnable)
                .setDefaultValue(clientConfig.getDefaultEnable())
                .setOnChanged(() -> {
                    if (clientConfig.getEnable()) {
                        connectionManager.connectAsPrevious();
                    } else {
                        connectionManager.disconnect();
                    }
                    MuiModApi.postToUiThread(MainFragment::refresh);
                })
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.showTranslatedCnLyrics"),
                clientConfig::getShowTranslatedCnLyrics,
                clientConfig::setShowTranslatedCnLyrics)
                .setDefaultValue(clientConfig.getDefaultShowTranslatedCnLyrics())
                .setOnChanged(MainFragment::refreshLyricViews)
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enableLyricBlur"),
                clientConfig::getEnableLyricBlur,
                clientConfig::setEnableLyricBlur)
                .setDefaultValue(clientConfig.getDefaultEnableLyricBlur())
                .setOnChanged(MainFragment::refreshLyricViews)
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.disableVanillaMusicWhilePlaying"),
                clientConfig::getDisableVanillaMusic,
                clientConfig::setDisableVanillaMusic)
                .setDefaultValue(clientConfig.getDefaultDisableVanillaMusic())
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.mixWithVanillaSoundVolume"),
                clientConfig::getMixWithVanillaSoundVolume,
                clientConfig::setMixWithVanillaSoundVolume)
                .setDefaultValue(clientConfig.getDefaultMixWithVanillaSoundVolume())
                .setOnChanged(MainFragment::refreshCoverScale)
                .create(commonCategory);
        new AdaptiveIntegerOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.soundVolume"),
                clientConfig::getSoundVolume,
                clientConfig::setSoundVolume)
                .setRange(0, 100)
                .setDefaultValue(clientConfig.getDefaultSoundVolume())
                .setOnChanged(MainFragment::refreshCoverScale)
                .create(commonCategory);
        new AdaptiveIntegerOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.soundVolumeInterval"),
                clientConfig::getSoundVolumeInterval,
                clientConfig::setSoundVolumeInterval)
                .setRange(1, 100)
                .setDefaultValue(clientConfig.getDefaultSoundVolumeInterval())
                .create(commonCategory);
        new QualityPriorityOption(context, clientConfig::getQualityPriority,
                clientConfig::setQualityPriority, clientConfig::save).create(commonCategory);

        String[] outputLabels = Arrays.stream(AudioOutputMode.values())
                .map(mode -> I18n.get(MusicHud.MOD_ID + ".config.common.audioOutputMode." + mode.name()))
                .toArray(String[]::new);
        List<String> outputOptions = Arrays.asList(outputLabels);
        new PreferencesFragment.DropDownOption<>(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.audioOutputMode"), outputLabels,
                outputOptions::indexOf,
                () -> outputLabels[clientConfig.getAudioOutputMode().ordinal()],
                label -> clientConfig.setAudioOutputMode(AudioOutputMode.values()[outputOptions.indexOf(label)]))
                .setDefaultValue(outputLabels[AudioOutputMode.MULTICHANNEL.ordinal()])
                .create(commonCategory);
        String[] scrobbleLabels = Arrays.stream(ScrobbleMode.values())
                .map(mode -> I18n.get(MusicHud.MOD_ID + ".config.common.scrobbleMode." + mode.name()))
                .toArray(String[]::new);
        List<String> scrobbleOptions = Arrays.asList(scrobbleLabels);
        new PreferencesFragment.DropDownOption<>(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.scrobbleMode"), scrobbleLabels,
                scrobbleOptions::indexOf,
                () -> scrobbleLabels[clientConfig.getScrobbleMode().ordinal()],
                label -> clientConfig.setScrobbleMode(ScrobbleMode.values()[scrobbleOptions.indexOf(label)]))
                .setDefaultValue(scrobbleLabels[clientConfig.getDefaultScrobbleMode().ordinal()])
                .create(commonCategory);
        appearance(commonCategory);
        enableReflow(commonCategory);
        view.addView(commonCategory);
    }

    private void appearance(LinearLayout commonCategory) {
        Context context = commonCategory.getContext();
        new AdaptiveFloatOption(
                context,
                MusicHud.MOD_ID + ".config.common.guiBackgroundFluidOpacity",
                clientConfig::getGuiBackgroundFluidOpacity,
                clientConfig::setGuiBackgroundFluidOpacity)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundFluidOpacity())
                .setOnChanged(MinecraftBackgroundView::refreshOpacity)
                .create(commonCategory);
        new AdaptiveIntegerOption(
                context,
                MusicHud.MOD_ID + ".config.common.guiBackgroundBlurRadius",
                clientConfig::getGuiBackgroundBlurRadius,
                clientConfig::setGuiBackgroundBlurRadius)
                .setRange(0, 1024)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundBlurRadius())
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                MusicHud.MOD_ID + ".config.common.guiBackgroundSamplingBlackOverlay",
                clientConfig::getGuiBackgroundSamplingBlackOverlay,
                clientConfig::setGuiBackgroundSamplingBlackOverlay)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundSamplingBlackOverlay())
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                MusicHud.MOD_ID + ".config.common.panelOpacity",
                clientConfig::getPanelOpacity,
                clientConfig::setPanelOpacity)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultPanelOpacity())
                .setOnChanged(PanelStyle::updateDynamicStyles)
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                MusicHud.MOD_ID + ".config.common.panelBrightness",
                clientConfig::getPanelBrightness,
                clientConfig::setPanelBrightness)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultPanelBrightness())
                .setOnChanged(PanelStyle::updateDynamicStyles)
                .create(commonCategory);

        Button editHud = new Button(context);
        editHud.setText(I18n.get(MusicHud.MOD_ID + ".config.openHudConfig"));
        editHud.setTextColor(Theme.PRIMARY_COLOR);
        editHud.setTextSize(14);
        InsetBackgroundFactory.builder().inset(0).cornerRadius(dp(8)).build().applyBackgroundTo(editHud);
        editHud.setOnClickListener(button -> Minecraft.getInstance().execute(() -> {
            var minecraft = Minecraft.getInstance();
            minecraft.gui.setScreen(indi.mopelotus.musichud.client.ui.screen.HudConfigScreen.createScreen(
                    new indi.mopelotus.musichud.client.ui.screen.HudConfigFragment(),
                    minecraft.gui.screen(), I18n.get(MusicHud.MOD_ID + ".config.hudScreenTitle")));
        }));
        commonCategory.addView(editHud, new LinearLayout.LayoutParams(MATCH_PARENT, dp(40)));
    }

    private void servers(LinearLayout view) {
        Context context = view.getContext();
        var multiplayerCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.externalServer"));
        PreferencesFragment.BooleanOption autoConnectToServerOption = new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.autoConnect"),
                clientConfig::getEnableAutoConnect,
                clientConfig::setEnableAutoConnect)
                .setDefaultValue(clientConfig.getDefaultEnableAutoConnect());
        autoConnectToServerOption.create(multiplayerCategory);

        PreferencesFragment.BooleanOption enableIsolatedMode = new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.enableIsolatedMode"),
                clientConfig::getEnableIsolatedMode,
                clientConfig::setEnableIsolatedMode)
                .setDefaultValue(clientConfig.getDefaultEnableIsolatedMode());
        enableIsolatedMode.setOnChanged(() -> {
            if (MusicHud.getConnectStatus() != MusicHud.ConnectStatus.CONNECTED) {
                if (clientConfig.getEnableIsolatedMode()) {
                    connectionManager.switchToIsolate();
                } else {
                    connectionManager.disconnect();
                }
                MainFragment.refresh();
            }
        });
        enableIsolatedMode.create(multiplayerCategory);

        AutoConnectServerFilterType[] filterTypes = {AutoConnectServerFilterType.BLACK_LIST, AutoConnectServerFilterType.WHITE_LIST};
        List<AutoConnectServerFilterType> filterTypeList = Arrays.stream(filterTypes).toList();
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.serverFilterType"),
                filterTypes,
                filterTypeList::indexOf,
                clientConfig::getConnectServerFilterType,
                clientConfig::setConnectServerFilterType)
                .setDefaultValue(clientConfig.getDefaultConnectServerFilterType())
                .create(multiplayerCategory);

        LinearLayout blackList = PreferencesFragment.createStringListOption(
                context,
                MusicHud.MOD_ID + ".config.externalServer.blackList",
                new ConfigItem<>() {
                    @Override
                    public List<String> getPath() {
                        return List.of(MusicHud.MOD_ID, "config", "externalServer", "blackList");
                    }

                    @Override
                    public void set(List<? extends String> value) {
                        //noinspection unchecked
                        clientConfig.setBlackList((List<String>) value);
                    }

                    @Override
                    public List<? extends String> getDefault() {
                        return List.of();
                    }

                    @Override
                    public @Nullable Range<List<? extends String>> getRange() {
                        return null;
                    }

                    @Override
                    public List<? extends String> get() {
                        return clientConfig.getBlackList();
                    }
                }, clientConfig::save);
        LinearLayout whiteList = PreferencesFragment.createStringListOption(
                context,
                MusicHud.MOD_ID + ".config.externalServer.whiteList",
                new ConfigItem<>() {
                    @Override
                    public List<String> getPath() {
                        return List.of(MusicHud.MOD_ID, "config", "externalServer", "whiteList");
                    }

                    @Override
                    public void set(List<? extends String> value) {
                        //noinspection unchecked
                        clientConfig.setWhiteList((List<String>) value);
                    }

                    @Override
                    public List<? extends String> getDefault() {
                        return List.of();
                    }

                    @Override
                    public @Nullable Range<List<? extends String>> getRange() {
                        return null;
                    }

                    @Override
                    public List<? extends String> get() {
                        return clientConfig.getWhiteList();
                    }
                }, clientConfig::save);
        multiplayerCategory.addView(blackList);
        multiplayerCategory.addView(whiteList);
        view.addView(multiplayerCategory);

        var integratedServerCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.integratedServer"));
        view.addView(integratedServerCategory, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        PreferencesFragment.BooleanOption enableInIntegratedServerOption = new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.integratedServer.enable"),
                clientConfig::getEnabledInIntegratedServer,
                clientConfig::setEnabledInIntegratedServer)
                .setDefaultValue(clientConfig.getDefaultEnabledInIntegratedServer());
        enableInIntegratedServerOption.create(integratedServerCategory);
        enableInIntegratedServerOption.setOnChanged(() -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) return;
            var player = VanillaPlayerProxy.ofPlayer(minecraft.player);
            if (clientConfig.getEnabledInIntegratedServer()) {
                ServerPlayerRegistry.getInstance().join(player);
            } else {
                ServerPlayerRegistry.getInstance().leave(player);
                MusicPlayerServerService.getInstance().reset();
            }
        });

        var pusherVoteAdditionalRateOption = new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.integratedServer.pusherVoteAdditionalRate"),
                serverConfig::getPusherVoteAdditionalRate,
                serverConfig::setPusherVoteAdditionalRate)
                .setRange(0, 1)
                .setDefaultValue(0.5);
        pusherVoteAdditionalRateOption.create(integratedServerCategory);
    }

    private static final class DebugAccordion implements View.OnClickListener {
        final ViewGroup mParent;
        LinearLayout mContent;

        DebugAccordion(ViewGroup parent) {
            mParent = parent;
        }

        @Override
        public void onClick(View v) {
            if (mContent != null) {
                mContent.setVisibility(mContent.getVisibility() == View.GONE
                        ? View.VISIBLE
                        : View.GONE);
                return;
            }
            addContent();
        }

        private void addContent() {
            var context = mParent.getContext();
            mContent = new LinearLayout(context);
            mContent.setOrientation(LinearLayout.VERTICAL);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.forceGL32Path"),
                    clientConfig::getForceGL32Path,
                    clientConfig::setForceGL32Path)
                    .setDefaultValue(clientConfig.getDefaultForceGL32Path())
                    .create(mContent);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.forceRgba8Fallback"),
                    clientConfig::getForceRgba8Fallback,
                    clientConfig::setForceRgba8Fallback)
                    .setDefaultValue(clientConfig.getDefaultForceRgba8Fallback())
                    .create(mContent);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.logRenderStats"),
                    clientConfig::getDebugLogRenderStats,
                    clientConfig::setDebugLogRenderStats)
                    .setDefaultValue(clientConfig.getDefaultDebugLogRenderStats())
                    .create(mContent);

            var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(0, mContent.dp(6), 0, 0);
            mParent.addView(mContent, params);
        }
    }
}
