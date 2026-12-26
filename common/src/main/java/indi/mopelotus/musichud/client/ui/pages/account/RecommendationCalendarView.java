package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.util.ColorStateList;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.*;

final class RecommendationCalendarView extends LinearLayout {
    private final TextView month;
    private final Button previous, next;
    private final Button[] cells = new Button[42];
    private final Consumer<LocalDate> pick;
    private RecommendationCalendar model;
    private LocalDate selected;

    RecommendationCalendarView(Context context, Consumer<LocalDate> pick) {
        super(context);
        this.pick = pick;
        setOrientation(VERTICAL);
        setClickable(true);
        AccountChrome.panel(this, 12);
        LinearLayout header = row();
        month = new TextView(context);
        month.setTextSize(Theme.TEXT_SIZE_LARGER);
        month.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        month.setTextStyle(TextPaint.BOLD);
        month.setPadding(dp(8), 0, 0, 0);
        header.addView(month, new LayoutParams(0, WRAP_CONTENT, 1));
        previous = arrow(header, false);
        next = arrow(header, true);
        LinearLayout days = row();
        for (int i = 1; i <= 7; i++) {
            TextView day = new TextView(context);
            day.setText(text("weekday." + i));
            day.setTextSize(Theme.TEXT_SIZE_NORMAL);
            day.setTextColor(Theme.NORMAL_TEXT_COLOR);
            day.setGravity(Gravity.CENTER);
            days.addView(day, new LayoutParams(0, dp(36), 1));
        }
        for (int i = 0; i < cells.length; i++) {
            if (i % 7 == 0) days = row();
            Button cell = cells[i] = new Button(context);
            cell.setTextSize(Theme.TEXT_SIZE_LARGE);
            cell.setGravity(Gravity.CENTER);
            cell.setSingleLine(true);
            cell.setOnClickListener(v -> choose((LocalDate) v.getTag()));
            days.addView(cell, new LayoutParams(0, dp(40), 1));
        }
        Button today = new Button(context);
        today.setText(text("today"));
        AccountChrome.styleButton(today, true);
        today.setOnClickListener(v -> choose(model.today));
        LayoutParams lp = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        lp.topMargin = dp(8);
        addView(today, lp);
    }

    private LinearLayout row() {
        var row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return row;
    }

    private Button arrow(LinearLayout row, boolean forward) {
        Button button = new Button(getContext());
        AccountChrome.styleButton(button, false);
        button.setText(forward ? "›" : "‹");
        button.setTextSize(Theme.TEXT_SIZE_LARGER);
        String description = text(forward ? "newer" : "older");
        Tooltip.attach(button, description);
        button.setContentDescription(description);
        button.setOnClickListener(v -> { model.move(forward); render(); });
        row.addView(button, new LayoutParams(dp(40), dp(40)));
        return button;
    }

    private String text(String key) { return I18n.get(MusicHud.MOD_ID + ".text.daily." + key); }

    void bind(RecommendationCalendar model, LocalDate date) {
        this.model = model;
        selected = date == null ? model.today : date;
        model.focus(selected);
        render();
    }

    private void choose(LocalDate date) {
        if (model.available(date)) pick.accept(date.equals(model.today) ? null : date);
    }

    private void render() {
        YearMonth visible = model.month();
        month.setText(I18n.get(MusicHud.MOD_ID + ".text.daily.month", visible.getYear(), visible.getMonthValue()));
        previous.setEnabled(model.adjacent(false) != null);
        next.setEnabled(model.adjacent(true) != null);
        previous.setAlpha(previous.isEnabled() ? 1f : 0.3f);
        next.setAlpha(next.isEnabled() ? 1f : 0.3f);
        LocalDate date = model.firstCell();
        for (Button cell : cells) {
            boolean active = date.equals(selected);
            boolean today = date.equals(model.today);
            boolean enabled = model.available(date);
            cell.setTag(date);
            cell.setText(Integer.toString(date.getDayOfMonth()));
            cell.setContentDescription(date.toString());
            cell.setEnabled(enabled);
            cell.setSelected(active);
            cell.setTextColor(active ? 0xFF302326 : today ? Theme.PRIMARY_COLOR : Theme.EMPHASIZE_TEXT_COLOR);
            boolean inMonth = visible.equals(YearMonth.from(date));
            cell.setAlpha(enabled ? (inMonth || active || today ? 1f : 0.55f) : (inMonth ? 0.32f : 0.14f));
            InsetBackgroundFactory.builder().inset(dp(3)).cornerRadius(dp(18))
                    .strokeWidth(today && !active ? dp(1) : 0).strokeColor(Theme.PRIMARY_COLOR)
                    .backgroundColor(active ? ColorStateList.valueOf(Theme.PRIMARY_COLOR) : Theme.GHOST_BUTTON_STATES)
                    .build().applyBackgroundTo(cell);
            date = date.plusDays(1);
        }
    }
}
