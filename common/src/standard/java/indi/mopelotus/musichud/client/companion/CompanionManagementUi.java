package indi.mopelotus.musichud.client.companion;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import net.minecraft.client.resources.language.I18n;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class CompanionManagementUi {
    private CompanionManagementUi() {}

    static String tr(String key) {
        return I18n.get("musichud_tuneweave.companion.management." + key);
    }

    static void create(LinearLayout category) {
        if (!CompanionDistribution.supported()) {
            SettingsPanel.caption(category, tr("unsupported"));
            return;
        }
        TextView version = SettingsPanel.caption(category, "");
        var actions = SettingsPanel.actions(category);
        var path = input(category, tr("executable"), CompanionDistribution.executable());
        path.setOnFocusChangeListener((v, focused) -> {
            if (!focused) CompanionDistribution.executable(path.getText().toString());
        });
        var restart = SettingsPanel.action(actions, tr("start"), () -> {
            CompanionDistribution.executable(path.getText().toString());
            CompanionDistribution.restart();
        });
        var stop = SettingsPanel.action(actions, tr("stop"), CompanionDistribution::stop);
        var download = SettingsPanel.action(actions, tr("download"), () -> download(category.getContext()));
        var error = SettingsPanel.caption(category, "");
        error.setTextColor(Theme.ERROR_TEXT_COLOR);
        error.setVisibility(View.GONE);
        observe(category, () -> {
            String selected = CompanionDistribution.executable();
            if (!path.hasFocus() && !path.getText().toString().equals(selected)) path.setText(selected);
            String current = CompanionDistribution.version();
            show(version, current.isBlank() ? "" : tr("installed").replace("{}", current));
            boolean busy = CompanionDistribution.busy();
            boolean running = CompanionDistribution.running();
            download.setText(tr(busy ? "progress" : "download"));
            stop.setEnabled(busy || running);
            restart.setText(tr(running ? "restart" : "start"));
            restart.setEnabled(!busy && CompanionBridge.enabled() && (running || !CompanionBridge.connected()));
            path.setEnabled(!busy);
            show(error, CompanionDistribution.failure());
        });
    }

    private static void download(Context context) {
        var content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        var title = new TextView(context);
        title.setText(tr("downloadTitle"));
        SettingsPanel.caption(content, tr("downloadDescription"));
        var latest = SettingsPanel.caption(content, "");
        latest.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        var actions = SettingsPanel.actions(content);
        var check = SettingsPanel.action(actions, tr("check"), CompanionDistribution::checkLatest);
        SettingsPanel.action(actions, tr("releases"), () -> net.minecraft.util.Util.getPlatform().openUri(
                java.net.URI.create(CompanionReleaseInstaller.DOWNLOAD_PAGE)));
        var directory = input(content, tr("directory"), CompanionDistribution.directory().toString());
        var select = SettingsPanel.action(SettingsPanel.actions(content), tr("selectDirectory"), () -> {
            String selected = TinyFileDialogs.tinyfd_selectFolderDialog(tr("directory"), directory.getText().toString());
            if (selected != null) directory.setText(selected);
        });
        var bar = SettingsPanel.progress(context);
        content.addView(bar, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var progress = SettingsPanel.caption(content, "");
        var action = new Modal.ActionButton(tr("download"), (button, modal) -> {
            if (CompanionDistribution.busy()) CompanionDistribution.stop();
            else if (CompanionDistribution.directory(directory.getText().toString())) CompanionDistribution.download();
        });
        Modal modal = new Modal(context, title, content, action,
                new Modal.ActionButton(tr("close"), (button, dialog) -> dialog.dismiss()));
        CompanionDistribution.checkLatest();
        observe(content, () -> {
            boolean busy = CompanionDistribution.busy();
            boolean checking = CompanionDistribution.checking();
            action.setText(tr(busy ? "cancel" : "download"));
            directory.setEnabled(!busy);
            select.setEnabled(!busy);
            check.setEnabled(!checking);
            String available = CompanionDistribution.latestVersion();
            show(latest, checking ? I18n.get("musichud_tuneweave.update.checking")
                    : tr("latest") + " " + (available.isBlank() ? "—" : available));
            long total = CompanionDistribution.total();
            long done = CompanionDistribution.downloaded();
            bar.setVisibility(busy ? View.VISIBLE : View.GONE);
            bar.setIndeterminate(busy && total <= 0);
            if (busy && total > 0) bar.setProgressFraction((float) done / total);
            String failure = CompanionDistribution.failure();
            progress.setTextColor(!busy && !failure.isBlank() ? Theme.ERROR_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR);
            show(progress, busy ? tr("working") + " " + done / 1024 + " KiB"
                    + (total > 0 ? " / " + total / 1024 + " KiB" : "") : failure);
        });
        modal.show();
    }

    private static void show(TextView label, String value) {
        if (!value.contentEquals(label.getText())) label.setText(value);
        label.setVisibility(value.isBlank() ? View.GONE : View.VISIBLE);
    }

    private static void observe(View owner, Runnable render) {
        owner.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final Runnable refresh = new Runnable() {
                @Override public void run() {
                    render.run();
                    owner.postDelayed(this, 250);
                }
            };

            @Override public void onViewAttachedToWindow(View view) { owner.post(refresh); }
            @Override public void onViewDetachedFromWindow(View view) { owner.removeCallbacks(refresh); }
        });
    }

    private static EditText input(LinearLayout parent, String title, String value) {
        var box = SettingsPanel.inputBox(parent.getContext(), title);
        EditText input = box.findViewById(R.id.input);
        input.setText(value);
        parent.addView(box);
        return input;
    }
}
