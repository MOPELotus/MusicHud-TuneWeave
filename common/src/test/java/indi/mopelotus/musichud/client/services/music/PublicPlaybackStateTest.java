package indi.mopelotus.musichud.client.services.music;

import indi.mopelotus.musichud.beans.music.*;
import org.junit.jupiter.api.Test;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;

class PublicPlaybackStateTest {
    @Test void queuedSwitchMessageSurvivesARefreshButNotAReplayOrDisconnect() {
        Fixture f = new Fixture();
        PlaybackSession first = session(1);
        f.state.accept(first, MusicDetail.NONE);
        var refreshed = new PlaybackSession(first.sessionId(), first.sequence(), 1, first.musicDetail(),
                first.resourceInfo(), first.startTime());
        f.state.accept(refreshed, MusicDetail.NONE);
        assertTrue(f.state.isCurrentTrack(first));
        var replay = new PlaybackSession(UUID.randomUUID(), 2, 0, first.musicDetail(), first.resourceInfo(),
                first.startTime().plusMinutes(3));
        f.state.accept(replay, MusicDetail.NONE);
        assertFalse(f.state.isCurrentTrack(first));
        assertTrue(f.state.isCurrentTrack(replay));
        f.state.reset();
        assertFalse(f.state.isCurrentTrack(replay));
        f.state.accept(session(1), MusicDetail.NONE);
        assertFalse(f.state.isCurrentTrack(first));
    }

    @Test void currentWrappedTimeoutIsLoggedWithoutSecretsAndRetiredFailureIsSilent() {
        var logger = (org.apache.logging.log4j.core.Logger) indi.mopelotus.musichud.MusicHud.getLogger(PublicPlaybackState.class);
        var messages = new ArrayList<String>();
        var capture = new org.apache.logging.log4j.core.appender.AbstractAppender(
                "playback-failure-test", null, org.apache.logging.log4j.core.layout.PatternLayout.createDefaultLayout(),
                false, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
            @Override public void append(org.apache.logging.log4j.core.LogEvent event) {
                messages.add(event.getMessage().getFormattedMessage());
                assertNull(event.getThrown(), "raw exceptions may contain credentials");
            }
        };
        capture.start(); logger.addAppender(capture);
        try {
            Fixture f = new Fixture();
            f.state.accept(session(1), MusicDetail.NONE);
            f.starts.getFirst().completeExceptionally(new java.util.concurrent.TimeoutException("retired"));
            PlaybackSession latest = session(2);
            f.state.accept(latest, MusicDetail.NONE);
            f.drain();
            assertTrue(messages.isEmpty(), "a delayed failure must not describe the new song");
            f.starts.getLast().completeExceptionally(new java.util.concurrent.CompletionException(
                    "https://cdn.invalid?token=secret", new java.util.concurrent.TimeoutException("Cookie: private")));
            f.drain();
            assertEquals(1, messages.size());
            String message = messages.getFirst();
            assertTrue(message.contains("kind=timeout"));
            assertTrue(message.contains("session=" + latest.sessionId()));
            assertTrue(message.contains("elapsedMs="));
            assertTrue(message.contains("TimeoutException"));
            assertFalse(message.contains("secret"));
            assertFalse(message.contains("Cookie"));
            assertEquals(List.of(latest), f.failures);
        } finally {
            logger.removeAppender(capture); capture.stop();
        }
    }

    @Test void logoutRecoveryKeepsPublicStateAndRejectsPreRecoveryFailure() {
        Fixture f = new Fixture();
        PlaybackSession session = session(1);
        MusicDetail next = session(2).musicDetail();
        f.state.accept(session, next);
        f.starts.getFirst().completeExceptionally(new IllegalStateException("old decoder"));
        f.state.recoverLocalPlayback();
        f.drain();
        assertSame(session, f.published);
        assertSame(next, f.next);
        assertEquals(List.of("publish:1", "play:1", "restart:1", "play:1"), f.events);
        assertTrue(f.failures.isEmpty());
        f.starts.getLast().complete(null);
        assertSame(session, f.published);
    }

    @Test void repeatedRecoveryAndDisconnectRetireAllEarlierCallbacks() {
        Fixture f = new Fixture();
        f.state.accept(session(1), MusicDetail.NONE);
        f.state.recoverLocalPlayback();
        f.state.recoverLocalPlayback();
        f.state.reset();
        for (var start : f.starts) start.completeExceptionally(new IllegalStateException("retired"));
        f.drain();
        assertTrue(f.failures.isEmpty());
        assertSame(PlaybackSession.NONE, f.published);
        int starts = f.starts.size();
        f.state.recoverLocalPlayback();
        assertEquals(starts, f.starts.size());
        assertEquals(2, f.stops);
    }

