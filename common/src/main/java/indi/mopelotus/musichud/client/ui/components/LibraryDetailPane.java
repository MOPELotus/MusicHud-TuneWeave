package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Keeps the same artwork, scroll position and actions when a detail page changes width. */
public abstract class LibraryDetailPane extends LinearLayout implements RouterContainer.RouteAware {
    private final FrameLayout body;
    private String artwork;
    private boolean routeActive;
    private final LinearLayout info;
    private final ScrollView details;
    private ScrollView trackScroll;
    private final FrameLayout tracks;
    private ProgressBar progress;
    private UrlImageView cover;
    private int lastCoverSize;
    private boolean wide;
    private boolean initialized;

    protected LibraryDetailPane(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(8), dp(12), dp(12), dp(8));
        body = new FrameLayout(context);
        tracks = new FrameLayout(context);
        info = new LinearLayout(context);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        info.setClickable(true);
        details = new ScrollView(context);
        details.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
    }

    protected void assemble(View back, View actions, UrlImageView image, TextView title, View stats,
                            TextView description, ScrollView scroll, ProgressBar loading) {
        Context context = getContext();
        addView(body, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        trackScroll = scroll;
        progress = loading;
        scroll.setClipToPadding(false);
        tracks.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        if (loading != null) {
            tracks.addView(loading, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        }
        body.addView(tracks, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        cover = image;
        info.addView(cover);
        title.setTextStyle(TextPaint.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout summary = new LinearLayout(context);
        summary.setOrientation(VERTICAL);
        summary.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var statsParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        statsParams.topMargin = dp(6);
        summary.addView(stats, statsParams);
        var descriptionParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        descriptionParams.topMargin = dp(10);
        summary.addView(description, descriptionParams);
        details.addView(summary, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(details);
        style(info, 12);
        body.addView(info);

        // Add the glass last so its backdrop samples the rows underneath. Only the
        // actions scroll on very narrow screens, leaving the back button reachable.
        LinearLayout bar = new LinearLayout(context);
        bar.setClickable(true);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(back, new LayoutParams(dp(40), dp(40)));
        HorizontalScrollView tools = new HorizontalScrollView(context);
        tools.setHorizontalScrollBarEnabled(false);
        tools.addView(actions, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        bar.addView(tools, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        style(bar, 2);
        body.addView(bar, new FrameLayout.LayoutParams(WRAP_CONTENT, dp(44), Gravity.TOP | Gravity.START));
    }

    protected TextView sectionLabel(String text) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextSize(Theme.TEXT_SIZE_LARGE);
        label.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setMaxWidth(dp(320));
        label.setPadding(dp(4), 0, dp(4), 0);
        return label;
    }

    protected void setArtwork(String url) {
        if (java.util.Objects.equals(url, artwork)) return;
        artwork = url;
        if (isAttachedToWindow()) syncArtwork();
    }

    @Override
    public void onRoutePushed() {
        routeActive = true;
        if (isAttachedToWindow()) syncArtwork();
    }

    @Override
    public void onRoutePopped() {
        routeActive = false;
        MinecraftBackgroundView.clearArtworkOverride(this);
    }

    private void syncArtwork() {
        if (!routeActive) return;
        MinecraftBackgroundView.setArtworkOverride(this, artwork);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncArtwork();
    }

    @Override
    protected void onDetachedFromWindow() {
        MinecraftBackgroundView.clearArtworkOverride(this);
        super.onDetachedFromWindow();
    }

    private void style(View view, int padding) {
        int gap = dp(padding);
        PanelStyle.applyDynamically(view, dp(16), new InsetBackgroundFactory.Padding(gap, gap, gap, gap),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        boolean side = width >= dp(680) && height >= dp(380);
        int size = side ? Math.min(dp(280), Math.max(dp(144), height - dp(244)))
                : Math.min(dp(96), Math.max(dp(48), Math.min(width / 5, height / 5)));
        if (cover != null && (!initialized || wide != side || size != lastCoverSize)) {
            initialized = true;
            wide = side;
            lastCoverSize = size;
            info.setOrientation(side ? VERTICAL : HORIZONTAL);
            int toolbarInset = dp(44) + dp(12);
            var panel = side ? new FrameLayout.LayoutParams(size + dp(24), MATCH_PARENT, Gravity.RIGHT)
                    : new FrameLayout.LayoutParams(MATCH_PARENT, size + dp(24));
            panel.topMargin = toolbarInset;
            info.setLayoutParams(panel);
            cover.setLayoutParams(new LayoutParams(size, size));
            var textParams = side ? new LayoutParams(MATCH_PARENT, 0, 1) : new LayoutParams(0, MATCH_PARENT, 1);
            textParams.setMargins(side ? 0 : dp(12), side ? dp(12) : 0, 0, 0);
            details.setLayoutParams(textParams);
            var listParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
            listParams.rightMargin = side ? size + dp(36) : 0;
            tracks.setLayoutParams(listParams);
            int top = toolbarInset + (side ? 0 : size + dp(36));
            trackScroll.setPadding(0, top, 0, 0);
            if (progress != null) {
                var progressParams = (FrameLayout.LayoutParams) progress.getLayoutParams();
                progressParams.topMargin = top / 2;
                progress.setLayoutParams(progressParams);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
