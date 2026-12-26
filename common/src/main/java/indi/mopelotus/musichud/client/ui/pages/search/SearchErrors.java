package indi.mopelotus.musichud.client.ui.pages.search;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;

final class SearchErrors {
    private SearchErrors() {}

    static String key(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof TuneWeaveException error) {
                if (error.getStatusCode() == 429 || "rate_limited".equals(error.getCode()))
                    return MusicHud.MOD_ID + ".text.rateLimited";
                if (error.getStatusCode() == 401 || "authentication_required".equals(error.getCode()))
                    return MusicHud.MOD_ID + ".text.loginRequired";
                break;
            }
        }
        return MusicHud.MOD_ID + ".text.searchFailed";
    }
}
