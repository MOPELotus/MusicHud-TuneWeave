package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.client.utils.ui.StaggeredRevealQueue;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicCollection;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRecentHistory;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionCard;
import indi.mopelotus.musichud.client.ui.components.WaterfallLayout;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import lombok.NonNull;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud Beta 1 PlayHistoryView (LGPL-3.0), shared by capability-backed platforms. */
public class RecentHistoryView extends FrameLayout {
    private final TuneWeavePlatform platform;
    private final List<TuneWeaveRecentHistory.Kind> kinds;
    private final ViewPager pager;
    private final LinearLayout topBar;
    private final HistoryPagerAdapter adapter = new HistoryPagerAdapter();

    public RecentHistoryView(Context context, TuneWeavePlatform platform) {
        this(context, platform, List.of(TuneWeaveRecentHistory.Kind.values()));
    }

    static List<TuneWeaveRecentHistory.Kind> supportedKinds(Set<String> capabilities) {
        return java.util.Arrays.stream(TuneWeaveRecentHistory.Kind.values())
                .filter(kind -> capabilities.contains(switch (kind) {
                    case TRACKS -> "recent_track_history";
                    case ALBUMS -> "recent_album_history";
                    case PLAYLISTS -> "recent_playlist_history";
                })).toList();
    }

    private static String tabKey(TuneWeaveRecentHistory.Kind kind) {
        return switch (kind) {
            case TRACKS -> "track";
            case ALBUMS -> "album";
            case PLAYLISTS -> "playlist";
        };
    }

    static String errorDetailKey(RuntimeException error) {
        if (error instanceof TuneWeaveException problem) {
            String code = problem.getCode();
            if ("authentication_required".equals(code) || problem.getStatusCode() == 401) return "loginRequired";
            if ("capability_not_supported".equals(code) || problem.getStatusCode() == 404) return "unsupported";
            if ("permission_denied".equals(code) || problem.getStatusCode() == 403) return "permissionDenied";
            if ("rate_limited".equals(code) || problem.getStatusCode() == 429) return "rateLimited";
        }
        return "failed";
    }

