package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.drawable.LinearProgressStyle;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared settings surfaces for the music service and desktop HUD. */
public final class SettingsPanel {
    private SettingsPanel() {}

    public static LinearLayout category(LinearLayout parent, String title) {
        LinearLayout panel = PreferencesFragment.createCategoryList(parent, title);
        PanelStyle.applyDynamically(panel, panel.dp(12), null, InsetBackgroundFactory.BackdropBlur.NONE);
        return panel;
    }

    public static TextView caption(LinearLayout parent, String text) {
        var label = new TextView(parent.getContext());
        label.setText(text);
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        label.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(parent.dp(6), parent.dp(6), parent.dp(6), parent.dp(4));
        parent.addView(label, params);
        return label;
    }

    public static FlexWrapLayout actions(LinearLayout parent) {
        var row = new FlexWrapLayout(parent.getContext());
        row.setLineGravity(Gravity.CENTER_VERTICAL);
        var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(parent.dp(4), parent.dp(2), parent.dp(4), parent.dp(6));
        parent.addView(row, params);
        return row;
    }

    public static InsetBackgroundFactory actionBackground(View view) {
        int x = view.dp(10), y = view.dp(6);
        return InsetBackgroundFactory.builder().inset(view.dp(1)).cornerRadius(view.dp(10))
                .padding(new InsetBackgroundFactory.Padding(x, y, x, y)).build();
    }

    public static Button action(FlexWrapLayout row, String text, Runnable onClick) {
        var button = new Button(row.getContext());
        button.setText(text);
        button.setTextColor(Theme.PRIMARY_COLOR);
        button.setTextSize(Theme.TEXT_SIZE_NORMAL);
        button.setMinimumHeight(row.dp(36));
        actionBackground(row).applyBackgroundTo(button);
        button.setOnClickListener(v -> onClick.run());
        row.addView(button);
        return button;
    }

    public static LinearProgressBar progress(Context context) {
        return new LinearProgressBar(context, LinearProgressStyle.builder()
                .trackColor(Theme.DIVIDER_COLOR).fillColors(Theme.PRIMARY_COLOR, Theme.EMPHASIZE_TEXT_COLOR)
                .gradientLengthDp(36).trackThicknessDp(4).heightDp(14).build());
    }

    public static LinearLayout inputBox(Context context, String title) {
        LinearLayout row = PreferencesFragment.createInputBox(context, title);
        row.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
            params.width = MATCH_PARENT;
            params.weight = 0;
            child.setLayoutParams(params);
        }
        EditText input = row.findViewById(R.id.input);
        input.setMinimumWidth(0);
        input.setSingleLine(true);
        return row;
    }
}
