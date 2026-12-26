package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import org.junit.jupiter.api.Test;
import java.util.ArrayDeque;
import static org.junit.jupiter.api.Assertions.*;

class RouterContainerTest {
    private final LayoutTestContext context = new LayoutTestContext();

    @Test void clickingTheCheckedSectionReturnsFromItsDetailPageToTheCachedRoot() {
        var router = new Router();
        var menu = new SideMenu(context, router);
        var account = menu.createNavigationPage("Account", "/missing-test-icon", "Account", View::new);
        account.getButton().setStateListAnimator(null);
        account.select(); router.drain();
        View root = router.getCurrentPage(), detail = new View(context);
        router.pushNavigate(detail, RouterContainer.AnimationStyle.NONE); router.drain();
        assertTrue(account.getButton().isChecked());
        account.getButton().performClick(); router.drain();
        assertEquals("Account", router.getCurrentPageKey());
        assertSame(root, router.getCurrentPage());
        assertNull(detail.getParent());
        assertEquals(1, router.getChildCount());
    }

    @Test void rapidRootNavigationSettlesOnTheLastRequestedRoot() {
        var router = new Router();
        router.registerPage("a", View::new);
        router.registerPage("b", View::new);
        router.registerPage("c", View::new);
        router.navigateToRoot("a"); router.drain();
        View first = router.getCurrentPage();
        router.navigateToRoot("b");
        View second = router.getEffectivePage();
        router.navigateToRoot("c");
        View third = router.getEffectivePage();
        router.navigateToRoot("b");
        assertSame(second, router.getEffectivePage());
        router.frames.removeFirst().run();
        assertNull(second.getParent(), "A stale entry for the same key must still be rejected");
        router.drain();
        assertNull(third.getParent());
        assertEquals(java.util.List.of("a", "b"), router.settled);
        assertEquals("b", router.getCurrentPageKey());
        assertEquals(View.GONE, first.getVisibility());
        assertEquals(1f, router.getCurrentPage().getAlpha());
    }

    @Test void reversingAnUnfinishedRootChangeRestoresTheOriginalPageWithoutEnteringTheOtherTab() {
        var router = new Router();
        router.registerPage("Home", View::new);
        router.registerPage("Search", View::new);
        router.navigateToRoot("Home"); router.drain();
        var home = router.getCurrentPage();
        router.setTransitionType(RouterContainer.TransitionType.SERIAL);
        router.navigateToRoot("Search", RouterContainer.AnimationStyle.SCALE_FADE_ROOT);
        var search = router.getEffectivePage();
        var staleExit = router.animations.removeFirst();
        home.setAlpha(0.4f);
        router.navigateToRoot("Home");
        staleExit.getListeners().forEach(listener -> listener.onAnimationEnd(staleExit));
        router.drain();
        assertNull(search.getParent());
        assertSame(home, router.getCurrentPage());
        assertEquals(View.VISIBLE, home.getVisibility());
        assertEquals(1f, home.getAlpha());
        assertEquals(java.util.List.of("Home", "Home"), router.settled);
    }

    @Test void retargetDuringCrossfadeKeepsTheVisiblePageAndIgnoresTheOldEntryCompletion() {
        var router = new Router();
        router.registerPage("Search", View::new);
        router.registerPage("Account", View::new);
        router.registerPage("Settings", View::new);
        router.navigateToRoot("Search"); router.drain();
        var search = router.getCurrentPage();
        router.navigateToRoot("Account", RouterContainer.AnimationStyle.FADE);
        router.drain();
        var account = router.getEffectivePage();
        var staleEntry = router.animations.removeLast();
        search.setAlpha(0.2f);
        account.setAlpha(0.8f);
        router.navigateToRoot("Settings");
        assertEquals(View.GONE, search.getVisibility());
        assertEquals(View.VISIBLE, account.getVisibility());
        staleEntry.getListeners().forEach(listener -> listener.onAnimationEnd(staleEntry));
        router.drain();
        assertEquals(View.GONE, account.getVisibility());
        assertEquals(java.util.List.of("Search", "Settings"), router.settled);
    }

