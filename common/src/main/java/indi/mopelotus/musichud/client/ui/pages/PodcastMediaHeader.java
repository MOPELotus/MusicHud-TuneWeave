package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.MinecraftBackgroundView;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.components.UrlImageView;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;

import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared identity and navigation for programs and multi-part videos. */
final class PodcastMediaHeader extends FrameLayout {
    final LinearLayout content;
    private final UrlImageView artwork;
    private final boolean wide;
    private final TextView title;
    private final TextView byline;
    private final TextView description;
    private final ScrollView synopsis;
    private String currentCover;
    private boolean routeActive;

    PodcastMediaHeader(Context context, String section, boolean wide, Button primary, Runnable refresh) {
        super(context);
        this.wide = wide;
        ClampingScrollView scroll = new ClampingScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(12), dp(62), dp(12), dp(16));
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addView(scroll, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        // Draw the controls last so their blur samples the artwork and rows underneath.
        LayoutParams controlsParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP);
        controlsParams.setMargins(dp(12), dp(12), dp(12), 0);
        TextView sectionName = text(context, Theme.TEXT_SIZE_LARGE, Theme.EMPHASIZE_TEXT_COLOR);
        sectionName.setText(I18n.get(MusicHud.MOD_ID + section));
        LinearLayout toolbar = controls(context, sectionName, primary, refresh);
        insetUnderToolbar(scroll, toolbar);
        addView(toolbar, controlsParams);

        LinearLayout summary = new LinearLayout(context);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        artwork = new UrlImageView(context);
        artwork.setCornerRadius(dp(12));
        artwork.setSquareCrop(!wide);
        summary.addView(artwork, new LinearLayout.LayoutParams(dp(wide ? 144 : 104), dp(wide ? 81 : 104)));

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        title = text(context, Theme.TEXT_SIZE_LARGER, Theme.EMPHASIZE_TEXT_COLOR);
        title.setTextStyle(TextPaint.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        byline = text(context, Theme.TEXT_SIZE_NORMAL, Theme.PRIMARY_COLOR);
        byline.setSingleLine(true);
        byline.setEllipsize(TextUtils.TruncateAt.END);
        byline.setPadding(0, dp(3), 0, dp(4));
        info.addView(byline, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        synopsis = new ScrollView(context);
        description = text(context, Theme.TEXT_SIZE_NORMAL, Theme.NORMAL_TEXT_COLOR);
        description.setPadding(0, 0, dp(8), 0);
        synopsis.addView(description, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(synopsis, new LinearLayout.LayoutParams(MATCH_PARENT, dp(48)));
        LinearLayout.LayoutParams copy = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        copy.setMargins(dp(16), 0, 0, 0);
        summary.addView(info, copy);
        LinearLayout.LayoutParams identity = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        identity.setMargins(dp(4), dp(14), dp(4), dp(10));
        content.addView(summary, identity);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        boolean compact = width < dp(420);
        var size = artwork.getLayoutParams();
        size.width = dp(wide ? (compact ? 96 : 144) : (compact ? 72 : 104));
        size.height = wide ? size.width * 9 / 16 : size.width;
        super.onMeasure(widthSpec, heightSpec);
    }

    static void insetUnderToolbar(ScrollView scroll, View toolbar) {
        toolbar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int top = b + v.dp(12);
            if (scroll.getPaddingTop() != top) {
                scroll.setPadding(scroll.getPaddingLeft(), top, scroll.getPaddingRight(), scroll.getPaddingBottom());
            }
        });
    }

    void setRouteActive(boolean active) {
        routeActive = active;
        if (active) syncArtwork();
        else MinecraftBackgroundView.clearArtworkOverride(this);
    }

    private void syncArtwork() {
        if (routeActive && isAttachedToWindow()) {
            MinecraftBackgroundView.setArtworkOverride(this,
                    MusicHud.ICON_BASE64.equals(currentCover) ? null : currentCover);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncArtwork();
    }

    @Override protected void onDetachedFromWindow() {
        MinecraftBackgroundView.clearArtworkOverride(this);
        super.onDetachedFromWindow();
    }

    void bind(String name, String cover, String metadata, String body) {
        if (cover == null || cover.isBlank()) cover = MusicHud.ICON_BASE64;
        if (!cover.equals(currentCover)) {
            currentCover = cover;
            syncArtwork();
            artwork.loadUrl(cover);
        }
        title.setText(name);
        Tooltip.attach(title, name);
        byline.setText(metadata);
        Tooltip.attach(byline, metadata);
        byline.setVisibility(metadata.isBlank() ? GONE : VISIBLE);
        synopsis.setVisibility(body.isBlank() ? GONE : VISIBLE);
        if (!body.contentEquals(description.getText())) {
            description.setText(body);
            synopsis.scrollTo(0, 0);
        }
    }

    static LinearLayout controls(Context context, TextView label, View action, Runnable refresh) {
        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int inset = bar.dp(2);
        PanelStyle.applyDynamically(bar, bar.dp(16),
                new InsetBackgroundFactory.Padding(inset, inset, inset, inset),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        bar.addView(icon(context, ".button.back", "arrow_left", v -> {
            RouterContainer router = RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        }), new LinearLayout.LayoutParams(bar.dp(40), bar.dp(40)));
        bar.setClickable(true);
        label.setTextStyle(TextPaint.BOLD);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(bar.dp(6), 0, bar.dp(6), 0);
        bar.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (action != null) bar.addView(action, new LinearLayout.LayoutParams(WRAP_CONTENT, bar.dp(40)));
        bar.addView(icon(context, ".button.refresh", "rotate_cw", v -> refresh.run()),
                new LinearLayout.LayoutParams(bar.dp(40), bar.dp(40)));
        return bar;
    }

    static Button icon(Context context, String key, String resource, OnClickListener click) {
        Button button = action(context, key, click);
        String label = I18n.get(MusicHud.MOD_ID + key);
        var image = ImageUtils.getImageFromResource("/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/" + resource + ".png");
        if (image != null) {
            SpannableString icon = new SpannableString(" ");
            icon.setSpan(ImageUtils.getIconSpan(image), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            button.setText(icon);
            button.setTextSize(Theme.TEXT_SIZE_LARGE);
            button.setPadding(0, 0, 0, 0);
        }
        button.setContentDescription(label);
        Tooltip.attach(button, label);
        return button;
    }

    static Button action(Context context, String key, OnClickListener click) {
        Button button = new Button(context);
        button.setText(I18n.get(MusicHud.MOD_ID + key));
        button.setTextSize(Theme.TEXT_SIZE_NORMAL);
        button.setTextColor(Theme.PRIMARY_COLOR);
        button.setSingleLine(true);
        int pad = button.dp(10);
        InsetBackgroundFactory.builder().cornerRadius(button.dp(14)).inset(button.dp(1))
                .padding(new InsetBackgroundFactory.Padding(pad, 0, pad, 0))
                .build().applyBackgroundTo(button);
        button.setOnClickListener(click);
        return button;
    }

    static TextView text(Context context, int size, int color) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    static TextView status(Context context) {
        TextView status = text(context, Theme.TEXT_SIZE_NORMAL, Theme.SECONDARY_TEXT_COLOR);
        status.setPadding(status.dp(4), status.dp(6), status.dp(4), status.dp(6));
        status.setMaxLines(3);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setVisibility(GONE);
        return status;
    }

    static void status(TextView status, String message) {
        status.setText(message == null ? "" : message);
        Tooltip.attach(status, message);
        status.setVisibility(message == null || message.isBlank() ? GONE : VISIBLE);
    }
}
