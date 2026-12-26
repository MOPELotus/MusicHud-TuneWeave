package indi.mopelotus.musichud.client.services;

import indi.mopelotus.musichud.client.services.LoginService.RestoreState;
import indi.mopelotus.musichud.client.services.LoginService.SessionChange;
import indi.mopelotus.musichud.interfaces.IClientLoginService.LoginState;
import org.junit.jupiter.api.Test;

import static indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform.NETEASE;
import static indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform.QQ;
import static org.junit.jupiter.api.Assertions.*;

class LoginSessionChangeTest {
    @Test void reconnectPublishesEachNewCacheGenerationOnceEvenWithTheSameLoginState() {
        var original = new Object();
        var restored = new Object();
        var notifications = new LoginService.LoginNotifications(LoginState.LOGGED_IN, original);
        var events = new java.util.ArrayList<LoginState>();
        var subscription = notifications.add(state -> {
            events.add(state);
            notifications.publish(state, restored);
        });
        notifications.publish(LoginState.LOGGED_IN, original);
        assertTrue(events.isEmpty());
        notifications.publish(LoginState.LOGGED_IN, restored);
        notifications.publish(LoginState.LOGGED_IN, restored);
        assertEquals(java.util.List.of(LoginState.LOGGED_IN), events);
        notifications.publish(LoginState.ANONYMOUS, restored);
        subscription.unregister();
        notifications.publish(LoginState.LOGGED_IN, new Object());
        assertEquals(java.util.List.of(LoginState.LOGGED_IN, LoginState.ANONYMOUS), events);
    }

    @Test void connectionEventsCannotDuplicateRestoresOrSwitchAwayFromAnExplicitChoice() {
        assertTrue(new SessionChange(null, RestoreState.IDLE).canRestore(NETEASE));
        assertFalse(new SessionChange(QQ, RestoreState.IDLE).canRestore(NETEASE));
        assertFalse(new SessionChange(QQ, RestoreState.LOADING).canRestore(QQ));
        assertFalse(new SessionChange(QQ, RestoreState.LOGGING_OUT).canRestore(QQ));
        assertTrue(new SessionChange(QQ, RestoreState.FAILED).canRestore(QQ));
    }

    @Test void queuedNotificationsExpireUponPlatformSwitchAndSamePlatformRoundTrip() {
        for (var state : RestoreState.values()) {
            var original = new SessionChange(QQ, state);
            assertTrue(original.isCurrent(original, QQ));
            assertFalse(original.isCurrent(original, NETEASE));
            assertFalse(original.isCurrent(new SessionChange(NETEASE, state), NETEASE));
            assertFalse(original.isCurrent(new SessionChange(QQ, state), QQ));
        }
    }
}
