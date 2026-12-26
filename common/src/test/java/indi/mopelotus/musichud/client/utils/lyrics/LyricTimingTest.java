package indi.mopelotus.musichud.client.utils.lyrics;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LyricTimingTest {
    @Test void nearestTranslationTimestampUsesToleranceAndIgnoresPlaceholders() {
        Duration original = Duration.ofMillis(649);
        assertEquals(original, LyricTiming.nearest(Duration.ofMillis(640), List.of(original, Duration.ofMillis(1668)), 80));
        assertNull(LyricTiming.nearest(Duration.ofMillis(900), List.of(original), 80));
        assertTrue(LyricTiming.isPlaceholderTranslation("//"));
        assertTrue(LyricTiming.isPlaceholderTranslation("   "));
        assertFalse(LyricTiming.isPlaceholderTranslation("制作人"));
    }
}
