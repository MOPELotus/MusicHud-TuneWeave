package indi.mopelotus.musichud.client.ui.pages.account;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecommendationCalendarTest {
    private final LocalDate today = LocalDate.of(2026, 1, 1);
    @Test void gapsAndDuplicatesAreNotInventedAsPlayableDates() {
        var old = LocalDate.of(2024, 2, 29);
        var dates = new RecommendationCalendar(today, List.of(old, old, today), null);
        assertTrue(dates.hasHistory());
        assertTrue(dates.available(today));
        assertFalse(dates.available(today.minusDays(1)));
        assertEquals(LocalDate.of(2025, 12, 29), dates.firstCell());
        dates.move(false);
        assertEquals(YearMonth.of(2024, 2), dates.month());
        assertTrue(dates.available(old));
        assertNull(dates.adjacent(false));
        dates.move(false);
        assertEquals(YearMonth.of(2024, 2), dates.month());
        dates.move(true);
        assertEquals(YearMonth.from(today), dates.month());
    }
    @Test void emptyHistoryAndStaleSelectionLeaveTodayAccessible() {
        for (var history : List.of(List.<LocalDate>of(), List.of(today))) {
            var dates = new RecommendationCalendar(today, history, today.minusMonths(1));
            assertFalse(dates.hasHistory());
            assertEquals(YearMonth.from(today), dates.month());
            assertNull(dates.adjacent(true));
        }
    }
}