    RecentHistoryView(Context context, TuneWeavePlatform platform, List<TuneWeaveRecentHistory.Kind> kinds) {
        super(context);
        this.platform = platform;
        this.kinds = List.copyOf(kinds);
        pager = new ViewPager(context);
        pager.setFocusableInTouchMode(true);
        pager.setKeyboardNavigationCluster(true);
        pager.setAdapter(adapter);
        addView(pager, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setClickable(true);
        PanelStyle.applyDynamically(topBar, dp(16),
                new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        InsetBackgroundFactory buttonBackground = InsetBackgroundFactory.builder()
                .inset(dp(1)).cornerRadius(dp(14)).build();
        ImageButton back = new ImageButton(context);
        Tooltip.attach(back, I18n.get(MusicHud.MOD_ID + ".button.back"));
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image backIcon = ImageUtils.getImageFromResource(AccountChrome.ICONS + "arrow_left.png");
        if (backIcon != null) back.setImageDrawable(new ScaledImageDrawable(context.getResources(), backIcon, dp(16), dp(16)));
        back.setOnClickListener(v -> {
            var router = indi.mopelotus.musichud.client.ui.components.RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        });
        buttonBackground.applyBackgroundTo(back);
        topBar.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView title = new TextView(context);
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(I18n.get(MusicHud.MOD_ID + ".button.history"));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        titleParams.setMargins(dp(4), 0, dp(4), 0);
        topBar.addView(title, titleParams);

        ImageButton refresh = new ImageButton(context);
        buttonBackground.applyBackgroundTo(refresh);
        Tooltip.attach(refresh, I18n.get(MusicHud.MOD_ID + ".button.refresh"));
        refresh.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image refreshIcon = ImageUtils.getImageFromResource(AccountChrome.ICONS + "rotate_cw.png");
        if (refreshIcon != null) refresh.setImageDrawable(new InsetDrawable(
                new ScaledImageDrawable(context.getResources(), refreshIcon, dp(12), dp(16)), dp(3)));
        refresh.setOnClickListener(v -> {
            HistoryPage page = adapter.getPage(pager.getCurrentItem());
            if (page != null) page.reload();
        });
        topBar.addView(refresh, new LinearLayout.LayoutParams(dp(40), dp(40)));

        View divider = new View(context);
        ShapeDrawable dividerBackground = new ShapeDrawable();
        dividerBackground.setShape(ShapeDrawable.VLINE);
        dividerBackground.setSize(dp(1), dp(1));
        dividerBackground.setColor(Theme.DIVIDER_COLOR);
        divider.setBackground(dividerBackground);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(dp(1), MATCH_PARENT);
        dividerParams.setMargins(dp(2), dp(8), dp(2), dp(8));
        topBar.addView(divider, dividerParams);

        SegmentedBar tabs = new SegmentedBar(context);
        for (var kind : kinds) {
            String icon = switch (kind) {
                case TRACKS -> "eighth_note.png";
                case ALBUMS -> "disc_album.png";
                case PLAYLISTS -> "list_music.png";
            };
            String key = tabKey(kind);
            tabs.addItem(new SegmentedBar.Item(key, null, AccountChrome.ICONS + icon,
                    I18n.get(MusicHud.MOD_ID + ".text.history." + key)));
        }
        topBar.addView(tabs, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        tabs.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override public void onPageSelected(int position) {
                tabs.setSelectedIndex(position, true);
                adapter.select(position);
            }
        });
        adapter.select(Math.max(0, pager.getCurrentItem()));
        var params = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP);
        params.setMargins(0, dp(12), 0, dp(12));
        // Paint last so the glass samples the page rather than obscuring the first row.
        addView(topBar, params);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        LayoutParams lp = (LayoutParams) topBar.getLayoutParams();
        adapter.setContentInset(lp.topMargin + topBar.getMeasuredHeight() + lp.bottomMargin);
        super.onLayout(changed, left, top, right, bottom);
    }

    private class HistoryPagerAdapter extends PagerAdapter {
        private final Map<Integer, HistoryPage> pages = new HashMap<>();
        private int contentInset;
        private int selectedPosition;

        void select(int position) {
            selectedPosition = position;
            pages.forEach((index, page) -> page.setPageSelected(index == position));
        }

        void setContentInset(int inset) {
            if (inset == contentInset) return;
            contentInset = inset;
            pages.values().forEach(page -> page.setContentInset(inset));
        }

        @Override public int getCount() { return kinds.size(); }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            HistoryPage page = new HistoryPage(container.getContext(), platform, kinds.get(position));
            page.setContentInset(contentInset);
            page.setPageSelected(position == selectedPosition);
            pages.put(position, page);
            container.addView(page, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            return page;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            pages.remove(position);
            if (object instanceof View view) {
                container.removeView(view);
            }
        }

        HistoryPage getPage(int position) {
            return pages.get(position);
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }

        @Override
        public CharSequence getPageTitle(int position) {
            return I18n.get(MusicHud.MOD_ID + ".text.history." + tabKey(kinds.get(position)));
        }
    }

    /**
     * One tab page. Loads its record list lazily on first attach and renders it into a
     * scrolling column.
     */
    private static class HistoryPage extends FrameLayout {
        private final ScopedViewTasks tasks = ClientViewTasks.create();
        private final TuneWeavePlatform platform;
        private final TuneWeaveRecentHistory.Kind kind;
        private final LinearLayout content;
        private final ClampingScrollView scrollView;
        private final VirtualizedListLayout<TrackEntry, MusicListItem> trackList;
        private final java.util.IdentityHashMap<MusicListItem, Long> boundIds = new java.util.IdentityHashMap<>();
        private boolean selected;
        private boolean trackRevealPending;
        private record TrackEntry(long id, TuneWeaveRecentHistory.Entry<?> record) {}
        private final StaggeredRevealQueue reveals = new StaggeredRevealQueue();
        private final ProgressBar progressBar;
        private final LinearLayout message;
        private final TextView status;
        private final Button retry;
        private TuneWeaveRecentHistory cached;
        private Object cachedAccount;
        private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault());

