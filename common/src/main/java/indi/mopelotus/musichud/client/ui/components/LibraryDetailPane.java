package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Keeps the same artwork, scroll position and actions when a detail page changes width. */
abstract class LibraryDetailPane extends LinearLayout implements RouterContainer.RouteAware {
    private final FrameLayout body;
    private String artwork;
    private boolean routeActive;
    private final LinearLayout info;
    private final LinearLayout details;
    private final FrameLayout tracks;
    private final HorizontalScrollView tools;
    private UrlImageView cover;
    private int lastCoverSize;
    private boolean wide;
    private boolean initialized;

    LibraryDetailPane(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(8), dp(12), dp(12), dp(8));
        body = new FrameLayout(context);
        tracks = new FrameLayout(context);
        info = new LinearLayout(context);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        details = new LinearLayout(context);
        details.setOrientation(VERTICAL);
        tools = new HorizontalScrollView(context);
        tools.setHorizontalScrollBarEnabled(false);
        tools.setFillViewport(true);
    }

    protected void assemble(View back, View actions, UrlImageView image, TextView title, TextView description,
                            ScrollView scroll, ProgressBar progress) {
        Context context = getContext();
        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(back, new LayoutParams(dp(40), dp(36)));
        tools.addView(actions, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        bar.addView(tools, new LayoutParams(0, WRAP_CONTENT, 1));
        style(bar, 4);
        addView(bar, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var bodyParams = new LayoutParams(MATCH_PARENT, 0, 1);
        bodyParams.topMargin = dp(10);
        addView(body, bodyParams);

        cover = image;
        info.addView(cover);
        title.setTextStyle(TextPaint.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ScrollView summary = new ScrollView(context);
        summary.setVerticalScrollBarEnabled(false);
        summary.addView(description, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var summaryParams = new LayoutParams(MATCH_PARENT, 0, 1);
        summaryParams.topMargin = dp(6);
        details.addView(summary, summaryParams);
        info.addView(details);
        style(info, 12);
        tracks.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        tracks.addView(progress, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        body.addView(info);
        body.addView(tracks);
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
        if (artwork == null || artwork.isBlank()) MinecraftBackgroundView.clearArtworkOverride(this);
        else MinecraftBackgroundView.setArtworkOverride(this, artwork);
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
            info.setLayoutParams(side ? new FrameLayout.LayoutParams(size + dp(24), MATCH_PARENT, Gravity.RIGHT)
                    : new FrameLayout.LayoutParams(MATCH_PARENT, size + dp(24)));
            cover.setLayoutParams(new LayoutParams(size, size));
            var textParams = side ? new LayoutParams(MATCH_PARENT, 0, 1) : new LayoutParams(0, MATCH_PARENT, 1);
            textParams.setMargins(side ? 0 : dp(12), side ? dp(12) : 0, 0, 0);
            details.setLayoutParams(textParams);
            var listParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
            listParams.setMargins(0, side ? 0 : size + dp(34), side ? size + dp(36) : 0, 0);
            tracks.setLayoutParams(listParams);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
