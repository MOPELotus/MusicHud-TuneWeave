package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.KeyEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.LatestAsyncLoader;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import net.minecraft.client.resources.language.I18n;

import java.util.concurrent.CompletableFuture;

/** Service endpoint and version are shared by both distributions, including external servers. */
final class ApiServiceInfo {
    private final ClientConfig client = ClientConfig.getInstance();
    private final LatestAsyncLoader<String> requests = new LatestAsyncLoader<>(
            MuiModApi::postToUiThread, MuiModApi::postToUiThread, 1);
    private final TextView version;

    ApiServiceInfo(LinearLayout parent) {
        version = SettingsPanel.caption(parent, "");
        version.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { check(); }
            @Override public void onViewDetachedFromWindow(View view) { requests.cancel(); }
        });
    }

    void check() {
        String endpoint = client.getTuneWeaveBaseUrl();
        String template = tr(".text.apiServiceVersion");
        String unavailable = template.replace("{}", tr(".text.tuneWeaveVersion.unavailable"));
        version.setText(template.replace("{}", tr(".text.tuneWeaveVersion.loading")));
        requests.load(() -> CompletableFuture.supplyAsync(() -> TuneWeaveApiClient.serverVersionAt(endpoint)
                        .map(value -> template.replace("{}", value)).orElse(unavailable), MusicHud.EXECUTOR),
                version::setText, error -> version.setText(unavailable));
    }

    void addEndpoint(LinearLayout parent, ServerConfig server) {
        var box = SettingsPanel.inputBox(parent.getContext(), tr(".config.apiServer.serverApiBaseUrl"));
        EditText input = box.findViewById(R.id.input);
        input.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        input.setText(client.getTuneWeaveBaseUrl());
        input.setOnKeyListener((view, key, event) -> {
            if (key != KeyEvent.KEY_ENTER) return false;
            input.clearFocus();
            return true;
        });
        input.setOnFocusChangeListener((view, focused) -> {
            if (focused) return;
            String previous = client.getTuneWeaveBaseUrl();
            if (!ApiConnectionSettings.apply(input.getText().toString(), client, server)) {
                ToastUtil.show(tr(".text.invalidServiceUrl"));
            }
            String current = client.getTuneWeaveBaseUrl();
            input.setText(current);
            if (!current.equals(previous) && version.isAttachedToWindow()) check();
        });
        parent.addView(box);
    }

    static String tr(String suffix) {
        return I18n.get(MusicHud.MOD_ID + suffix);
    }
}
