package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView.Status;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AccountNavigationTest {
    @Test void guestsHaveTheSamePlatformAndUniNavigationAsSavedAccounts() {
        var guest = Status.resolve(false, false);
        assertEquals(Status.UNLOGGED, guest);
        assertTrue(guest.hasNavigation());

        var saved = Status.resolve(true, false);
        assertEquals(Status.LOGGED, saved);
        assertTrue(saved.hasNavigation());
        assertEquals(Status.LOGGED, Status.resolve(true, true));
    }

    @Test void restorationAndUnavailableScreensKeepTheirDedicatedControls() {
        var restoring = Status.resolve(false, true);
        assertEquals(Status.LOADING, restoring);
        assertFalse(restoring.hasNavigation());
        assertFalse(Status.UNAVAILABLE.hasNavigation());
    }
}
