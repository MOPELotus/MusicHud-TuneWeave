package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.TrackQueueBatch;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.layouts.ViewportListLayout;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import icyllis.modernui.view.MeasureSpec;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.resources.language.I18n;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A recommendation is an ordered set of occurrences, never a writable playlist. */
final class DailyRecommendationsView extends LinearLayout implements RouterContainer.RefreshesOnLogin {
    private record Row(long occurrence, MusicDetail track) {}

    private final TuneWeaveClientService service = TuneWeaveClientService.getInstance();
    // Loading yesterday must not invalidate the date index, or vice versa.
    private final ScopedViewTasks dates = ClientViewTasks.create();
    private final ScopedViewTasks songs = ClientViewTasks.create();
    private RecommendationCalendar calendar;
    private Object account;
    private Unregister loginChanges;
    private final ProgressBar progressBar;
    private final RecommendationCalendarView calendarView;
    private final FrameLayout route;
    private final FrameLayout overlay;
    private final ClampingScrollView calendarScroll;
    private final Button toggle;
    private boolean wide, open;
    private final ClampingScrollView scroll;
    private final Button play;
    private final TextView heading, note, status;
    private final ViewportListLayout<Row, MusicListItem> list;
    private List<MusicDetail> tracks = List.of();
    private LocalDate selected;

