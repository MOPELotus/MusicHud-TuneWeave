package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared library controls. Use the same panel material as the player, including live opacity changes. */
final class UniLibraryStyle {
    private UniLibraryStyle() {}

    static void panel(View view, int paddingDp) {
        int p = view.dp(paddingDp);
        PanelStyle.applyDynamically(view, view.dp(16), new InsetBackgroundFactory.Padding(p, p, p, p),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
    }

    static TextView heading(Context context, String name) {
        TextView label = new TextView(context);
        label.setText(name);
        label.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        label.setTextSize(Theme.TEXT_SIZE_LARGE);
        label.setTextStyle(TextPaint.BOLD);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        Tooltip.attach(label, name);
        return label;
    }

    static TextView caption(Context context, String text) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        return label;
    }

    static ImageButton icon(Context context, String key, String imageName, View.OnClickListener click) {
        ImageButton button = new ImageButton(context);
        String label = I18n.get(MusicHud.MOD_ID + key);
        button.setContentDescription(label);
        Tooltip.attach(button, label);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        var image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + imageName);
        if (image != null) {
            button.setImageDrawable(new InsetDrawable(new ScaledImageDrawable(context.getResources(),
                    image, button.dp(16), button.dp(16)), button.dp(4)));
        }
        InsetBackgroundFactory.builder().cornerRadius(button.dp(14)).inset(button.dp(1))
                .build().applyBackgroundTo(button);
        button.setOnClickListener(click);
        return button;
    }

    static Button command(Context context, String key, View.OnClickListener click) {
        Button button = new Button(context);
        button.setText(I18n.get(MusicHud.MOD_ID + key));
        button.setTextSize(Theme.TEXT_SIZE_NORMAL);
        button.setTextColor(Theme.PRIMARY_COLOR);
        button.setGravity(Gravity.CENTER);
        int x = button.dp(12);
        int y = button.dp(6);
        InsetBackgroundFactory.builder().cornerRadius(button.dp(12)).inset(button.dp(1))
                .padding(new InsetBackgroundFactory.Padding(x, y, x, y)).build().applyBackgroundTo(button);
        button.setOnClickListener(click);
        return button;
    }

    static LinearLayout.LayoutParams field(View parent) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, 0, 0, parent.dp(8));
        return params;
    }
}
