package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.PreferencesFragment;
import org.lwjgl.glfw.GLFW;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.AdaptiveIntegerOption;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.client.update.ClientUpdateUi;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.server.api.ApiServerManager;
import net.minecraft.client.resources.language.I18n;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import static indi.mopelotus.musichud.client.ui.pages.ApiServiceInfo.tr;
import static indi.mopelotus.musichud.server.api.ApiServerManager.BinaryApiServerStatus.*;

final class ApiSettingsUi {
    private ApiSettingsUi() {}

    static void create(Context context, LinearLayout view, ServerConfig serverConfig) {
        var manager = ApiServerManager.getInstance();
        var service = SettingsPanel.category(view, tr(".config.category.apiServer"));
        view.addView(service);
        var status = SettingsPanel.caption(service, "");
        status.setTextSize(Theme.TEXT_SIZE_LARGE);
        var info = new ApiServiceInfo(service);
        var controls = SettingsPanel.actions(service);
        var restart = SettingsPanel.action(controls, tr(".button.restartApiServer"), manager::restartApiServer);
        var stop = SettingsPanel.action(controls, tr(".button.stopApiServer"), manager::stopApiServer);
        SettingsPanel.action(controls, tr(".button.checkApiServerVersion"), info::check);
        SettingsPanel.action(controls, tr(".update.service.check"), ClientUpdateUi::manualServiceCheck);

        var connection = SettingsPanel.category(view, tr(".config.category.serviceConnection"));
        view.addView(connection);
        new PreferencesFragment.BooleanOption(context, tr(".config.apiServer.startupBinaryApiServerWhenLaunch"),
                serverConfig::getStartupBinaryApiServerWhenLaunch, serverConfig::setStartupBinaryApiServerWhenLaunch)
                .setDefaultValue(true).create(connection);
        new AdaptiveIntegerOption(context, MusicHud.MOD_ID + ".config.apiServer.port",
                serverConfig::getPort, serverConfig::setPort)
                .setRange(1, 65535).setDefaultValue(7832).create(connection);
        info.addEndpoint(connection, serverConfig);

        var inputBox = SettingsPanel.inputBox(context, tr(".config.apiServer.serverApiBinaryExecutablePath"));
        EditText executable = inputBox.findViewById(R.id.input);
        executable.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        executable.setText(serverConfig.getServerApiBinaryExecutablePath());
        executable.setOnKeyListener((view1, key, event) -> {
            if (key != GLFW.GLFW_KEY_ENTER) return false;
            executable.clearFocus();
            return true;
        });
        executable.setOnFocusChangeListener((field, focused) -> {
            if (!focused) serverConfig.setServerApiBinaryExecutablePath(executable.getText().toString());
        });
        connection.addView(inputBox);
        controls.addView(ApiDistributionUi.create(context, SettingsPanel.actionBackground(controls), new EditText[]{executable}));

        var logs = SettingsPanel.category(view, tr(".config.category.serviceLogs"));
        view.addView(logs);
        var apiLogLabel = SettingsPanel.caption(logs, "");
        var logActions = SettingsPanel.actions(logs);
        SettingsPanel.action(logActions, tr(".button.refreshApiLog"), () -> updateApiLogLabel(apiLogLabel));
        SettingsPanel.action(logActions, tr(".button.openApiLogDir"), () -> {
            Path logDir = manager.getLogDir();
            try {
                Files.createDirectories(logDir);
            } catch (IOException ignored) {
            }
            net.minecraft.util.Util.getPlatform().openFile(logDir.toFile());
            updateApiLogLabel(apiLogLabel);
        });
        SettingsPanel.action(logActions, tr(".button.clearApiLogs"), () -> {
            LinearLayout warnContent = new LinearLayout(context);
            warnContent.setOrientation(LinearLayout.VERTICAL);
            TextView warnText = new TextView(context);
            warnText.setText(I18n.get(MusicHud.MOD_ID + ".modal.clearApiLogs.warning"));
            warnText.setTextSize(Theme.TEXT_SIZE_LARGE);
            warnText.setTextColor(Theme.NORMAL_TEXT_COLOR);
            warnContent.addView(warnText);
            new Modal(context, warnContent,
                    new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.clearApiLogs.button1"), (btn, modal) -> {
                        ApiServerManager.getInstance().clearLogs();
                        updateApiLogLabel(apiLogLabel);
                        modal.dismiss();
                    }),
                    new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.clearApiLogs.button2"), (btn, modal) -> modal.dismiss())
            ).show();
        }).setTextColor(Theme.ERROR_TEXT_COLOR);

        // Read the current state on the UI thread. A queued transition may already be obsolete.
        Runnable render = () -> {
            var state = manager.getBinaryApiServerStatus();
            status.setText(tr(".text.binaryApiStatus").replace("{}", I18n.get(state.i18nKey())));
            status.setTextColor(state == RUNNING ? Theme.EMPHASIZE_TEXT_COLOR : Theme.SECONDARY_TEXT_COLOR);
            restart.setText(tr(state == STOPPED ? ".button.startApiServer" : ".button.restartApiServer"));
            restart.setEnabled(state != LAUNCHING);
            stop.setEnabled(state != STOPPED);
            updateApiLogLabel(apiLogLabel);
        };
        service.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final CallbackGeneration lifetime = new CallbackGeneration();
            private Consumer<ApiServerManager.BinaryApiServerStatus> listener;

            @Override public void onViewAttachedToWindow(View view) {
                long ticket = lifetime.next();
                listener = state -> lifetime.post(MuiModApi::postToUiThread, ticket, () -> {
                    render.run();
                    info.check();
                });
                manager.getApiStatusListeners().add(listener);
                render.run();
            }

            @Override public void onViewDetachedFromWindow(View view) {
                lifetime.next();
                manager.getApiStatusListeners().remove(listener);
            }
        });
    }

    private static void updateApiLogLabel(TextView label) {
        long[] stats = ApiServerManager.getInstance().getLogStats();
        String template = I18n.get(MusicHud.MOD_ID + ".text.apiLogInfo");
        label.setText(template.replace("{count}", String.valueOf(stats[0]))
                .replace("{size}", formatBytes(stats[1])));
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kib = bytes / 1024.0;
        if (kib < 1024) return String.format("%.1f KiB", kib);
        double mib = kib / 1024.0;
        if (mib < 100) return String.format("%.1f MiB", mib);
        return String.format("%.0f MiB", mib);
    }

}
