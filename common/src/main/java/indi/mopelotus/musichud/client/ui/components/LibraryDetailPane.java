package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.ui.layouts.MusicVirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud 7cd9e2fb MusicCollectionDetailView, shared by platform and local collections. */
public abstract class LibraryDetailPane extends FrameLayout implements RouterContainer.RouteAware {
    private static final int BAR_MARGIN = 12;
    private static final int BAR_CORNER_RADIUS = 16;
    private static final int PANEL_WIDTH_DP = 280;
    private static final int PANEL_PADDING_DP = 20;
    private static final int PANEL_MARGIN_DP = 12;
    private static final int PANEL_GAP_DP = 12;
    private static final int PANEL_WIDTH = PANEL_WIDTH_DP + PANEL_PADDING_DP * 2;
    private static final int LIST_RIGHT_INSET = PANEL_WIDTH + PANEL_MARGIN_DP + PANEL_GAP_DP;
    private final LinearLayout topBar;
    protected final ScrollView scrollView;
    protected final ProgressBar progressBar;
    protected final MusicVirtualizedListLayout tracksListView;
    private DetailFilter<MusicDetail> filter;
    private final DetailSearchBox search;
    private String emptyMessage;
    protected final TextView noMatches;
    protected final UrlImageView imageView;
    protected final TextView typeText;
    protected final MusicPlatformIcon platformIcon;
    protected final TextView nameView;
    protected final TextView musicTrackCountView;
    protected final TextView playedCountView;
    protected final LinearLayout statsRow;
    protected final TextView extraInfo;
    protected final int imageSize = dp(PANEL_WIDTH_DP);
    protected final LinearLayout actions;
    protected final InsetBackgroundFactory buttonBackgroundFactory;

    protected LibraryDetailPane(Context context) {
        super(context);

        // The list fills the page and scrolls underneath the floating bar, so it is added first.
        tracksListView = new MusicVirtualizedListLayout(context, this::createTrackItem, this::setItemEditingEnabled);
        tracksListView.setItemTransition(StagedLayoutTransition.standard());
        scrollView = new ScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scrollView.setClipToPadding(false);
        scrollView.addView(tracksListView, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                updateVirtualWindow());
        scrollView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateVirtualWindow());
        scrollView.post(this::updateVirtualWindow);
        LayoutParams params = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
        params.setMargins(dp(2), 0, dp(2), 0);
        addView(scrollView, params);