    @Test void clearingCacheInvalidatesAlreadyPostedEntryAndKeepsTheNewRoute() {
        var router = new Router();
        router.registerPage("a", View::new);
        router.registerPage("b", View::new);
        router.navigateToRoot("a");
        router.clearAllPageCache();
        router.navigateToRoot("b");
        router.drain();
        assertEquals("b", router.getCurrentPageKey());
        assertEquals(1, router.getChildCount());
        assertSame(router.getCurrentPage(), router.getChildAt(0));
    }

    @Test void rapidPushThenPopSettlesOnCachedParentAndReleasesDynamicPage() {
        var router = new Router();
        router.registerPage("a", View::new);
        router.navigateToRoot("a"); router.drain();
        View first = router.getCurrentPage(), detail = new View(context);
        router.pushNavigate(detail, RouterContainer.AnimationStyle.NONE);
        router.popNavigate(RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertEquals("a", router.getCurrentPageKey());
        assertSame(first, router.getCurrentPage());
        assertNull(detail.getParent());
        assertEquals(1f, first.getAlpha());
    }

    @Test void pushAndPopQueuedDuringRootEntryRunInOrderWithoutPostingRetries() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library");
        var events = new java.util.ArrayList<String>();
        router.pushNavigate(new Detail("album", events), RouterContainer.AnimationStyle.NONE);
        router.popNavigate(RouterContainer.AnimationStyle.NONE);
        assertEquals(1, router.frames.size(), "Only the active transition should post an entry");
        router.drain();
        assertEquals("library", router.getCurrentPageKey());
        assertEquals(java.util.List.of("+album", "-album"), events);
        assertEquals(1, router.getChildCount());
    }

