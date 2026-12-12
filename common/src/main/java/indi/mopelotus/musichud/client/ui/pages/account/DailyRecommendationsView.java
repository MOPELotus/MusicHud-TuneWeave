package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.layouts.ViewportListLayout;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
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
final class DailyRecommendationsView extends LinearLayout {
    private record Row(long occurrence, MusicDetail track) {}

    private final TuneWeaveClientService service = TuneWeaveClientService.getInstance();
    // Loading yesterday must not invalidate the date index, or vice versa.
    private final ScopedViewTasks dates = ClientViewTasks.create();
    private final ScopedViewTasks songs = ClientViewTasks.create();
    private static final int MAX_DAYS_PER_PAGE = 5;
    private int daysPerPage = MAX_DAYS_PER_PAGE;
    private int firstDay;
    private final LinearLayout choices;
    private final HorizontalScrollView rail;
    private List<LocalDate> available = List.of();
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
        scroll = new ClampingScrollView(context);
        var content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        AccountChrome.panel(content, 6);
        choices = new LinearLayout(context);
        choices.setGravity(Gravity.CENTER_VERTICAL);
        rail = AccountChrome.platformRail(choices);
        rail.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l == oldR - oldL || r <= l) return;
            // Reserve both paging controls and today, so switching pages does not move the dates.
            int count = Math.clamp((r - l - dp(156)) / dp(88) - 1, 1, MAX_DAYS_PER_PAGE);
            if (count == daysPerPage) return;
            int index = selected == null ? -1 : available.indexOf(selected);
            int anchor = index >= firstDay && index < firstDay + daysPerPage ? index : firstDay;
            daysPerPage = count;
            showDates(anchor - anchor % count);
        });
        content.addView(rail, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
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
        content.addView(list, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addView(AccountChrome.route(bar, scroll), new LayoutParams(MATCH_PARENT, 0, 1));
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
        reload();
    }

    @Override protected void onDetachedFromWindow() {
        dates.detach();
        songs.detach();
        super.onDetachedFromWindow();
    }

    private boolean current() {
        return dates.isCurrent() && songs.isCurrent() && service.defaultPlatform() == TuneWeavePlatform.NETEASE;
    }

    private void reload() {
        if (!current()) return;
        available = List.of();
        showDates(0);
        note.setVisibility(VISIBLE);
        note.setText(text("loadingDates"));
        dates.<List<LocalDate>>load(ignore -> service.loadRecommendationHistoryDates(), days -> {
            if (!current()) return;
            available = days;
            int index = selected == null ? 0 : Math.max(0, days.indexOf(selected));
            showDates(index - index % daysPerPage);
            note.setText(text("noDates"));
            note.setVisibility(days.isEmpty() ? VISIBLE : GONE);
            if (selected != null && !days.contains(selected)) select(null);
        }, error -> {
            if (!current()) return;
            note.setText(text(DailyRecommendationErrors.key(error, true)));
            if (selected != null) select(null);
        });
        select(selected);
    }

    private void showDates(int start) {
        firstDay = start;
        choices.removeAllViews();
        rail.setVisibility(available.isEmpty() ? GONE : VISIBLE);
        if (available.isEmpty()) return;
        addDay(null);
        if (start > 0) addPage("newer", start - daysPerPage);
        int end = Math.min(available.size(), start + daysPerPage);
        for (int i = start; i < end; i++) addDay(available.get(i));
        if (end < available.size()) addPage("older", end);
        rail.scrollTo(0, 0);
    }

    private void addPage(String key, int start) {
        Button button = new Button(getContext());
        button.setText(text(key));
        AccountChrome.styleButton(button, false);
        button.setOnClickListener(v -> {
            if (current() && start >= 0 && start < available.size()) showDates(start);
        });
        choices.addView(button, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
    }

    private void addDay(LocalDate date) {
        var tile = new DayTile(date);
        choices.addView(tile, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1));
    }

    private final class DayTile extends LinearLayout {
        private final LocalDate date;
        private final TextView caption;
        private final TextView number;

        DayTile(LocalDate date) {
            super(DailyRecommendationsView.this.getContext());
            this.date = date;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setFocusable(true);
            LocalDate day = date == null ? LocalDate.now(ZoneId.of("Asia/Shanghai")) : date;
            caption = label(getContext());
            caption.setText(date == null ? text("today") : text("weekday." + day.getDayOfWeek().getValue()));
            caption.setTextSize(Theme.TEXT_SIZE_NORMAL);
            number = label(getContext());
            number.setText(day.toString().substring(5).replace('-', '/'));
            number.setTextStyle(TextPaint.BOLD);
            number.setTextSize(Theme.TEXT_SIZE_LARGE);
            addView(caption, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            addView(number, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            setContentDescription(caption.getText() + " " + day);
            setOnClickListener(v -> { if (!Objects.equals(date, selected) || songs.failed()) select(date); });
            updateSelection();
        }

        void updateSelection() {
            boolean active = Objects.equals(date, selected);
            setSelected(active);
            caption.setTextColor(active ? Theme.EMPHASIZE_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR);
            number.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            InsetBackgroundFactory.builder().cornerRadius(dp(12)).inset(dp(2))
                    .strokeWidth(active ? dp(1) : 0).strokeColor(Theme.PRIMARY_COLOR)
                    .backgroundColor(active ? AccountChrome.ACCENT_STATES : Theme.GHOST_BUTTON_STATES)
                    .padding(new InsetBackgroundFactory.Padding(dp(16), dp(8), dp(16), dp(8)))
                    .build().applyBackgroundTo(this);
        }
    }

    private void select(LocalDate date) {
        if (!current()) return;
        selected = date;
        for (int i = 0; i < choices.getChildCount(); i++) {
            if (choices.getChildAt(i) instanceof DayTile tile) tile.updateSelection();
        }
        tracks = List.of();
        list.resetItems(List.of());
        scroll.scrollTo(0, 0);
        play.setVisibility(GONE);
        play.setEnabled(false);
        String title = date == null ? text("today") : date.toString();
        heading.setText(title);
        show(I18n.get(MusicHud.MOD_ID + ".text.loading"), false);
        songs.<List<MusicDetail>>load(ignore -> date == null ? service.loadDailyRecommendations()
                : service.loadRecommendationHistoryTracks(date), result -> {
            if (!current()) return;
            if (result.isEmpty()) {
                show(text("empty"), false);
                return;
            }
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

    private void show(String message, boolean failed) {
        status.setTextColor(failed ? Theme.PRIMARY_COLOR : Theme.NORMAL_TEXT_COLOR);
        status.setText(message);
        status.setVisibility(VISIBLE);
    }

    private void playAll() {
        if (!current() || !songs.canMutate() || tracks.isEmpty() || !play.isEnabled()) return;
        play.setEnabled(false);
        var ticket = songs.capture();
        var selection = tracks;
        new DailyQueueBatch(selection.size(), index -> MusicService.getInstance().submitMusicToQueue(
                selection.get(index), () -> songs.isCurrent(ticket)), MuiModApi::postToUiThread,
                () -> songs.isCurrent(ticket) && current(), this::finishBatch).start();
    }

    private void finishBatch(int sent) {
        play.setEnabled(true);
        if (sent == 0) show(I18n.get(MusicHud.MOD_ID + ".text.queueConnectionNotReady"), true);
        else show(I18n.get(MusicHud.MOD_ID + ".text.daily.sent", sent, tracks.size()), false);
    }
}
