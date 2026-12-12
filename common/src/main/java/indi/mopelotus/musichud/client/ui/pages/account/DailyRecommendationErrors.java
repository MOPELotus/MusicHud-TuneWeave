package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;

final class DailyRecommendationErrors {
    private DailyRecommendationErrors() {}

    static String key(RuntimeException error, boolean dates) {
        if (error instanceof TuneWeaveException api) {
            String code = api.getCode();
            if ("authentication_required".equals(code) || api.getStatusCode() == 401) return "login";
            if ("permission_denied".equals(code) || api.getStatusCode() == 403) return "denied";
            if ("capability_not_supported".equals(code) || api.getStatusCode() == 404)
                return dates ? "updateHistory" : "update";
            if ("rate_limited".equals(code) || api.getStatusCode() == 429) return "limited";
        }
        return dates ? "datesFailed" : "failed";
    }
}
