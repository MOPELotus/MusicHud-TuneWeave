package indi.mopelotus.musichud.client.companion;

import icyllis.modernui.widget.LinearLayout;

final class CompanionManagementUi {
    private CompanionManagementUi() {}
    static void create(LinearLayout category) {
        indi.mopelotus.musichud.client.ui.components.SettingsPanel.caption(category,
                net.minecraft.client.resources.language.I18n.get("musichud_tuneweave.companion.external"));
    }
}