    @Test void recoveryFailureKeepsSessionAndNextServerSwitchCanPlay() {
        Fixture f = new Fixture();
        PlaybackSession original = session(1);
        f.state.accept(original, MusicDetail.NONE);
        f.state.recoverLocalPlayback();
        f.starts.getLast().completeExceptionally(new IllegalStateException("resource unavailable"));
        f.drain();
        assertSame(original, f.published);
        assertEquals(List.of(original), f.failures);
        PlaybackSession next = session(2);
        assertTrue(f.state.accept(next, MusicDetail.NONE));
        f.starts.getLast().complete(null);
        assertSame(next, f.published);
    }

    @Test void bufferingAndFailureKeepNewAuthoritativeSongLyricsAndTimeline() {
        Fixture f = new Fixture();
        PlaybackSession first = session(1), second = session(2);
        f.state.accept(first, MusicDetail.NONE);
        f.starts.getFirst().complete(null);
        f.state.accept(second, first.musicDetail());
        assertSame(second, f.published);
        assertSame(first.musicDetail(), f.next);
        assertEquals(List.of("publish:1", "play:1", "publish:2", "play:2"), f.events);
        f.starts.getLast().completeExceptionally(new IllegalStateException("decoder failed"));
        f.drain();
        assertSame(second, f.published);
        assertEquals(List.of(second), f.failures);
        assertEquals(second.startTime(), f.published.startTime());
    }

    @Test void lateStartSuccessOrQueuedFailureCannotPublishAcrossSwitchStopOrReset() {
        for (int action = 0; action < 3; action++) {
            Fixture f = new Fixture();
            PlaybackSession old = session(1);
            f.state.accept(old, MusicDetail.NONE);
            CompletableFuture<Void> oldStart = f.starts.getFirst();
            oldStart.completeExceptionally(new IllegalStateException("old failed"));
            if (action == 0) f.state.accept(session(2), MusicDetail.NONE);
            else if (action == 1) f.state.accept(PlaybackSession.stopped(2), MusicDetail.NONE);
            else f.state.reset();
            PlaybackSession current = f.published;
            f.drain();
            assertSame(current, f.published);
            assertTrue(f.failures.isEmpty());
        }
        Fixture f = new Fixture();
        f.state.accept(session(1), MusicDetail.NONE);
        var oldStart = f.starts.getFirst();
        f.state.accept(session(2), MusicDetail.NONE);
        PlaybackSession current = f.published;
        oldStart.complete(null);
        f.drain();
        assertSame(current, f.published);
    }

    @Test void refreshPreservesSessionTimelineAndRejectsDuplicateOrOlderRevision() {
        Fixture f = new Fixture();
        PlaybackSession original = session(1);
        PlaybackSession refresh = new PlaybackSession(original.sessionId(), 1, 1,
                original.musicDetail(), original.resourceInfo(), original.startTime());
        assertTrue(f.state.accept(original, MusicDetail.NONE));
        assertTrue(f.state.accept(refresh, MusicDetail.NONE));
        assertFalse(f.state.accept(original, MusicDetail.NONE));
        assertFalse(f.state.accept(refresh, MusicDetail.NONE));
        assertSame(refresh, f.published);
        assertEquals(2, f.starts.size());
    }

    @Test void synchronousAudioFailureDoesNotUndoPublicState() {
        Fixture f = new Fixture(); f.throwOnStart = true;
        PlaybackSession update = session(1);
        assertTrue(f.state.accept(update, MusicDetail.NONE));
        f.drain();
        assertSame(update, f.published);
        assertEquals(List.of(update), f.failures);
    }

    @Test void snapshotListenerDisconnectPreventsOldAudioFromStarting() {
        Fixture f = new Fixture();
        f.onPublish = () -> { f.onPublish = () -> {}; f.state.reset(); };
        f.state.accept(session(1), MusicDetail.NONE);
        assertSame(PlaybackSession.NONE, f.published);
        assertTrue(f.starts.isEmpty());
        assertEquals(1, f.stops);
    }

    @Test void rerollChangesOnlyPreviewAndKeepsPendingAudioFailureRelevant() {
        Fixture f = new Fixture();
        PlaybackSession playing = session(1);
        f.state.accept(playing, MusicDetail.NONE, 10);
        MusicDetail next = session(2).musicDetail();
        assertTrue(f.state.updatePreview(new IdlePreview(playing.sessionId(), 1, 11, next)));
        assertSame(playing, f.published);
        assertSame(next, f.next);
        assertEquals(1, f.starts.size());
        assertEquals(0, f.stops);
        assertEquals(List.of("publish:1", "play:1", "preview"), f.events);
        f.starts.getFirst().completeExceptionally(new IllegalStateException("current decoder failed"));
        f.drain();
        assertEquals(List.of(playing), f.failures);
    }

