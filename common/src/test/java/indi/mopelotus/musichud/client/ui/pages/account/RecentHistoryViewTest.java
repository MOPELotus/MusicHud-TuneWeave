package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRecentHistory.Kind;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecentHistoryViewTest {
    @Test void capabilitySubsetKeepsUpstreamTabOrder() {
        assertEquals(List.of(Kind.ALBUMS, Kind.PLAYLISTS), RecentHistoryView.supportedKinds(
                Set.of("recent_playlist_history", "recent_album_history", "playlist_write")));
        assertEquals(List.of(Kind.TRACKS), RecentHistoryView.supportedKinds(Set.of("recent_track_history")));
        assertEquals(List.of(), RecentHistoryView.supportedKinds(Set.of()));
    }

    @Test void failureDetailsHandleStatusOnlyAndMissingProviderCodes() {
        assertEquals("loginRequired", key(401, null));
        assertEquals("permissionDenied", key(403, ""));
        assertEquals("unsupported", key(422, "capability_not_supported"));
        assertEquals("rateLimited", key(429, "client_error"));
        assertEquals("failed", key(500, null));
    }

    private static String key(int status, String code) {
        return RecentHistoryView.errorDetailKey(new TuneWeaveException("detail", status, code, false, null));
    }
}