    DailyRecommendationsView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        var bar = AccountChrome.toolbar(context, text("title"), this::reload);
        toggle = new Button(context);
        AccountChrome.styleButton(toggle, true);
        toggle.setOnClickListener(v -> { open = !open; updateCalendar(); });
        bar.addView(toggle, bar.getChildCount() - 1, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        scroll = new ClampingScrollView(context);
        var content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        note = label(context);
        note.setPadding(dp(10), dp(8), dp(10), 0);
        note.setTextColor(Theme.NORMAL_TEXT_COLOR);
        content.addView(note, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(10), dp(12), dp(6), dp(8));
        heading = label(context);
        heading.setTextStyle(TextPaint.BOLD);
        heading.setTextSize(Theme.TEXT_SIZE_LARGE);
        heading.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        actions.addView(heading, new LayoutParams(0, WRAP_CONTENT, 1));
        play = new Button(context);
        play.setText(I18n.get(MusicHud.MOD_ID + ".button.playAll"));
        AccountChrome.styleButton(play, true);
        play.setOnClickListener(v -> playAll());
        actions.addView(play, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        content.addView(actions, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        status = label(context);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), dp(24), dp(8), dp(24));
        content.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        list = new ViewportListLayout<>(context, new VirtualizedListLayout.Adapter<Row, MusicListItem>() {
            public long idOf(Row row) { return row.occurrence(); }
            public MusicListItem createItem(ViewGroup parent) {
                return MusicListFactory.createItem(parent, view -> !current() || !songs.canMutate());
            }
            public void clearItem(MusicListItem view) { view.clearData(); view.setTag(null); }
            public long boundIdOf(MusicListItem view) { return view.getTag() instanceof Long id ? id : -1; }
            public void bindItem(MusicListItem view, Row row) {
                view.bindData(row.track());
                view.setTag(row.occurrence());
            }
        });
        list.setDefaultItemHeight(dp(72));
        list.setStaggerNewViews(true);
        content.addView(list, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var host = new FrameLayout(context);
        route = AccountChrome.route(bar, scroll);
        progressBar = new ProgressBar(context);
        progressBar.setIndeterminate(true);
        route.addView(progressBar, 1, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
        host.addView(route, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        overlay = new FrameLayout(context);
        overlay.setBackground(new icyllis.modernui.graphics.drawable.ColorDrawable(0x66000000));
        overlay.setOnClickListener(v -> { open = false; updateCalendar(); });
        host.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        calendarScroll = new ClampingScrollView(context);
        calendarView = new RecommendationCalendarView(context, this::pickDate);
        calendarScroll.addView(calendarView, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        var lp = new FrameLayout.LayoutParams(dp(318), WRAP_CONTENT, Gravity.RIGHT | Gravity.TOP);
        lp.setMargins(0, dp(68), 0, dp(12));
        host.addView(calendarScroll, lp);
        addView(host, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        updateCalendar();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        boolean side = width >= dp(768) && MeasureSpec.getSize(heightSpec) >= dp(472);
        if (wide != side) {
            wide = side;
            updateCalendar();
        }
        var params = (FrameLayout.LayoutParams) calendarScroll.getLayoutParams();
        params.width = Math.min(dp(318), width);
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Intermediate measurements can be wider than the final pane.
        if (wide) open = false;
    }

    private void updateCalendar() {
        boolean available = calendar != null && calendar.hasHistory();
        toggle.setVisibility(available && !wide ? VISIBLE : GONE);
        overlay.setVisibility(available && !wide && open ? VISIBLE : GONE);
        scroll.setVisibility(available && !wide && open ? INVISIBLE : VISIBLE);
        calendarScroll.setVisibility(available && (wide || open) ? VISIBLE : GONE);
        var params = (FrameLayout.LayoutParams) route.getLayoutParams();
        int margin = available && wide ? dp(330) : 0;
        if (params.rightMargin != margin) {
            params.rightMargin = margin;
            route.setLayoutParams(params);
        }
        calendarScroll.scrollTo(0, 0);
    }

    private static String text(String key) { return I18n.get(MusicHud.MOD_ID + ".text.daily." + key); }

    private static TextView label(Context context) {
        var label = new TextView(context);
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        label.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        return label;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        dates.attach();
        songs.attach();
        loginChanges = ClientViewTasks.refreshOnLogin(songs, this::reload);
        reload();
    }

    @Override protected void onDetachedFromWindow() {
        dates.detach();
        songs.detach();
        if (loginChanges != null) {
            loginChanges.unregister();
            loginChanges = null;
        }
        super.onDetachedFromWindow();
    }

    private boolean current() {
        return dates.isCurrent() && songs.isCurrent() && service.defaultPlatform() == TuneWeavePlatform.NETEASE;
    }

    private void reload() {
        if (songs.capture() == null) return;
        if (!songs.isCurrent() || !dates.isCurrent()) {
            songs.attach();
            dates.attach();
        }
        if (account != songs.capture().account()) {
            account = songs.capture().account();
            calendar = null;
            selected = null;
        }
        open = false;
        updateCalendar();
        if (!current()) {
            clearTracks();
            heading.setText("");
            note.setVisibility(GONE);
            show(text("login"), true);
            return;
        }
        note.setVisibility(VISIBLE);
        note.setText(text("loadingDates"));
        dates.<List<LocalDate>>load(ignore -> service.loadRecommendationHistoryDates(), days -> {
            if (!current()) return;
            calendar = new RecommendationCalendar(LocalDate.now(ZoneId.of("Asia/Shanghai")), days, selected);
            calendarView.bind(calendar, selected);
            updateCalendar();
            note.setText(text("noDates"));
            note.setVisibility(calendar.hasHistory() ? GONE : VISIBLE);
            if (selected != null && (!calendar.available(selected) || selected.equals(calendar.today))) select(null);
        }, error -> {
            if (!current()) return;
            calendar = null;
            updateCalendar();
            note.setText(text(DailyRecommendationErrors.key(error, true)));
            if (selected != null) select(null);
        });
        select(selected);
    }

    private void pickDate(LocalDate date) {
        if (!current() || calendar == null || !calendar.hasHistory()
                || (date != null && !calendar.available(date))) return;
        open = false;
        updateCalendar();
        if (!Objects.equals(selected, date) || songs.failed()) select(date);
        else calendarView.bind(calendar, date);
    }

    private void select(LocalDate date) {
        if (!current()) return;
        selected = date;
        if (calendar != null) calendarView.bind(calendar, selected);
        toggle.setText((date == null ? text("today") : date.toString().substring(5).replace('-', '/')) + "  ▾");
        toggle.setContentDescription(text("calendar"));
        clearTracks();
        String title = date == null ? text("today") : date.toString();
        heading.setText(title);
        status.setVisibility(GONE);
        progressBar.setVisibility(VISIBLE);
        songs.<List<MusicDetail>>load(ignore -> date == null ? service.loadDailyRecommendations()
                : service.loadRecommendationHistoryTracks(date), result -> {
            if (!current()) return;
            if (result.isEmpty()) {
                show(text("empty"), false);
                return;
            }
            progressBar.setVisibility(GONE);
            tracks = List.copyOf(result);
            heading.setText(title + "  ·  " + I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.trackCount")
                    .replace("{}", Integer.toString(result.size())));
            play.setVisibility(VISIBLE);
            play.setEnabled(true);
            status.setVisibility(GONE);
            list.resetItems(IntStream.range(0, result.size()).mapToObj(i -> new Row(i, result.get(i))).toList());
        }, error -> {
            if (current()) show(text(DailyRecommendationErrors.key(error, false)), true);
        });
    }

    private void clearTracks() {
        tracks = List.of();
        list.resetItems(List.of());
        scroll.scrollTo(0, 0);
        play.setVisibility(GONE);
        play.setEnabled(false);
    }

    private void show(String message, boolean failed) {
        progressBar.setVisibility(GONE);
        status.setTextColor(failed ? Theme.PRIMARY_COLOR : Theme.NORMAL_TEXT_COLOR);
        status.setText(message);
        status.setVisibility(VISIBLE);
    }

    private void playAll() {
        if (!current() || !songs.canMutate() || tracks.isEmpty() || !play.isEnabled()) return;
        play.setEnabled(false);
        status.setVisibility(GONE);
        var ticket = songs.capture();
        var selection = tracks;
        TrackQueueBatch.play(selection.size(), selection::get, () -> songs.isCurrent(ticket) && current(), result -> {
            play.setEnabled(true);
            if (!result.expired()) show(result.message(selection.size()), result.hasErrors());
        });
    }
}
