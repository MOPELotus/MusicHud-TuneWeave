package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DailyRecommendationErrorsTest {
    @Test void distinguishesUnavailableHistoryFromAccountRestrictions() {
        assertEquals("updateHistory", key(400, "capability_not_supported", true));
        assertEquals("update", key(404, "not_found", false));
        assertEquals("denied", key(403, "permission_denied", true));
        assertEquals("login", key(401, "authentication_required", false));
        assertEquals("limited", key(429, "rate_limited", true));
        assertEquals("datesFailed", key(500, "internal", true));
        assertEquals("failed", DailyRecommendationErrors.key(new RuntimeException("private"), false));
    }

    private String key(int status, String code, boolean dates) {
        return DailyRecommendationErrors.key(new TuneWeaveException("private", status, code, false, null), dates);
    }
}
