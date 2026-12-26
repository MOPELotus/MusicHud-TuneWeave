package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.ui.components.LayoutTestContext;
import indi.mopelotus.musichud.client.ui.pages.account.AccountBaseView.Status;
import indi.mopelotus.musichud.client.services.LoginService.RestoreState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AccountNavigationTest {
    @Test void onlyAttachedAccountPagesOwnSessionRefreshes() {
        class Page extends AccountBaseView {
            int refreshes;
            Page() { super(new LayoutTestContext()); }
            @Override public void refresh() { ++refreshes; }
        }
        var old = new Page();
        assertNull(AccountBaseView.getInstance());
        old.onAttachedToWindow();
        var cancelled = new Page();
        assertSame(old, AccountBaseView.getInstance());
        assertEquals(0, cancelled.refreshes);
        var current = new Page();
        current.onAttachedToWindow();
        old.onDetachedFromWindow();
        assertSame(current, AccountBaseView.getInstance());
        assertEquals(1, current.refreshes);
        current.onDetachedFromWindow();
        assertNull(AccountBaseView.getInstance());
    }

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
