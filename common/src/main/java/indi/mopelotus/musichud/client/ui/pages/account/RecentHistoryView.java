package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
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

/** The history overlay follows the platform's advertised record types. */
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

    RecentHistoryView(Context context, TuneWeavePlatform platform, List<TuneWeaveRecentHistory.Kind> kinds) {
        super(context);
        this.platform = platform;
        this.kinds = List.copyOf(kinds);
        pager = new ViewPager(context);
        pager.setFocusableInTouchMode(true);
        pager.setKeyboardNavigationCluster(true);
        pager.setAdapter(adapter);
        addView(pager, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        topBar = AccountChrome.toolbar(context, I18n.get(MusicHud.MOD_ID + ".text.history.title"), () -> {
            HistoryPage page = adapter.getPage(pager.getCurrentItem());
            if (page != null) page.reload();
        });
        SegmentedBar tabs = new SegmentedBar(context);
        for (var kind : kinds) {
            String icon = switch (kind) {
                case TRACKS -> "audio_lines.png";
                case ALBUMS -> "disc_album.png";
                case PLAYLISTS -> "list_music.png";
            };
            tabs.addItem(new SegmentedBar.Item(kind.path(), null, AccountChrome.ICONS + icon,
                    I18n.get(MusicHud.MOD_ID + ".text.history." + kind.path())));
        }
        topBar.addView(tabs, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        tabs.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override public void onPageSelected(int position) { tabs.setSelectedIndex(position, true); }
        });
        var params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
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
            return I18n.get(MusicHud.MOD_ID + ".text.history." + kinds.get(position).path());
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
            ClampingScrollView scrollView = new ClampingScrollView(context);
            scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            addView(scrollView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
            content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            scrollView.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            progressBar = new ProgressBar(context);
            progressBar.setIndeterminate(true);
            LayoutParams progressParams = new LayoutParams(dp(48), dp(48));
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
            message.addView(status, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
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
                @Override public void onViewDetachedFromWindow(View v) { reveals.clear(); tasks.detach(); }
            });
        }

        void setContentInset(int inset) {
            content.setPadding(0, inset, 0, dp(12));
        }

        void reload() {
            if (!tasks.isCurrent()) return;
            reveals.clear();
            content.removeAllViews();
            cached = null;
            message.setVisibility(GONE);
            progressBar.setVisibility(VISIBLE);
            tasks.load(ignored -> TuneWeaveClientService.getInstance().loadRecentHistory(platform, kind), this::render, error -> {
                progressBar.setVisibility(GONE);
                message.setVisibility(VISIBLE);
                retry.setVisibility(VISIBLE);
                String key = error instanceof TuneWeaveException problem ? switch (problem.getCode()) {
                    case "authentication_required" -> "loginRequired";
                    case "capability_not_supported" -> "unsupported";
                    case "permission_denied" -> "permissionDenied";
                    case "rate_limited" -> "rateLimited";
                    default -> "failed";
                } : "failed";
                status.setText(text(".text.history." + key));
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
            content.removeAllViews();
            var token = tasks.capture();
            WaterfallLayout waterfall = new WaterfallLayout(getContext());
            waterfall.setRowMinWidth(dp(174));
            if (kind != TuneWeaveRecentHistory.Kind.TRACKS) {
                content.addView(waterfall, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            }
            var rowsToReveal = new ArrayList<View>(history.entries().size());
            // Preserve repeated plays of the same resource as separate history entries.
            for (var entry : history.entries()) {
                if (entry.resource() instanceof MusicDetail track) {
                    MusicListItem row = MusicListFactory.createItem(this, ignored -> !tasks.isCurrent(token));
                    row.setShowPusherInfo(false);
                    row.bindData(track);
                    row.setPlayRecordTime(entry.playedAt());
                    TextView device = label(entry.device() == null ? "" : entry.device().displayName());
                    if (entry.playedAt() == null) device.setText(text(".text.history.unknownTime") + " " + device.getText());
                    device.setSingleLine(true);
                    device.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
                    device.setMaxWidth(dp(144));
                    device.setPadding(dp(8), 0, 0, 0);
                    row.getInfoRow().addView(device);
                    row.setTooltipText(metadata(entry));
                    content.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                    rowsToReveal.add(row);
                } else if (entry.resource() instanceof MusicCollection collection) {
                    LinearLayout item = new LinearLayout(getContext());
                    item.setOrientation(LinearLayout.VERTICAL);
                    item.addView(new MusicCollectionCard(getContext(), collection));
                    TextView details = label(metadata(entry));
                    details.setMaxWidth(dp(164));
                    details.setMaxLines(2);
                    details.setPadding(dp(6), dp(4), dp(6), dp(12));
                    details.setTooltipText(metadata(entry));
                    item.addView(details, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                    waterfall.addView(item);
                    rowsToReveal.add(item);
                }
            }
            reveals.queue(rowsToReveal);
            reveals.flushIfShown(this);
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
