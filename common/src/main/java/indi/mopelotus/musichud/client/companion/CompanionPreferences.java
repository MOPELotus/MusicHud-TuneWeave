package indi.mopelotus.musichud.client.companion;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

/** Uses the same preference controls as the rest of MusicHud's settings menu. */
public final class CompanionPreferences extends LinearLayout {
    private final LiveBoolean enabled;
    private final LiveBoolean locked;
    private final TextView status;
    private boolean enableFailed;
    private String lastState;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            enabled.sync(true);
            locked.sync(CompanionBridge.connected());
            String state = enableFailed ? "unavailable" : !CompanionBridge.enabled() ? "off"
                    : CompanionBridge.connected() ? "connected" : "waiting";
            if (!state.equals(lastState)) {
                lastState = state;
                status.setText(tr(state));
                status.setTextColor(enableFailed ? Theme.ERROR_TEXT_COLOR : CompanionBridge.connected()
                        ? Theme.EMPHASIZE_TEXT_COLOR : Theme.SECONDARY_TEXT_COLOR);
            }
            postDelayed(this, 200);
        }
    };

    public CompanionPreferences(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        var category = SettingsPanel.category(this, tr("title"));
        addView(category);
        status = SettingsPanel.caption(category, "");
        status.setTextSize(Theme.TEXT_SIZE_LARGE);
        enabled = new LiveBoolean(context, tr("enabled"), CompanionBridge::enabled, value ->
                Minecraft.getInstance().execute(() -> {
                    CompanionBridge.setEnabled(value);
                    post(() -> enableFailed = value && !CompanionBridge.enabled());
                }));
        enabled.create(category);
        CompanionManagementUi.create(category);

        var display = SettingsPanel.category(this, tr("display"));
        addView(display);
        locked = new LiveBoolean(context, tr("locked"), CompanionBridge::locked, CompanionBridge::requestLocked);
        locked.create(display);
        Integer[] rates = {30, 60};
        new PreferencesFragment.DropDownOption<>(context, tr("frameLimit"), rates,
                value -> value == 30 ? 0 : 1, CompanionBridge::fps, value -> Minecraft.getInstance().execute(() -> CompanionBridge.setFps(value))).create(display);
        Integer[] scales = {1, 2, 3, 4};
        new PreferencesFragment.DropDownOption<>(context, tr("scale"), scales,
                value -> value - 1, CompanionBridge::scale, value -> Minecraft.getInstance().execute(() -> CompanionBridge.setScale(value))).create(display);
        SettingsPanel.caption(display, tr("instructions"));
    }

    private static String tr(String key) { return I18n.get("musichud_tuneweave.companion." + key); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(refresh);
        post(refresh);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
    }

    private static final class LiveBoolean extends PreferencesFragment.BooleanOption {
        LiveBoolean(Context context, String label, java.util.function.Supplier<Boolean> getter,
                    java.util.function.Consumer<Boolean> setter) { super(context, label, getter, setter); }
        void sync(boolean interactive) {
            // Reconnection locks the real window. Reflect it without sending an unlock back.
            button.setOnCheckedChangeListener(null);
            button.setChecked(getter.get());
            button.setOnCheckedChangeListener(this);
            button.setEnabled(interactive);
            layout.setEnabled(interactive);
        }
    }
}
