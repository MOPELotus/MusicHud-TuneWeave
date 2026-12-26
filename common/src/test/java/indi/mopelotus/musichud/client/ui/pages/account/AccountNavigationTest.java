package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView.Status;
import indi.mopelotus.musichud.client.services.LoginService.RestoreState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AccountNavigationTest {
    @Test void guestsHaveTheSamePlatformAndUniNavigationAsSavedAccounts() {
        for (var state : RestoreState.values()) {
            assertEquals(Status.UNI, Status.resolve(true, false, state));
            assertEquals(Status.UNI, Status.resolve(true, true, state));
            assertEquals(Status.UNLOGGED, Status.resolve(false, false, state));
        }
    }

    @Test void savedCredentialsAloneCannotOpenTheLibraryDuringRestoreOrAfterFailure() {
        assertEquals(Status.LOADING, Status.resolve(false, true, RestoreState.LOADING));
        assertEquals(Status.FAILED, Status.resolve(false, true, RestoreState.FAILED));
        assertEquals(Status.LOADING, Status.resolve(false, true, RestoreState.LOGGING_OUT));
        assertEquals(Status.LOGGED, Status.resolve(false, true, RestoreState.IDLE));
    }
}
