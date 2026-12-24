package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ConfigItem;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.PreferencesFragment;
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
import indi.mopelotus.musichud.client.network.vanilla.VanillaPlayerProxy;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.AdaptiveFloatOption;
import indi.mopelotus.musichud.client.ui.components.AdaptiveIntegerOption;
import indi.mopelotus.musichud.client.ui.components.MinecraftBackgroundView;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.client.ui.components.options.QualityPriorityOption;
import indi.mopelotus.musichud.client.ui.screen.MainFragment;
import indi.mopelotus.musichud.client.update.ClientUpdateUi;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.LayoutTransitionReflow;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.server.api.MusicPlayerServerService;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.apache.commons.lang3.Range;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class ConfigView extends FrameLayout {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final ServerConfig serverConfig = ServerConfig.getInstance();
    private final ConnectionManager connectionManager = ConnectionManager.getInstance();

    public ConfigView(Context context) {
        super(context);
        setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        var tabs = new SegmentedBar(context);
        var pages = new SettingsPages(dp(62));
        pages.add(tabs, "common", I18n.get(MusicHud.MOD_ID + ".config.category.common"), this::general);
        pages.add(tabs, "appearance", I18n.get(MusicHud.MOD_ID + ".config.category.hudAppearance"), this::appearance);
        pages.add(tabs, "service", "TuneWeave", page -> ApiSettingsUi.create(context, page, serverConfig));
        pages.add(tabs, "desktop", I18n.get(MusicHud.MOD_ID + ".config.tabs.desktop"),
                page -> page.addView(new CompanionPreferences(context)));
        pages.add(tabs, "servers", I18n.get(MusicHud.MOD_ID + ".config.tabs.servers"), this::servers);

        var nav = new HorizontalScrollView(context);
        nav.setHorizontalScrollBarEnabled(false);
        nav.addView(tabs, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        int inset = dp(2);
        PanelStyle.applyDynamically(nav, dp(16), new InsetBackgroundFactory.Padding(inset, inset, inset, inset),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        var navParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        navParams.setMargins(dp(8), dp(12), dp(8), dp(6));
        navParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        nav.setClickable(true);
        nav.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) ->
                pages.setTopInset(b + dp(6)));

        var pager = new ViewPager(context);
        pager.setAdapter(pages);
        tabs.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override public void onPageSelected(int position) {
                tabs.setSelectedIndex(position, true);
            }
        });
        addView(pager, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        addView(nav, navParams);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Util.ioPool().execute(() -> { clientConfig.save(); serverConfig.save(); });
    }

    /** Keep each tab's form and scroll position while offscreen. Only attached pages poll services. */
    private static final class SettingsPages extends PagerAdapter {
        private final List<Consumer<LinearLayout>> builders = new java.util.ArrayList<>();
        private final List<ScrollView> pages = new java.util.ArrayList<>();

        private int topInset;

        SettingsPages(int topInset) {
            this.topInset = topInset;
        }

        void setTopInset(int inset) {
            if (inset == topInset) return;
            topInset = inset;
            for (ScrollView page : pages) {
                if (page != null) page.setPadding(0, inset, 0, 0);
            }
        }

        void add(SegmentedBar tabs, String key, String label, Consumer<LinearLayout> build) {
            tabs.addItem(new SegmentedBar.Item(key, label, null, null));
            builders.add(build);
            pages.add(null);
        }

        @Override public int getCount() { return builders.size(); }

        @Override public @NotNull Object instantiateItem(@NotNull ViewGroup container, int position) {
            ScrollView page = pages.get(position);
            if (page == null) {
                var context = container.getContext();
                page = new ScrollView(context);
                page.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
                page.setFillViewport(true);
                // The first row clears the floating tabs. Scrolled rows pass beneath the glass.
                page.setClipToPadding(false);
                page.setPadding(0, topInset, 0, 0);
                var content = new LinearLayout(context);
                content.setOrientation(LinearLayout.VERTICAL);
                content.setGravity(Gravity.CENTER_HORIZONTAL);
                content.setPadding(page.dp(8), page.dp(6), page.dp(8), page.dp(28));
                page.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                builders.get(position).accept(content);
                // Animate later form changes, never the initial construction of a cached page.
                enableReflow(content);
                pages.set(position, page);
            }
            container.addView(page, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            return page;
        }

        @Override public void destroyItem(@NotNull ViewGroup parent, int position, @NotNull Object object) {
            parent.removeView((View) object);
        }

        @Override public boolean isViewFromObject(@NotNull View view, @NotNull Object object) {
            return view == object;
        }
    }

    private static void enableReflow(LinearLayout layout) {
        var transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        LayoutTransitionReflow.attach(transition);
        layout.setLayoutTransition(transition);
    }

    private void general(LinearLayout view) {
        Context context = view.getContext();
        var commonCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.common"));
        PreferencesFragment.BooleanOption booleanOption = new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enable"),
                clientConfig::getEnable,
                clientConfig::setEnable);
        booleanOption.setDefaultValue(clientConfig.getDefaultEnable());
        booleanOption.create(commonCategory);
        booleanOption.setOnChanged(() -> {
            if (clientConfig.getEnable()) {
                connectionManager.connectAsPrevious();
            } else {
                connectionManager.disconnect();
            }
            MuiModApi.postToUiThread(MainFragment::refresh);
        });
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enableLyricBlur"),
                clientConfig::getEnableLyricBlur, clientConfig::setEnableLyricBlur)
                .setDefaultValue(clientConfig.getDefaultEnableLyricBlur())
                .setOnChanged(MainFragment::refreshLyricViews)
                .create(commonCategory);
        PreferencesFragment.BooleanOption translatedLyricOption = new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.showTranslatedCnLyrics"),
                clientConfig::getShowTranslatedCnLyrics,
                clientConfig::setShowTranslatedCnLyrics);
        translatedLyricOption.create(commonCategory);
        translatedLyricOption.setDefaultValue(clientConfig.getDefaultShowTranslatedCnLyrics());
        translatedLyricOption.setOnChanged(MainFragment::refreshLyricViews);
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

        String[] outputLabels = Arrays.stream(AudioOutputMode.values())
                .map(mode -> I18n.get(MusicHud.MOD_ID + ".config.common.audioOutputMode." + mode.name()))
                .toArray(String[]::new);
        List<String> outputOptions = Arrays.asList(outputLabels);
        new PreferencesFragment.DropDownOption<>(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.audioOutputMode"), outputLabels,
                outputOptions::indexOf,
                () -> outputLabels[clientConfig.getAudioOutputMode().ordinal()],
                label -> clientConfig.setAudioOutputMode(AudioOutputMode.values()[outputOptions.indexOf(label)]))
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
                .create(commonCategory);
        new QualityPriorityOption(context, clientConfig::getQualityPriority,
                clientConfig::setQualityPriority, clientConfig::save).create(commonCategory);
        enableReflow(commonCategory);
        view.addView(commonCategory);
        var actions = SettingsPanel.actions(view);
        SettingsPanel.action(actions, ClientUpdateUi.tr("check"), ClientUpdateUi::manualCheck);
    }

    private void appearance(LinearLayout view) {
        Context context = view.getContext();
        var commonCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.hudAppearance"));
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
                    minecraft.gui.screen(), editHud.getText()));
        }));
        commonCategory.addView(editHud, new LinearLayout.LayoutParams(MATCH_PARENT, dp(40)));
        enableReflow(commonCategory);
        view.addView(commonCategory);
    }

    private void servers(LinearLayout view) {
        Context context = view.getContext();
        var multiplayerCategory = SettingsPanel.category(view, I18n.get(MusicHud.MOD_ID + ".config.category.externalServer"));
        PreferencesFragment.BooleanOption autoConnectToServerOption = new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.autoConnect"),
                clientConfig::getEnableAutoConnect,
                clientConfig::setEnableAutoConnect)
                .setDefaultValue(true);
        autoConnectToServerOption.create(multiplayerCategory);

        PreferencesFragment.BooleanOption enableIsolatedMode = new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.enableIsolatedMode"),
                clientConfig::getEnableIsolatedMode,
                clientConfig::setEnableIsolatedMode)
                .setDefaultValue(true);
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
                .setDefaultValue(AutoConnectServerFilterType.BLACK_LIST)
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
                .setDefaultValue(true);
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
                .setRange(0, 1, 100)
                .setDefaultValue(0.5);
        pusherVoteAdditionalRateOption.create(integratedServerCategory);
    }
}