        HistoryPage(Context context, TuneWeavePlatform platform, TuneWeaveRecentHistory.Kind kind) {
            super(context);
            this.platform = platform;
            this.kind = kind;
            scrollView = new ClampingScrollView(context);
            scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            scrollView.setClipToPadding(false);
            addView(scrollView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
            content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            scrollView.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            if (kind == TuneWeaveRecentHistory.Kind.TRACKS) {
                trackList = new VirtualizedListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
                    public long idOf(TrackEntry entry) { return entry.id(); }
                    public MusicListItem createItem(ViewGroup parent) {
                        MusicListItem row = MusicListFactory.createItem(parent, ignored -> !tasks.isCurrent());
                        row.setShowPusherInfo(false);
                        TextView device = label("");
                        device.setSingleLine(true);
                        device.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
                        device.setMaxWidth(dp(144));
                        device.setPadding(dp(8), 0, 0, 0);
                        row.getInfoRow().addView(device);
                        return row;
                    }
                    public void clearItem(MusicListItem row) { boundIds.remove(row); row.clearData(); }
                    public void bindItem(MusicListItem row, TrackEntry entry) {
                        boundIds.put(row, entry.id());
                        row.bindData((MusicDetail) entry.record().resource());
                        row.setPlayRecordTime(entry.record().playedAt());
                        TextView device = (TextView) row.getInfoRow().getChildAt(row.getInfoRow().getChildCount() - 1);
                        String name = entry.record().device() == null ? "" : entry.record().device().displayName();
                        device.setText(entry.record().playedAt() == null ? text(".text.history.unknownTime") + " " + name : name);
                        Tooltip.attach(row, metadata(entry.record()));
                    }
                    public long boundIdOf(MusicListItem row) { return boundIds.getOrDefault(row, -1L); }
                });
                trackList.setDefaultItemHeight(dp(72));
                content.addView(trackList, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                scrollView.setOnScrollChangeListener((v, x, y, ox, oy) -> updateVirtualWindow());
                scrollView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateVirtualWindow());
                scrollView.post(this::updateVirtualWindow);
            } else trackList = null;

            progressBar = new ProgressBar(context);
            progressBar.setIndeterminate(true);
            LayoutParams progressParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            progressParams.gravity = Gravity.CENTER;
            addView(progressBar, progressParams);

