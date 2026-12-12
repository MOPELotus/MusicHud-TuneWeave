package indi.mopelotus.musichud.client.ui.pages.account;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;

/** NetEase supplies a sparse list of dates. Do not synthesize requests for gaps. */
final class RecommendationCalendar {
    final LocalDate today;
    private final Set<LocalDate> history;
    private final NavigableSet<YearMonth> months = new TreeSet<>();
    private YearMonth month;

    RecommendationCalendar(LocalDate today, Collection<LocalDate> dates, LocalDate selected) {
        this.today = today;
        history = Set.copyOf(dates);
        months.add(YearMonth.from(today));
        for (LocalDate day : history) months.add(YearMonth.from(day));
        focus(selected);
    }

    boolean available(LocalDate day) { return today.equals(day) || history.contains(day); }
    boolean hasHistory() { return history.size() > (history.contains(today) ? 1 : 0); }
    void focus(LocalDate day) { month = YearMonth.from(day != null && available(day) ? day : today); }
    YearMonth month() { return month; }
    YearMonth adjacent(boolean forward) { return forward ? months.higher(month) : months.lower(month); }
    void move(boolean forward) {
        YearMonth next = adjacent(forward);
        if (next != null) month = next;
    }
    LocalDate firstCell() {
        LocalDate first = month.atDay(1);
        return first.minusDays(first.getDayOfWeek().getValue() - 1);
    }
}