        noMatches = new TextView(context);
        noMatches.setText(I18n.get(MusicHud.MOD_ID + ".text.filterNoMatches"));
        noMatches.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        noMatches.setVisibility(GONE);
        LayoutParams params1 = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER);
        params1.setMargins(0, 0, dp(PANEL_WIDTH + PANEL_MARGIN_DP) / 2, 0);
        addView(noMatches, params1);
        filter = new DetailFilter<>(scrollView, tracksListView, DetailSearchIndex::track, this::displayTracks);

        progressBar = new ProgressBar(context);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        progressParams.setMargins(0, dp(32), dp(LIST_RIGHT_INSET), 0);
        addView(progressBar, progressParams);

        LinearLayout infoPanel = new LinearLayout(context);
        infoPanel.setOrientation(LinearLayout.VERTICAL);
        infoPanel.setPadding(dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP), dp(PANEL_PADDING_DP));
        PanelStyle.applyDynamically(infoPanel, dp(BAR_CORNER_RADIUS),
                new InsetBackgroundFactory.Padding(0, 0, 0, 0),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);

        imageView = new UrlImageView(context);
        imageView.setCornerRadius(dp(8));
        infoPanel.addView(imageView, new LinearLayout.LayoutParams(MATCH_PARENT, imageSize));

        nameView = new TextView(context);
        nameView.setTextSize(Theme.TEXT_SIZE_LARGE);
        nameView.setTextColor(Theme.NORMAL_TEXT_COLOR);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        nameParams.setMargins(0, dp(12), 0, 0);
        platformIcon = MusicPlatformIcon.wrapTitle(infoPanel, nameView, nameParams, 16);

        musicTrackCountView = createStatView(context);
        playedCountView = createStatView(context);
        statsRow = new LinearLayout(context);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setBaselineAligned(false);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statsRowParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        statsRowParams.setMargins(0, dp(6), 0, 0);
        infoPanel.addView(statsRow, statsRowParams);
        LinearLayout.LayoutParams musicTrackCountParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        musicTrackCountParams.setMargins(0, 0, dp(12), 0);
        statsRow.addView(musicTrackCountView, musicTrackCountParams);
        statsRow.addView(playedCountView, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        ScrollView extraInfoScroll = new ScrollView(context);
        extraInfoScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        LinearLayout.LayoutParams extraInfoScrollParams = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1);
        extraInfoScrollParams.setMargins(0, dp(12), 0, 0);
        infoPanel.addView(extraInfoScroll, extraInfoScrollParams);

        extraInfo = new TextView(context);
        extraInfo.setTextSize(Theme.TEXT_SIZE_NORMAL);
        extraInfo.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        extraInfoScroll.addView(extraInfo, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(dp(PANEL_WIDTH), MATCH_PARENT);
        panelParams.gravity = Gravity.TOP | Gravity.END;
        panelParams.setMargins(0, dp(64), dp(PANEL_MARGIN_DP), dp(PANEL_MARGIN_DP));
        addView(infoPanel, panelParams);

        topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setClickable(true);

        buttonBackgroundFactory = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(dp(1))
                .cornerRadius(dp(14))
                .build();
        {
            ImageButton backButton = new ImageButton(context);
            Tooltip.attach(backButton, I18n.get(MusicHud.MOD_ID + ".button.back"));
            Image backIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png");
            if (backIcon != null) {
                backButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                backButton.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), backIcon, dp(16), dp(16)));
            }
            backButton.setOnClickListener(view -> {
                RouterContainer routerContainer = RouterContainer.getInstance();
                if (routerContainer != null) {
                    routerContainer.popNavigate();
                }
            });
            buttonBackgroundFactory.applyBackgroundTo(backButton);
            actions.addView(backButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }

        typeText = new TextView(context);
        typeText.setTextSize(Theme.TEXT_SIZE_LARGE);
        typeText.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        typeText.setSingleLine();
        typeText.setEllipsize(TextUtils.TruncateAt.END);
        typeText.setMaxWidth(dp(320));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        titleParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(typeText, titleParams);

        {
            ImageButton refreshButton = new ImageButton(context);
            buttonBackgroundFactory.applyBackgroundTo(refreshButton);
            Tooltip.attach(refreshButton, I18n.get(MusicHud.MOD_ID + ".button.refresh"));
            refreshButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            Image refreshIcon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/rotate_cw.png");
            if (refreshIcon != null) {
                refreshButton.setImageDrawable(new InsetDrawable(
                        new ScaledImageDrawable(getContext().getResources(), refreshIcon, dp(12), dp(16)), dp(3)));
            }
            refreshButton.setOnClickListener(view -> refresh());
            actions.addView(refreshButton, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }

        topBar.addView(actions, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        search = new DetailSearchBox(context, query -> filter.setQuery(query));
        search.setMinimumWidth(dp(284));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(44));
        searchParams.setMargins(dp(8), 0, 0, 0);
        topBar.addView(search, searchParams);
        PanelStyle.applyDynamically(actions, dp(BAR_CORNER_RADIUS),
                new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        FrameLayout.LayoutParams topBarParams = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        topBarParams.gravity = Gravity.TOP;
        topBarParams.setMargins(0, dp(BAR_MARGIN), 0, dp(BAR_MARGIN));
        // Added last: its backdrop blur samples the content recorded underneath.
        addView(topBar, topBarParams);
    }

    protected abstract MusicListItem createTrackItem(ViewGroup parent);

    protected abstract void setItemEditingEnabled(MusicListItem item);

    protected abstract void refresh();

    protected final void replaceTracks(List<MusicDetail> tracks) {
        filter.replace(tracks);
    }

    protected final void disposeFilter() {
        filter.dispose();
    }

    /** Local lists survive a platform login. Retire the account-bound index before rebuilding them. */
    protected final void resetSearchForAccount() {
        filter.dispose();
        tracksListView.resetItems(List.of());
        search.restore("");
        filter = new DetailFilter<>(scrollView, tracksListView, DetailSearchIndex::track, this::displayTracks);
    }

    protected final void setEmptyMessage(String message) {
        emptyMessage = message;
        noMatches.setText(message == null ? I18n.get(MusicHud.MOD_ID + ".text.filterNoMatches") : message);
    }

    private void displayTracks(List<MusicDetail> tracks, boolean filterChanged) {
        noMatches.setVisibility(tracks.isEmpty() && (emptyMessage != null || !filter.query().isBlank()) ? VISIBLE : GONE);
        tracksListView.syncItems(tracks, filterChanged);
        updateVirtualWindow();
    }

    /**
     * The list inset equals the space the bar and the info panel occupy, which is only known after
     * measure for the bar. Applying it before laying children out keeps the first frame correct.
     */
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        int topInset = lp.topMargin + topBar.getMeasuredHeight() + lp.bottomMargin;
        int rightInset = dp(LIST_RIGHT_INSET);
        if (scrollView.getPaddingTop() != topInset || scrollView.getPaddingRight() != rightInset) {
            scrollView.setPadding(0, topInset, rightInset, 0);
        }
        super.onLayout(changed, left, top, right, bottom);
    }

    protected final void updateVirtualWindow() {
        int viewport = scrollView.getHeight();
        if (viewport <= 0) {
            return;
        }
        // The list is laid out below the bar, so shift the window up by that inset to keep the
        // content covered by the bar realized (it is what the bar's blur samples).
        tracksListView.updateWindow(scrollView.getScrollY() - scrollView.getPaddingTop(), viewport);
    }

    private TextView createStatView(Context context) {
        TextView view = new TextView(context);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        return view;
    }
}
