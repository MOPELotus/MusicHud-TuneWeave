package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.interfaces.ServerConfig;

import static indi.mopelotus.musichud.client.ui.pages.ApiServiceInfo.tr;

/** The CF edition only connects to a service already started by its user. */
final class ApiSettingsUi {
    private ApiSettingsUi() {}

    static void create(Context context, LinearLayout view, ServerConfig config) {
        var category = SettingsPanel.category(view, tr(".config.category.apiServer"));
        view.addView(category);
        SettingsPanel.caption(category, tr(".text.externalApiSetup"));
        var info = new ApiServiceInfo(category);
        info.addEndpoint(category, config);
        SettingsPanel.action(SettingsPanel.actions(category), tr(".button.checkApiServerVersion"), info::check);
    }
}