    @Test void outOfOrderAndDuplicateRerollsNeverRollBackOrCrossSession() {
        Fixture f = new Fixture(); PlaybackSession playing = session(3);
        f.state.accept(playing, MusicDetail.NONE, 10);
        MusicDetail newest = session(4).musicDetail();
        assertTrue(f.state.updatePreview(new IdlePreview(playing.sessionId(), 3, 12, newest)));
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 3, 11, MusicDetail.NONE)));
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 3, 12, MusicDetail.NONE)));
        assertFalse(f.state.updatePreview(new IdlePreview(UUID.randomUUID(), 3, 13, MusicDetail.NONE)));
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 2, 99, MusicDetail.NONE)));
        assertSame(newest, f.next);
    }

    @Test void previewBeforeInitialStateIsAppliedWithoutExtraPlaybackStart() {
        Fixture f = new Fixture(); PlaybackSession playing = session(2);
        MusicDetail next = session(3).musicDetail();
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 2, 8, next)));
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 2, 7, MusicDetail.NONE)));
        f.state.accept(playing, MusicDetail.NONE, 6);
        assertSame(next, f.next);
        assertEquals(1, f.starts.size());
        assertEquals(List.of("publish:2", "play:2"), f.events);
    }

    @Test void futurePreviewSurvivesIntermediateSwitchButResetDiscardsIt() {
        Fixture f = new Fixture(); PlaybackSession future = session(3);
        MusicDetail next = session(4).musicDetail();
        f.state.updatePreview(new IdlePreview(future.sessionId(), 3, 8, next));
        f.state.accept(session(2), MusicDetail.NONE, 2);
        assertSame(MusicDetail.NONE, f.next);
        f.state.accept(future, MusicDetail.NONE, 6);
        assertSame(next, f.next);
        f.state.reset();
        f.state.accept(future, MusicDetail.NONE, 6);
        assertSame(MusicDetail.NONE, f.next);
    }

    @Test void resourceRefreshKeepsNewerPreviewAndDuplicateSyncCanAdvancePreview() {
        Fixture f = new Fixture(); PlaybackSession playing = session(1);
        MusicDetail next = session(2).musicDetail();
        f.state.accept(playing, MusicDetail.NONE, 1);
        f.state.updatePreview(new IdlePreview(playing.sessionId(), 1, 3, next));
        PlaybackSession refresh = new PlaybackSession(playing.sessionId(), 1, 1,
                playing.musicDetail(), playing.resourceInfo(), playing.startTime());
        f.state.accept(refresh, MusicDetail.NONE, 2);
        assertSame(next, f.next);
        assertFalse(f.state.accept(refresh, MusicDetail.NONE, 4));
        assertSame(MusicDetail.NONE, f.next);
        assertEquals(2, f.starts.size());
    }

    @Test void stoppedPlaybackIgnoresRerollsAndRejectsMalformedRevision() {
        Fixture f = new Fixture(); PlaybackSession playing = session(1);
        f.state.accept(playing, MusicDetail.NONE, 1);
        f.state.accept(PlaybackSession.stopped(2), MusicDetail.NONE, 2);
        assertFalse(f.state.updatePreview(new IdlePreview(playing.sessionId(), 1, 5, playing.musicDetail())));
        assertFalse(f.state.updatePreview(new IdlePreview(PlaybackSession.NONE.sessionId(), 2, 6, playing.musicDetail())));
        assertSame(MusicDetail.NONE, f.next);
        assertThrows(IllegalArgumentException.class, () -> f.state.accept(playing, MusicDetail.NONE, -1));
    }

    private static PlaybackSession session(long sequence) {
        MusicDetail song = MusicDetail.fromTuneWeave(sequence, "netease:track:" + sequence,
                "track", "Song " + sequence, 180_000, Album.NONE, List.of());
        return new PlaybackSession(UUID.randomUUID(), sequence, 0, song, MusicResourceInfo.NONE,
                ZonedDateTime.parse("2026-09-12T12:00:00Z"));
    }

    private static final class Fixture implements PublicPlaybackState.Output {
        final List<String> events = new ArrayList<>();
        final List<CompletableFuture<Void>> starts = new ArrayList<>();
        final List<PlaybackSession> failures = new ArrayList<>();
        final Queue<Runnable> notifications = new ArrayDeque<>();
        final PublicPlaybackState state = new PublicPlaybackState(this, this, notifications::add);
        PlaybackSession published;
        MusicDetail next;
        boolean throwOnStart;
        int stops;
        Runnable onPublish = () -> {};
        public void publish(PlaybackSession session, MusicDetail next) {
            published = session; this.next = next; events.add("publish:" + session.sequence()); onPublish.run();
        }
        public void preview(MusicDetail next) { this.next = next; events.add("preview"); }
        public CompletableFuture<?> play(PlaybackSession session) {
            assertSame(session, published, "public state must precede local start");
            events.add("play:" + session.sequence());
            if (throwOnStart) throw new IllegalStateException("synchronous local failure");
            var future = new CompletableFuture<Void>(); starts.add(future); return future;
        }
        public void stop() { stops++; }
        public CompletableFuture<?> restart(PlaybackSession session) {
            events.add("restart:" + session.sequence());
            return play(session);
        }
        public void failed(PlaybackSession session) { failures.add(session); }
        void drain() { while (!notifications.isEmpty()) notifications.remove().run(); }
    }
}