    @Test void detachingBeforeEntryDefersTheSelectedPageUntilReattachAndDropsQueuedActions() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library"); router.drain();
        var events = new java.util.ArrayList<String>();
        var album = new Detail("album", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE);
        router.pushNavigate(new Detail("artist", events), RouterContainer.AnimationStyle.NONE);
        router.detach();
        router.drain();
        assertNull(album.getParent());
        assertEquals(java.util.List.of("library"), router.settled);
        router.attach();
        try {
            router.drain();
            assertSame(album, router.getCurrentPage());
            assertSame(router, album.getParent());
            assertEquals(java.util.List.of("+album"), events);
        } finally {
            router.detach();
            router.clearAllPageCache();
        }
        assertEquals(java.util.List.of("+album", "-album"), events);
    }

    @Test void effectiveRouteTracksIncomingPageAndRejectsStaleEnterAfterClear() {
        var router = new Router();
        router.registerPage("detail", View::new); router.registerPage("Home", View::new);
        router.navigateToRoot("detail"); router.drain();
        router.navigateToRoot("Home");
        assertEquals("detail", router.getCurrentPageKey());
        assertEquals("Home", router.getEffectivePageKey());
        router.clearAllPageCache();
        assertNull(router.getEffectivePageKey());
        router.navigateToRoot("detail"); router.drain();
        assertEquals("detail", router.getEffectivePageKey());
        router.navigateToRoot("Home"); router.drain();
        assertEquals("Home", router.getEffectivePageKey());
    }

    @Test void floatingNavigatorCanReturnToItsCheckedTabFromNestedDetails() {
        var router = new Router();
        var navigator = new NavigatorWidget(context, router);
        var section = navigator.createNavigationPage("Library", null, "Library", View::new);
        icyllis.modernui.widget.RadioButton tab = navigator.findViewById(1);
        tab.setStateListAnimator(null);
        section.select();
        router.drain();
        View root = router.getCurrentPage();
        var events = new java.util.ArrayList<String>();
        router.pushNavigate(new Detail("album", events), RouterContainer.AnimationStyle.NONE);
        router.drain();
        router.pushNavigate(new Detail("artist", events), RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertTrue(tab.isChecked());
        tab.performClick();
        router.drain();
        assertSame(root, router.getCurrentPage());
        assertEquals(java.util.List.of("+album", "+artist", "-artist", "-album"), events);
        assertEquals(1, router.getChildCount());
    }

    @Test void clearingPendingDetailBalancesLifecycleWithoutResurrectingIt() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library");
        router.drain();
        var events = new java.util.ArrayList<String>();
        var detail = new Detail("detail", events);
        router.pushNavigate(detail, RouterContainer.AnimationStyle.NONE);
        router.clearAllPageCache();
        router.navigateToRoot("library");
        router.drain();
        assertEquals(java.util.List.of("+detail", "-detail"), events);
        assertNull(detail.getParent());
        assertEquals("library", router.getCurrentPageKey());
        assertEquals(1, router.getChildCount());
    }

    @Test void selectingAnotherTabDiscardsDetailsQueuedDuringThePreviousPush() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.registerPage("Home", View::new);
        router.navigateToRoot("library");
        router.drain();
        var events = new java.util.ArrayList<String>();
        var album = new Detail("album", events);
        var artist = new Detail("artist", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE);
        router.pushNavigate(artist, RouterContainer.AnimationStyle.NONE);
        router.navigateToRoot("Home");
        router.frames.removeFirst().run();
        assertNull(album.getParent(), "A popped detail must never be mounted by its stale entry");
        assertEquals("Home", router.getEffectivePageKey());
        router.drain();
        assertEquals(java.util.List.of("library", "Home"), router.settled);
        assertEquals("Home", router.getCurrentPageKey());
        assertEquals(java.util.List.of("+album", "-album"), events);
        assertNull(album.getParent());
        assertNull(artist.getParent());
    }

    @Test void reselectingTheIncomingTabCancelsItsQueuedDetail() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library");
        var events = new java.util.ArrayList<String>();
        router.pushNavigate(new Detail("album", events), RouterContainer.AnimationStyle.NONE);
        router.navigateToRoot("library");
        router.drain();
        assertEquals("library", router.getCurrentPageKey());
        assertTrue(events.isEmpty());
    }

    @Test void resumingAPendingTabKeepsDetailsRequestedAfterItsSelection() {
        var router = new Router();
        router.registerPage("Home", View::new);
        router.registerPage("library", View::new);
        router.navigateToRoot("Home");
        router.navigateToRoot("library");
        var events = new java.util.ArrayList<String>();
        var album = new Detail("album", events);
        var artist = new Detail("artist", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE);
        router.pushNavigate(artist, RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertSame(artist, router.getCurrentPage());
        assertEquals(java.util.List.of("+album", "+artist"), events);
        router.popNavigate(RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertSame(album, router.getCurrentPage());
        router.popNavigate(RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertEquals("library", router.getCurrentPageKey());
        assertEquals(java.util.List.of("+album", "+artist", "-artist", "-album"), events);
    }

    @Test void detailNavigationsQueuedDuringEntryKeepTheirOrderAndAreReleasedOnRootNavigation() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library");
        var events = new java.util.ArrayList<String>();
        router.pushNavigate(new Detail("album", events), RouterContainer.AnimationStyle.NONE);
        router.pushNavigate(new Detail("artist", events), RouterContainer.AnimationStyle.NONE);
        router.drain();
        assertEquals(java.util.List.of("+album", "+artist"), events);
        router.navigateToRoot("library");
        router.drain();
        assertEquals("library", router.getCurrentPageKey());
        assertEquals(java.util.List.of("+album", "+artist", "-artist", "-album"), events);
        assertEquals(1, router.getChildCount());
    }

    @Test void reconnectReleasesNestedDetailsButALateNotificationKeepsNewAccountDetails() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library"); router.drain();
        var root = router.getCurrentPage();
        var events = new java.util.ArrayList<String>();
        var album = new Detail("album", events);
        var artist = new Detail("artist", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE); router.drain();
        router.pushNavigate(artist, RouterContainer.AnimationStyle.NONE); router.drain();
        router.discardStaleDetails();
        assertSame(artist, router.getCurrentPage());
        MusicEntityCache.clear();
        router.discardStaleDetails(); router.drain();
        assertSame(root, router.getCurrentPage());
        assertEquals(java.util.List.of("+album", "+artist", "-artist", "-album"), events);
        assertNull(album.getParent());
        assertNull(artist.getParent());
        var fresh = new Detail("fresh", events);
        router.pushNavigate(fresh, RouterContainer.AnimationStyle.NONE);
        router.discardStaleDetails(); router.drain();
        assertSame(fresh, router.getCurrentPage());
    }

    @Test void reconnectDiscardsDetailRequestsQueuedBeforeRootAndDetailTransitionsFinish() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library");
        var events = new java.util.ArrayList<String>();
        router.pushNavigate(new Detail("queued", events), RouterContainer.AnimationStyle.NONE);
        MusicEntityCache.clear();
        router.discardStaleDetails(); router.drain();
        assertTrue(events.isEmpty());
        var album = new Detail("album", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE);
        router.pushNavigate(new Detail("artist", events), RouterContainer.AnimationStyle.NONE);
        MusicEntityCache.clear();
        router.discardStaleDetails();
        router.frames.removeFirst().run();
        assertNull(album.getParent(), "A stale enter must not attach the outgoing account's detail");
        router.drain();
        assertEquals("library", router.getCurrentPageKey());
        assertNull(album.getParent());
        assertEquals(java.util.List.of("+album", "-album"), events);
    }

    @Test void loginChangeBeforeTheUiNotificationPreventsPendingDetailEntry() {
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library"); router.drain();
        var events = new java.util.ArrayList<String>();
        var album = new Detail("album", events);
        router.pushNavigate(album, RouterContainer.AnimationStyle.NONE);
        MusicEntityCache.clear();
        router.drain();
        assertNull(album.getParent());
        assertEquals(java.util.List.of("library", "library"), router.settled);
        assertEquals(java.util.List.of("+album", "-album"), events);
    }

    @Test void selfRefreshingPagesStayOpenUnlessAccountBoundDetailsAreOnTheStack() {
        class RefreshingPage extends View implements RouterContainer.RefreshesOnLogin {
            RefreshingPage() { super(RouterContainerTest.this.context); }
        }
        var router = new Router();
        router.registerPage("library", View::new);
        router.navigateToRoot("library"); router.drain();
        var page = new RefreshingPage();
        router.pushNavigate(page, RouterContainer.AnimationStyle.NONE); router.drain();
        MusicEntityCache.clear();
        router.discardStaleDetails(); router.drain();
        assertSame(page, router.getCurrentPage());
        var artist = new View(context);
        router.pushNavigate(artist, RouterContainer.AnimationStyle.NONE); router.drain();
        router.discardStaleDetails(); router.drain();
        assertSame(artist, router.getCurrentPage());
        MusicEntityCache.clear();
        router.discardStaleDetails(); router.drain();
        assertEquals("library", router.getCurrentPageKey());
    }

    private final class Detail extends View implements RouterContainer.RouteAware {
        private final String name;
        private final java.util.List<String> events;
        Detail(String name, java.util.List<String> events) {
            super(RouterContainerTest.this.context);
            this.name = name;
            this.events = events;
        }
        @Override public void onRoutePushed() { events.add("+" + name); }
        @Override public void onRoutePopped() { events.add("-" + name); }
    }

    private final class Router extends RouterContainer {
        final ArrayDeque<Runnable> frames = new ArrayDeque<>();
        final ArrayDeque<AnimatorSet> animations = new ArrayDeque<>();
        final java.util.List<String> settled = new java.util.ArrayList<>();
        Router() {
            super(context);
            setAnimationStyle(AnimationStyle.NONE);
            setOnPageChangeListener(new OnPageChangeListener() {
                @Override public void onPageChangeStart(String fromKey, String toKey) {
                    assertEquals(toKey, getEffectivePageKey());
                }
                @Override public void onBeforeSwap(String fromKey, String toKey, TransitionType type) {
                    assertEquals(toKey, getEffectivePageKey());
                }
                @Override public void onPageChangeEnd(String key) {
                    assertEquals(key, getEffectivePageKey());
                    settled.add(key);
                }
            });
        }
        void attach() { onAttachedToWindow(); }
        void detach() { onDetachedFromWindow(); }
        @Override void startTransitionAnimation(AnimatorSet animation) { animations.addLast(animation); }
        @Override void deferEnter(Runnable action) { frames.addLast(action); }
        void drain() { for (int i = 0; !frames.isEmpty() && i < 30; i++) frames.removeFirst().run(); assertTrue(frames.isEmpty()); }
    }
}
