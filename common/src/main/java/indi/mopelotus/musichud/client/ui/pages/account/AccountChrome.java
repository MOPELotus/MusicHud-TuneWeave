package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.util.ColorStateList;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.HorizontalScrollView;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Common navigation and controls for the account routes. */
public final class AccountChrome {
    static final String ICONS = "/assets/musichud_tuneweave/textures/gui/icons/";
    private static final int ACCENT = Theme.PRIMARY_COLOR & 0x00FFFFFF;
    static final ColorStateList ACCENT_STATES = new ColorStateList(
            new int[][]{{-R.attr.state_enabled}, {R.attr.state_pressed}, {R.attr.state_focused},
                    {R.attr.state_hovered}, StateSet.WILD_CARD},
            new int[]{0x10FFFFFF, 0x36000000 | ACCENT, 0x50000000 | ACCENT,
                    0x50000000 | ACCENT, 0x2A000000 | ACCENT});

    private AccountChrome() {}

    static void panel(View view, int paddingDp) {
        int padding = view.dp(paddingDp);
        PanelStyle.applyDynamically(view, view.dp(16),
                new InsetBackgroundFactory.Padding(padding, padding, padding, padding),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
    }

    static HorizontalScrollView platformRail(View selector) {
        HorizontalScrollView rail = new HorizontalScrollView(selector.getContext());
        rail.setHorizontalScrollBarEnabled(false);
        rail.setFillViewport(true);
        rail.addView(selector, new HorizontalScrollView.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        panel(rail, 3);
        return rail;
    }

    static void styleButton(Button button, boolean primary) {
        button.setTextSize(Theme.TEXT_SIZE_NORMAL);
        button.setTextColor(primary ? Theme.PRIMARY_COLOR : Theme.EMPHASIZE_TEXT_COLOR);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(button.dp(36));
        InsetBackgroundFactory.builder().cornerRadius(button.dp(12)).inset(button.dp(1))
                .backgroundColor(primary ? ACCENT_STATES : Theme.GHOST_BUTTON_STATES)
                .padding(new InsetBackgroundFactory.Padding(button.dp(12), button.dp(6), button.dp(12), button.dp(6)))
                .build().applyBackgroundTo(button);
    }

    static String trackCount(int count) {
        String key = count == 1 ? ".text.platformPlaylist.singleTrack" : ".text.platformPlaylist.trackCount";
        return I18n.get(MusicHud.MOD_ID + key).replace("{}", Integer.toString(count));
    }

    static LinearLayout toolbar(Context context, String title, Runnable onRefresh) {
        TextView label = new TextView(context);
        label.setText(title);
        Tooltip.attach(label, title);
        return toolbar(context, label, onRefresh);
    }

    public static LinearLayout toolbar(Context context, TextView label, Runnable onRefresh) {
        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClickable(true);
        panel(bar, 2);
        icon(bar, "arrow_left.png", ".button.back", () -> {
            var router = RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        });
        label.setTextSize(Theme.TEXT_SIZE_LARGE);
        label.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        var lp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1);
        lp.setMargins(bar.dp(4), 0, bar.dp(4), 0);
        bar.addView(label, lp);
        icon(bar, "rotate_cw.png", ".button.refresh", onRefresh);
        return bar;
    }

    static FrameLayout route(LinearLayout toolbar, ScrollView scroll) {
        FrameLayout host = new FrameLayout(toolbar.getContext());
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setClipToPadding(false);
        host.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        var params = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP);
        params.setMargins(0, host.dp(12), 0, host.dp(12));
        // Keep the top row clear on first layout. Scrolled items pass beneath the glass.
        int gap = host.dp(12);
        scroll.setPadding(0, params.topMargin + host.dp(44) + gap, 0, gap);
        toolbar.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (scroll.getPaddingTop() != b + gap) scroll.setPadding(0, b + gap, 0, gap);
        });
        host.addView(toolbar, params);
        return host;
    }

    static void icon(LinearLayout bar, String icon, String key, Runnable onClick) {
        Context context = bar.getContext();
        ImageButton button = new ImageButton(context);
        String description = I18n.get(MusicHud.MOD_ID + key);
        Tooltip.attach(button, description);
        button.setContentDescription(description);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image image = ImageUtils.getImageFromResource(ICONS + icon);
        if (image != null) {
            if ("rotate_cw.png".equals(icon)) {
                button.setImageDrawable(new InsetDrawable(new ScaledImageDrawable(
                        context.getResources(), image, bar.dp(12), bar.dp(16)), bar.dp(3)));
            } else {
                button.setImageDrawable(new ScaledImageDrawable(context.getResources(), image, bar.dp(16), bar.dp(16)));
            }
        }
        InsetBackgroundFactory.builder().cornerRadius(bar.dp(14)).inset(bar.dp(1)).build()
                .applyBackgroundTo(button);
        button.setOnClickListener(v -> onClick.run());
        bar.addView(button, new LinearLayout.LayoutParams(bar.dp(40), bar.dp(40)));
    }
}