            message = new LinearLayout(context);
            message.setOrientation(LinearLayout.VERTICAL);
            message.setGravity(Gravity.CENTER);
            message.setVisibility(GONE);
            LayoutParams messageParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            messageParams.gravity = Gravity.CENTER;
            addView(message, messageParams);
            status = label("");
            status.setTextAlignment(TEXT_ALIGNMENT_CENTER);
            message.addView(status, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            retry = new Button(context);
            retry.setText(text(".button.retry"));
            AccountChrome.styleButton(retry, true);
            retry.setOnClickListener(v -> reload());
            message.addView(retry, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

            addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    tasks.attach();
                    if (cached != null && cachedAccount == MusicEntityCache.captureGeneration()) render(cached);
                    else reload();
                }
                @Override public void onViewDetachedFromWindow(View v) {
                    reveals.clear();
                    boundIds.clear();
                    tasks.detach();
                }
            });
        }

        void setContentInset(int inset) {
            if (scrollView.getPaddingTop() != inset) {
                scrollView.setPadding(0, inset, 0, 0);
                if (trackList != null) scrollView.post(this::updateVirtualWindow);
            }
        }

        void setPageSelected(boolean selected) {
            this.selected = selected;
            if (selected) {
                if (trackList != null) scrollView.post(this::updateVirtualWindow);
                else reveals.flushIfShown(this);
            }
        }

        @Override protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (visibility != VISIBLE || scrollView == null) return;
            if (trackList != null) scrollView.post(this::updateVirtualWindow);
            else if (selected) reveals.flushIfShown(this);
        }

        private void updateVirtualWindow() {
            if (trackList == null || scrollView.getHeight() <= 0) return;
            trackList.updateWindow(scrollView.getScrollY() - scrollView.getPaddingTop(), scrollView.getHeight());
            if (!trackRevealPending || !selected || !isShown() || trackList.getChildCount() == 0) return;
            trackRevealPending = false;
            trackList.setAlpha(1f);
            trackList.setStaggerNewViews(true);
            trackList.staggerReveal();
        }

        void reload() {
            if (!tasks.isCurrent()) return;
            reveals.clear();
            if (trackList != null) {
                trackList.setStaggerNewViews(false);
                boundIds.clear();
                trackList.resetItems(List.of());
                trackList.setAlpha(0f);
            } else content.removeAllViews();
            trackRevealPending = false;
            cached = null;
            message.setVisibility(GONE);
            progressBar.setVisibility(VISIBLE);
            tasks.load(ignored -> TuneWeaveClientService.getInstance().loadRecentHistory(platform, kind), this::render, error -> {
                progressBar.setVisibility(GONE);
                message.setVisibility(VISIBLE);
                retry.setVisibility(VISIBLE);
                String detail = text(".text.history." + errorDetailKey(error));
                status.setText(text(".text.historyLoadError") + (detail.isBlank() ? "" : "\n" + detail));
            });
        }

        private void render(TuneWeaveRecentHistory history) {
            cached = history;
            cachedAccount = MusicEntityCache.captureGeneration();
            progressBar.setVisibility(GONE);
            retry.setVisibility(GONE);
            message.setVisibility(history.entries().isEmpty() ? VISIBLE : GONE);
            status.setText(text(".text.history.empty"));
            reveals.clear();
            if (trackList != null) {
                var entries = new ArrayList<TrackEntry>(history.entries().size());
                long id = 0;
                for (var entry : history.entries()) entries.add(new TrackEntry(id++, entry));
                boundIds.clear();
                trackList.setAlpha(0f);
                trackList.setStaggerNewViews(false);
                trackList.resetItems(entries);
                trackRevealPending = !entries.isEmpty();
                scrollView.post(this::updateVirtualWindow);
                return;
            }
            content.removeAllViews();
            WaterfallLayout waterfall = new WaterfallLayout(getContext());
            waterfall.setRowMinWidth(dp(200 + 14));
            var rowsToReveal = new ArrayList<View>(history.entries().size());
            // Preserve repeated plays of the same resource as separate history entries.
            for (var entry : history.entries()) {
                if (entry.resource() instanceof MusicCollection collection) {
                    LinearLayout item = new LinearLayout(getContext());
                    item.setOrientation(LinearLayout.VERTICAL);
                    item.addView(new MusicCollectionCard(getContext(), collection,
                            indi.mopelotus.musichud.beans.music.PusherInfo.EMPTY, dp(200)));
                    TextView details = label(metadata(entry));
                    details.setMaxWidth(dp(200));
                    details.setMaxLines(2);
                    details.setPadding(dp(6), dp(4), dp(6), dp(12));
                    Tooltip.attach(details, metadata(entry));
                    item.addView(details, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                    waterfall.addView(item);
                    rowsToReveal.add(item);
                }
            }
            if (rowsToReveal.isEmpty()) {
                message.setVisibility(VISIBLE);
                return;
            }
            content.addView(waterfall, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            reveals.queue(rowsToReveal);
            if (selected) reveals.flushIfShown(this);
        }

        private String metadata(TuneWeaveRecentHistory.Entry<?> entry) {
            String time = entry.playedAt() == null ? text(".text.history.unknownTime") : TIME.format(entry.playedAt());
            String device = entry.device() == null ? "" : entry.device().displayName();
            return time + (device.isBlank() ? "" : " · " + device);
        }
        private TextView label(String value) {
            TextView view = new TextView(getContext());
            view.setText(value);
            view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            view.setTextSize(Theme.TEXT_SIZE_NORMAL);
            return view;
        }
        private static String text(String key) { return I18n.get(MusicHud.MOD_ID + key); }
    }
}
