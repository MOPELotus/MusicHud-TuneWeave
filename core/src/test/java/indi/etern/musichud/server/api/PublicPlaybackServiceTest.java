package indi.mopelotus.musichud.server.api;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.platform.Environment;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.network.IPlayerClient;
import indi.mopelotus.musichud.network.IServerNetworkService;
import indi.mopelotus.musichud.network.payloads.S2CPayload;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.PlaybackResourceFailureMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.ResolvePlaybackResultMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.ResolvePlaybackRequestMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.RefreshMusicQueueMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.SyncCurrentPlayingMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.SwitchMusicMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.UpdateAllIdlePlaySourcesMessage;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.RotateNextToPlayRequest;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.UpdateNextToPlayMessage;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class PublicPlaybackServiceTest {
    @Test void onlyAnAcceptedVoteAnnouncesAndAdvancesOnePublicTrack() throws Exception {
        var previous = MusicHud.getCurrentEnvironment();
        MusicHud.setCurrentEnvironment(Environment.of(Environment.Side.SERVER, Environment.Platform.PAPER));
        try (Harness h = new Harness()) {
            h.start();
            assertEquals("", h.messages.remove());
            for (long id : List.of(2L, 3L)) {
                var next = MusicDetail.fromTuneWeave(id, "qq:track:" + id, "track", "Next", 60_000, Album.NONE, List.of());
                h.service.pushMusicToQueue(next, new PusherInfo(h.owner.uuid(), h.owner.name()));
            }
            h.pusher.interrupt();
            h.service.voteSkipCurrent(99, h.listener.uuid());
            assertNull(h.sessions.poll(100, TimeUnit.MILLISECONDS), "An unrelated wake-up must not switch tracks");
            synchronized (h.service) {
                h.service.voteSkipCurrent(1, h.listener.uuid());
                h.service.voteSkipCurrent(1, h.listener.uuid());
            }
            var second = h.sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(second);
            assertEquals(2, second.musicDetail().getId());
            assertEquals(MusicHud.MOD_ID + ".text.votePassed", h.messages.remove());
            h.service.forceSkipCurrent();
            var third = h.sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(third);
            assertEquals(3, third.musicDetail().getId());
            assertEquals("", h.messages.remove(), "An administrator skip is not a vote");
        } finally {
            MusicHud.setCurrentEnvironment(previous);
        }
    }

    @Test void queueResultsDistinguishInvalidMissingNonOwnerAndSuccessfulRemoval() {
        try (Harness h = new Harness()) {
            var invalid = h.service.pushMusicToQueue(MusicDetail.NONE, new PusherInfo(h.owner.uuid(), h.owner.name()));
            assertTrue(invalid.message().endsWith(".text.queueInvalidResource"));
            assertTrue(h.service.buildInitialStateFor(h.owner).getQueue().isEmpty());
            var track = MusicDetail.fromTuneWeave(1, "qq:track:1", "track", "Track", 60_000, Album.NONE, List.of());
            var accepted = h.service.pushMusicToQueue(track, new PusherInfo(h.owner.uuid(), h.owner.name()));
            assertEquals(indi.mopelotus.musichud.beans.music.actions.ActionResult.SUCCESS, accepted.actionResult());
            var queued = h.service.buildInitialStateFor(h.owner).getQueue().element();
            var refused = h.service.removeMusicDetailFromQueue(1, queued.queueUniqueID(), h.listener.uuid());
            assertTrue(refused.message().endsWith(".text.queueRemoveNotOwned"));
            assertEquals(1, h.service.buildInitialStateFor(h.owner).getQueue().size());
            var removed = h.service.removeMusicDetailFromQueue(1, queued.queueUniqueID(), h.owner.uuid());
            assertEquals(indi.mopelotus.musichud.beans.music.actions.ActionResult.SUCCESS, removed.actionResult());
            assertTrue(h.service.buildInitialStateFor(h.owner).getQueue().isEmpty());
            assertTrue(h.service.removeMusicDetailFromQueue(1, queued.queueUniqueID(), h.owner.uuid())
                    .message().endsWith(".text.queueRemoveNotFound"));
        }
    }

    @Test void idleSourceAddedWhileEmptyPusherExitsMustWakePlayback() throws Exception {
        try (Harness h = new Harness()) {
            var injected = new java.util.concurrent.atomic.AtomicBoolean();
            var previous = indi.mopelotus.musichud.utils.PlatformLoggers.bind((name, level, message, failure) -> {
                if (name.endsWith("/MusicPlayerServerService") && message.equals("Music Pusher stopped")
                        && injected.compareAndSet(false, true)) {
                    Playlist source = Playlist.fromTuneWeave(42, "netease:playlist:42", "Source", "", 1, 0,
                            indi.mopelotus.musichud.beans.user.Profile.ANONYMOUS);
                    source.getTracks().add(MusicDetail.fromTuneWeave(1, "netease:track:1", "track", "Track", 60_000, Album.NONE, List.of()));
                    h.service.addIdlePlaySource(source, new PusherInfo(h.owner.uuid(), h.owner.name()));
                }
            });
            try {
                var wake = MusicPlayerServerService.class.getDeclaredMethod("updateContinuable", boolean.class);
                wake.setAccessible(true); wake.invoke(h.service, true);
                Runnable empty = h.tasks.poll(2, TimeUnit.SECONDS); assertNotNull(empty);
                h.workers.submit(empty).get(2, TimeUnit.SECONDS);
                assertTrue(injected.get(), "The new source must arrive after the empty selection but before retirement");
                // The first pending task is the source-list debounce; a replacement pusher must also be queued.
                assertTrue(h.tasks.size() >= 2, "The retiring empty worker must not swallow the new source's wakeup");
                Runnable next;
                while ((next = h.tasks.poll()) != null) h.workers.submit(next);
                PlaybackSession session = h.sessions.poll(2, TimeUnit.SECONDS);
                assertNotNull(session, "The new source must actually start playing");
                assertEquals("netease:track:1", session.musicDetail().getSourceRef());
            } finally { indi.mopelotus.musichud.utils.PlatformLoggers.bind(previous); }
        }
    }

    @Test void idlePlaylistWithMissingDurationStillStartsItsPlayableTracks() throws Exception {
        try (Harness h = new Harness()) {
            Playlist playlist = Playlist.fromTuneWeave(42, "qq:playlist", "Source", "", 2, 0,
                    indi.mopelotus.musichud.beans.user.Profile.ANONYMOUS);
            playlist.getTracks().add(MusicDetail.fromTuneWeave(2, "qq:unavailable", "track", "Unavailable", 0, Album.NONE, List.of()));
            playlist.getTracks().add(MusicDetail.fromTuneWeave(1, "qq:playable", "track", "Playable", 60_000, Album.NONE, List.of()));
            h.service.addIdlePlaySource(playlist, new PusherInfo(h.owner.uuid(), h.owner.name()));
            Runnable pusher = h.tasks.poll(2, TimeUnit.SECONDS);
            assertNotNull(pusher);
            h.workers.submit(pusher);
            PlaybackSession session = h.sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(session);
            assertEquals("qq:playable", session.musicDetail().getSourceRef());
        }
    }

    @Test void clientIdleSourceStartsPublicPlaybackWithoutServerProviderLookup() throws Exception {
        try (Harness h = new Harness()) {
            Playlist playlist = Playlist.fromTuneWeave(42, "netease:playlist:42", "Source", "", 1, 0,
                    indi.mopelotus.musichud.beans.user.Profile.ANONYMOUS);
            playlist.getTracks().add(MusicDetail.fromTuneWeave(1, "netease:track:1", "track", "Track", 60_000, Album.NONE, List.of()));
            h.service.addIdlePlaySource(playlist, new PusherInfo(h.owner.uuid(), h.owner.name()));
            Runnable pusher = h.tasks.poll(2, TimeUnit.SECONDS);
            assertNotNull(pusher);
            h.workers.submit(pusher);
            PlaybackSession session = h.sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(session);
            assertEquals("netease:track:1", session.musicDetail().getSourceRef());
            assertEquals(h.owner.uuid(), session.musicDetail().getPusherInfo().getPlayerUUID());
        }
    }

    @Test
    void ownerResolvedVipResourceIsBroadcastToListenerAndAvailableInInitialState() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession session = h.start();
            assertSame(session, h.listenerSessions.poll(2, TimeUnit.SECONDS));
            assertEquals(Fee.VIP, session.resourceInfo().getFee());
            assertSame(session, h.service.buildInitialStateFor(h.listener).getPlaybackSession());
            assertEquals(List.of(h.owner.uuid()), h.resolvers,
                    "listener receives shared resource without resolving it again");
        }
    }

    @Test
    void cloudRefreshDoesNotFallBackToListenerAfterOwnerLeaves() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession session = h.start(true);
            assertSame(session, h.listenerSessions.poll(2, TimeUnit.SECONDS));
            ServerPlayerRegistry.getInstance().leave(h.owner);
            h.service.reportPlaybackResourceFailure(h.listener,
                    new PlaybackResourceFailureMessage(session.sessionId(), session.revision()));
            h.runNext();
            assertEquals(List.of(h.owner.uuid()), h.resolvers);
            assertSame(session, h.service.getCurrentPlaybackSession());
        }
    }

    @Test
    void oneListenerFailurePreservesPublicStateAndDistinctReportsRefreshSameTimeline() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession first = h.start();
            var report = new PlaybackResourceFailureMessage(first.sessionId(), first.revision());
            h.service.reportPlaybackResourceFailure(h.listener, report);
            h.service.reportPlaybackResourceFailure(h.listener, report);
            h.service.reportPlaybackResourceFailure(new Player(UUID.randomUUID(), "outsider"), report);
            assertTrue(h.tasks.isEmpty(), "duplicate/outsider reports must not meet threshold");
            assertSame(first, h.service.getCurrentPlaybackSession());
            h.service.reportPlaybackResourceFailure(h.owner, report);
            h.service.reportPlaybackResourceFailure(h.owner, report);
            assertEquals(1, h.tasks.size(), "only one refresh per revision");
            h.runNext();
            PlaybackSession refreshed = h.service.getCurrentPlaybackSession();
            assertEquals(first.sessionId(), refreshed.sessionId());
            assertEquals(first.sequence(), refreshed.sequence());
            assertEquals(first.startTime(), refreshed.startTime());
            assertEquals(first.revision() + 1, refreshed.revision());
            assertNotEquals(first.resourceInfo().getUrl(), refreshed.resourceInfo().getUrl());
            assertEquals(List.of(h.owner.uuid(), h.owner.uuid()), h.resolvers);
            h.service.reportPlaybackResourceFailure(h.owner, report);
            h.service.reportPlaybackResourceFailure(h.listener, report);
            assertTrue(h.tasks.isEmpty(), "old revision must not refresh the new resource");
        }
    }

    @Test
    void queuedRefreshAfterStopDoesNotResolveOrRevivePlayback() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession first = h.start();
            var report = new PlaybackResourceFailureMessage(first.sessionId(), first.revision());
            h.service.reportPlaybackResourceFailure(h.owner, report);
            h.service.reportPlaybackResourceFailure(h.listener, report);
            h.service.reset();
            PlaybackSession stopped = h.service.getCurrentPlaybackSession();
            assertFalse(stopped.isActive());
            h.runNext();
            assertSame(stopped, h.service.getCurrentPlaybackSession());
            assertEquals(1, h.resolvers.size(), "obsolete refresh must not contact any resolver");
        }
    }

    @Test
    void failedRefreshPreservesExistingPublicSession() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession first = h.start();
            h.failResolution = true;
            var report = new PlaybackResourceFailureMessage(first.sessionId(), first.revision());
            h.service.reportPlaybackResourceFailure(h.owner, report);
            h.service.reportPlaybackResourceFailure(h.listener, report);
            h.runNext();
            assertSame(first, h.service.getCurrentPlaybackSession());
            assertEquals(List.of(h.owner.uuid(), h.owner.uuid(), h.listener.uuid()), h.resolvers);
        }
    }

    @Test void backendSwitchCarriesTheRerolledPreviewAndFreezesTheQueue() throws Exception {
        try (Harness h = new Harness()) {
            var playing = h.startIdle(3);
            var before = h.service.buildInitialStateFor(h.owner);
            var request = new RotateNextToPlayRequest(playing.sessionId(), playing.sequence(), before.getPreviewRevision());
            assertTrue(h.service.rotateNextToPlay(h.owner, request).extraData());
            var state = h.service.buildInitialStateFor(h.owner);
            h.sent.clear();
            h.service.sendBackendSnapshot(h.owner);
            assertEquals(3, h.sent.size());
            var sync = assertInstanceOf(SyncCurrentPlayingMessage.class, h.sent.get(0));
            assertSame(playing, sync.playbackSession());
            assertEquals(state.getPreviewRevision(), sync.previewRevision());
            assertTrue(sync.previewRevision() > 0);
            assertSame(state.getNextIdle(), sync.nextIdle());
            var queue = assertInstanceOf(RefreshMusicQueueMessage.class, h.sent.get(1));
            assertInstanceOf(UpdateAllIdlePlaySourcesMessage.class, h.sent.get(2));
            var track = MusicDetail.fromTuneWeave(8, "qq:track:8", "track", "Track", 60_000, Album.NONE, List.of());
            h.service.pushMusicToQueue(track, new PusherInfo(h.owner.uuid(), h.owner.name()));
            assertFalse(h.service.getMusicQueue().isEmpty());
            assertTrue(queue.queue().isEmpty(), "Already sent queue must not follow later mutations");
        }
    }

    @Test void delayedBackendSwitchRequiresTheRegisteredPhysicalConnectionEvenWhenStopped() {
        try (Harness h = new Harness()) {
            var replacement = new Player(h.listener.uuid(), "replacement");
            h.service.sendBackendSnapshot(replacement);
            assertTrue(h.sent.isEmpty());
            ServerPlayerRegistry.getInstance().join(replacement);
            try {
                h.service.sendBackendSnapshot(h.listener);
                assertTrue(h.sent.isEmpty());
                h.service.sendBackendSnapshot(replacement);
                assertEquals(3, h.sent.size());
                assertFalse(h.syncSessions.remove().isActive());
            } finally {
                ServerPlayerRegistry.getInstance().leave(replacement);
            }
        }
    }

    @Test
    void lateJoinAndResyncPreserveCurrentTimelineWithoutNewResolution() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession started = h.start();
            assertSame(started, h.listenerSessions.poll(2, TimeUnit.SECONDS));
            var late = new Player(UUID.randomUUID(), "late joiner");
            ServerPlayerRegistry.getInstance().join(late);
            try {
                assertSame(started, h.service.buildInitialStateFor(late).getPlaybackSession());
                h.service.sendSyncPlayingStatusToPlayer(late);
                PlaybackSession firstSync = h.syncSessions.poll(2, TimeUnit.SECONDS);
                assertSame(started, firstSync);
                h.service.sendSyncPlayingStatusToPlayer(late);
                PlaybackSession repeatSync = h.syncSessions.poll(2, TimeUnit.SECONDS);
                assertSame(firstSync, repeatSync, "resync must not restart or replace the public timeline");
                assertEquals(List.of(h.owner.uuid()), h.resolvers,
                        "late join and resync must reuse the owner-resolved public resource");
                h.service.reset();
                PlaybackSession stopped = h.service.buildInitialStateFor(late).getPlaybackSession();
                assertFalse(stopped.isActive());
                assertTrue(stopped.sequence() > started.sequence());
                h.service.sendSyncPlayingStatusToPlayer(late);
                assertTrue(h.syncSessions.isEmpty(), "stopped playback must not be replayed to a late peer");
            } finally { ServerPlayerRegistry.getInstance().leave(late); }
        }
    }

    @Test void reconnectedPlayerRetiresOldPhysicalConnectionRerolls() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession playing = h.startIdle(3);
            var state = h.service.buildInitialStateFor(h.owner);
            var request = new RotateNextToPlayRequest(playing.sessionId(), playing.sequence(), state.getPreviewRevision());
            var replacement = new Player(h.owner.uuid(), "reconnected owner");
            ServerPlayerRegistry.getInstance().join(replacement);
            try {
                assertFalse(h.service.rotateNextToPlay(h.owner, request).extraData());
                assertTrue(h.service.rotateNextToPlay(replacement, request).extraData());
            } finally { ServerPlayerRegistry.getInstance().leave(replacement); }
        }
    }

    private static Playlist idlePlaylist(long playlistId, long trackId) {
        var source = Playlist.fromTuneWeave(playlistId, "netease:playlist:" + playlistId,
                "Source " + playlistId, "", 1, 0, indi.mopelotus.musichud.beans.user.Profile.ANONYMOUS);
        source.getTracks().add(MusicDetail.fromTuneWeave(trackId, "netease:track:" + trackId,
                "track", "Track " + trackId, 60_000, Album.NONE, List.of()));
        return source;
    }

    @Test void replacingOrRemovingTheSelectedSourceUpdatesOnlyThePreview() throws Exception {
        try (Harness h = new Harness()) {
            var current = h.startIdle(1);
            var owner = new PusherInfo(h.owner.uuid(), h.owner.name());
            var before = h.service.buildInitialStateFor(h.listener);
            h.service.addIdlePlaySource(idlePlaylist(43, 1), owner);
            assertTrue(h.previews.isEmpty(), "An unrelated source must not reroll the preview");
            h.service.removeIdlePlaySource(42, Playlist.class, owner);
            var reassigned = h.service.buildInitialStateFor(h.listener);
            assertEquals("netease:playlist:43", reassigned.getNextIdle().getPlaybackSource().reference());
            assertEquals(before.getPreviewRevision() + 1, reassigned.getPreviewRevision());
            h.service.addIdlePlaySource(idlePlaylist(43, 2), indi.mopelotus.musichud.beans.api.IdlePlayMode.SEQUENTIAL, owner);
            var replaced = h.service.buildInitialStateFor(h.listener);
            assertEquals("netease:track:2", replaced.getNextIdle().getSourceRef());
            assertEquals("SEQUENTIAL", replaced.getNextIdle().getPlaybackSource().mode());
            h.service.removeAllIdlePlaySource(owner);
            var cleared = h.service.buildInitialStateFor(h.listener);
            assertSame(MusicDetail.NONE, cleared.getNextIdle());
            assertEquals(before.getPreviewRevision() + 3, cleared.getPreviewRevision());
            assertEquals(6, h.previews.size());
            assertSame(MusicDetail.NONE, h.previews.getLast().music());
            assertSame(current, cleared.getPlaybackSession());
            assertTrue(h.sessions.isEmpty());
            assertEquals(1, h.resolvers.size());
        }
    }

    @Test void addingTheFirstIdleSourceDuringManualPlaybackPublishesItsPreview() throws Exception {
        try (Harness h = new Harness()) {
            var current = h.start();
            h.service.addIdlePlaySource(idlePlaylist(42, 9), new PusherInfo(h.owner.uuid(), h.owner.name()));
            assertEquals(2, h.previews.size());
            assertTrue(h.previews.getFirst().matches(current));
            assertEquals("netease:track:9", h.previews.getFirst().music().getSourceRef());
            assertSame(current, h.service.buildInitialStateFor(h.listener).getPlaybackSession());
        }
    }

    @Test void leavingOwnerReroutesThePreviewToASurvivingSource() throws Exception {
        try (Harness h = new Harness()) {
            var current = h.startIdle(1);
            h.service.addIdlePlaySource(idlePlaylist(43, 8), new PusherInfo(h.listener.uuid(), h.listener.name()));
            ServerPlayerRegistry.getInstance().leave(h.owner);
            h.service.onPlayersChanged();
            h.service.onPlayersChanged();
            assertEquals(1, h.previews.size(), "Only the remaining player needs the new preview, once");
            assertEquals(h.listener.uuid(), h.previews.getFirst().music().getPusherInfo().getPlayerUUID());
            assertSame(current, h.service.buildInitialStateFor(h.listener).getPlaybackSession());
        }
    }

    @Test void sourceReplacementDuringResolveIsPublishedWithTheIncomingSession() throws Exception {
        try (Harness h = new Harness()) {
            h.duringResolve = () -> h.service.addIdlePlaySource(idlePlaylist(42, 7),
                    new PusherInfo(h.owner.uuid(), h.owner.name()));
            var playing = h.startIdle(1);
            assertEquals("netease:track:1", playing.musicDetail().getSourceRef());
            var state = h.service.buildInitialStateFor(h.listener);
            assertEquals("netease:track:7", state.getNextIdle().getSourceRef());
            assertTrue(h.previews.isEmpty(), "Do not publish a preview against the outgoing session");
            assertEquals(1, h.resolvers.size());
        }
    }

    @Test void rerollIsOwnerOnlyAndDoesNotResolveOrReplaceCurrentSession() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession playing = h.startIdle(3);
            var before = h.service.buildInitialStateFor(h.owner);
            var request = new RotateNextToPlayRequest(playing.sessionId(), playing.sequence(), before.getPreviewRevision());
            assertFalse(h.service.rotateNextToPlay(h.listener, request).extraData());
            assertTrue(h.service.rotateNextToPlay(h.owner, request).extraData());
            var after = h.service.buildInitialStateFor(h.listener);
            assertSame(playing, after.getPlaybackSession());
            assertNotEquals(before.getNextIdle().getSourceRef(), after.getNextIdle().getSourceRef());
            assertEquals(before.getPreviewRevision() + 1, after.getPreviewRevision());
            assertEquals(1, h.resolvers.size());
            assertTrue(h.sessions.isEmpty(), "reroll must not publish an audio switch");
            assertEquals(2, h.previews.size(), "all listeners receive the preview");
            assertFalse(h.service.rotateNextToPlay(h.owner, request).extraData(), "repeated old request is stale");
        }
    }

    @Test void rerollRejectsQueueStopAndMissingAlternativeWithoutChangingPreview() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession playing = h.startIdle(1);
            var before = h.service.buildInitialStateFor(h.owner);
            var request = new RotateNextToPlayRequest(playing.sessionId(), playing.sequence(), before.getPreviewRevision());
            assertFalse(h.service.rotateNextToPlay(h.owner, request).extraData());
            assertEquals(before.getPreviewRevision(), h.service.buildInitialStateFor(h.owner).getPreviewRevision());
            h.service.pushMusicToQueue(playing.musicDetail(), new PusherInfo(h.owner.uuid(), h.owner.name()));
            assertFalse(h.service.rotateNextToPlay(h.owner, request).extraData());
            h.service.reset();
            assertFalse(h.service.rotateNextToPlay(h.owner, request).extraData());
            assertTrue(h.previews.isEmpty());
        }
    }

    @Test void rerollRemainsOrderedAcrossResourceRefresh() throws Exception {
        try (Harness h = new Harness()) {
            PlaybackSession playing = h.startIdle(3);
            var before = h.service.buildInitialStateFor(h.owner);
            var request = new RotateNextToPlayRequest(playing.sessionId(), playing.sequence(), before.getPreviewRevision());
            assertTrue(h.service.rotateNextToPlay(h.owner, request).extraData());
            var selected = h.service.buildInitialStateFor(h.owner);
            var report = new PlaybackResourceFailureMessage(playing.sessionId(), playing.revision());
            h.service.reportPlaybackResourceFailure(h.owner, report);
            h.service.reportPlaybackResourceFailure(h.listener, report);
            h.runNext();
            var refreshed = h.service.buildInitialStateFor(h.owner);
            assertEquals(playing.revision() + 1, refreshed.getPlaybackSession().revision());
            assertEquals(selected.getPreviewRevision(), refreshed.getPreviewRevision());
            assertEquals(selected.getNextIdle().getSourceRef(), refreshed.getNextIdle().getSourceRef());
        }
    }

    private static indi.mopelotus.musichud.server.playback.RadioSchedule radio(java.nio.file.Path dir) throws Exception {
        java.nio.file.Files.writeString(dir.resolve("radio.json"), """
                {"enabled":true,"empty":"RESTART","programs":[{"name":"Station","file":"list.json"}]}
                """);
        java.nio.file.Files.writeString(dir.resolve("list.json"), """
                [{"id":41,"ref":"qq:41","durationMs":60000,"name":"One"},
                 {"id":42,"ref":"netease:42","durationMs":60000,"name":"Two"}]
                """);
        return indi.mopelotus.musichud.server.playback.RadioSchedule.reload(dir, null);
    }

    @Test void radioYieldsToFifoAndReturnsAfterLastRequest(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var previous = MusicHud.getCurrentEnvironment();
        MusicHud.setCurrentEnvironment(Environment.of(Environment.Side.SERVER, Environment.Platform.PAPER));
        try (Harness h = new Harness()) {
            h.service.applyRadio(radio(dir));
            h.workers.submit(h.tasks.remove());
            var session = h.sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(session);
            assertEquals("Station", session.musicDetail().getPusherInfo().getPlayerName());
            assertEquals(42, h.service.getNextIdleMusicDetail().getId());
            assertEquals(1, h.resolvers.size());
            for (long id : List.of(7L, 8L)) {
                h.service.pushMusicToQueue(MusicDetail.fromTuneWeave(id, "qq:" + id, "track", "Manual",
                        60000, Album.NONE, List.of()), new PusherInfo(h.owner.uuid(), h.owner.name()));
            }
            assertFalse(h.sessions.remove().isActive());
            h.workers.submit(h.tasks.remove());
            for (long id : List.of(7L, 8L)) {
                assertEquals(id, h.sessions.poll(2, TimeUnit.SECONDS).musicDetail().getId());
                h.service.voteSkipCurrent(id, h.listener.uuid());
            }
            assertEquals(41, h.sessions.poll(2, TimeUnit.SECONDS).musicDetail().getId());
        } finally {
            MusicHud.setCurrentEnvironment(previous);
        }
    }

    @Test void radioResolutionCannotOverwriteNewRequest(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        try (Harness h = new Harness()) {
            h.duringResolve = () -> {
                h.duringResolve = () -> {};
                h.service.pushMusicToQueue(MusicDetail.fromTuneWeave(23, "qq:23", "track", "Manual",
                        60000, Album.NONE, List.of()), new PusherInfo(h.listener.uuid(), h.listener.name()));
            };
            h.service.applyRadio(radio(dir));
            h.workers.submit(h.tasks.remove()).get(2, TimeUnit.SECONDS);
            assertTrue(h.sessions.isEmpty());
            h.workers.submit(h.tasks.remove());
            assertEquals(23, h.sessions.poll(2, TimeUnit.SECONDS).musicDetail().getId());
        }
    }

    @Test void unplayableRadioBacksOffAndManualRequestsStillWork(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        try (Harness h = new Harness()) {
            var schedule = radio(dir);
            h.failResolution = true;
            h.service.applyRadio(schedule);
            h.workers.submit(h.tasks.remove()).get(2, TimeUnit.SECONDS);
            assertEquals(4, h.resolvers.size());
            h.service.applyRadio(schedule);
            assertTrue(h.tasks.isEmpty());
            h.failResolution = false;
            assertEquals(1, h.start().musicDetail().getId());
        }
    }

    @Test void radioCannotPreemptPlayerIdleOrDependOnAnOfflineOwner(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        try (Harness h = new Harness()) {
            var schedule = radio(dir);
            var idle = h.startIdle(1);
            h.service.applyRadio(schedule);
            assertTrue(h.tasks.isEmpty());
            assertEquals(idle, h.service.getCurrentPlaybackSession());
            ServerPlayerRegistry.getInstance().leave(h.owner);
            ServerPlayerRegistry.getInstance().leave(h.listener);
            h.service.onPlayersChanged();
            h.service.applyRadio(schedule);
            assertFalse(h.service.getCurrentPlaybackSession().isActive());
            assertEquals(1, h.resolvers.size());
            ServerPlayerRegistry.getInstance().join(h.listener);
            h.service.applyRadio(schedule);
            while (!h.tasks.isEmpty()) h.workers.submit(h.tasks.remove());
            while (true) {
                var next = h.listenerSessions.poll(2, TimeUnit.SECONDS);
                assertNotNull(next);
                if (next.sequence() <= idle.sequence() || !next.isActive()) continue;
                assertEquals(41, next.musicDetail().getId());
                assertEquals(h.listener.uuid(), h.resolvers.getLast());
                break;
            }
        }
    }

    private static final class Harness implements AutoCloseable, IServerNetworkService {
        final Player owner = new Player(UUID.randomUUID(), "owner");
        final Player listener = new Player(UUID.randomUUID(), "listener");
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
        final BlockingQueue<PlaybackSession> sessions = new LinkedBlockingQueue<>();
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        volatile Thread pusher;
        final BlockingQueue<PlaybackSession> syncSessions = new LinkedBlockingQueue<>();
        final BlockingQueue<PlaybackSession> listenerSessions = new LinkedBlockingQueue<>();
        final List<S2CPayload> sent = new CopyOnWriteArrayList<>();
        final List<IdlePreview> previews = new CopyOnWriteArrayList<>();
        final List<UUID> resolvers = new CopyOnWriteArrayList<>();
        final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
        final MusicPlayerServerService service;
        volatile boolean failResolution;
        Runnable duringResolve = () -> {};

        Harness() {
            service = new MusicPlayerServerService(forbidden(ServerConfig.class),
                    this, tasks::add);
            ServerPlayerRegistry.getInstance().join(owner);
            ServerPlayerRegistry.getInstance().join(listener);
        }

        PlaybackSession startIdle(int count) throws Exception {
            Playlist playlist = Playlist.fromTuneWeave(42, "netease:playlist:42", "Source", "", count, 0,
                    indi.mopelotus.musichud.beans.user.Profile.ANONYMOUS);
            for (int i = 1; i <= count; i++) playlist.getTracks().add(MusicDetail.fromTuneWeave(i,
                    "netease:track:" + i, "track", "Track " + i, 60_000, Album.NONE, List.of()));
            service.addIdlePlaySource(playlist, new PusherInfo(owner.uuid(), owner.name()));
            Runnable pusher = tasks.poll(2, TimeUnit.SECONDS); assertNotNull(pusher);
            workers.submit(pusher);
            PlaybackSession session = sessions.poll(2, TimeUnit.SECONDS); assertNotNull(session);
            tasks.clear(); // Retire the unrelated source-list debounce in this fixture.
            return session;
        }

        PlaybackSession start() throws Exception {
            return start(false);
        }

        PlaybackSession start(boolean cloud) throws Exception {
            MusicDetail track = MusicDetail.fromTuneWeave(1, "netease:track:1", "track", "Track",
                    60_000, Album.NONE, List.of());
            track.setCloudSource(cloud);
            service.pushMusicToQueue(track, new PusherInfo(owner.uuid(), owner.name()));
            Runnable pusher = tasks.poll(2, TimeUnit.SECONDS);
            assertNotNull(pusher);
            workers.submit(pusher);
            PlaybackSession session = sessions.poll(2, TimeUnit.SECONDS);
            assertNotNull(session, "real queue/resolve/publish path must produce a session");
            return session;
        }

        void runNext() throws Exception {
            Runnable task = tasks.poll(2, TimeUnit.SECONDS);
            assertNotNull(task);
            task.run();
        }

        @Override
        public <T extends S2CPayload> void sendToPlayer(IPlayerClient player, T payload) {
            sent.add(payload);
            if (payload instanceof ResolvePlaybackRequestMessage request) {
                resolvers.add(player.getUUID());
                duringResolve.run();
                if (failResolution) {
                    service.acceptPlaybackResolution(player, ResolvePlaybackResultMessage.failure(
                            request.requestId(), request.revision(), "unavailable"));
                } else {
                    MusicDetail track = request.requestedMusic();
                    var resource = new MusicResourceInfo(track.getId(),
                            "https://8.8.8.8/audio/" + request.revision(), 0, 0,
                            FormatType.AUTO, "", Fee.VIP, track.getDurationMillis());
                    service.acceptPlaybackResolution(player, ResolvePlaybackResultMessage.success(
                            request.requestId(), request.revision(), new PlaybackResolution(track, resource)));
                }
            } else if (payload instanceof SyncCurrentPlayingMessage sync) {
                syncSessions.add(sync.playbackSession());
            } else if (payload instanceof UpdateNextToPlayMessage update) {
                previews.add(update.preview());
            } else if (payload instanceof SwitchMusicMessage update) {
                if (player.getUUID().equals(owner.uuid())) {
                    pusher = Thread.currentThread();
                    messages.add(update.message());
                    sessions.add(update.playbackSession());
                }
                if (player.getUUID().equals(listener.uuid())) listenerSessions.add(update.playbackSession());
            }
        }

        @Override
        public void close() {
            service.reset();
            workers.shutdownNow();
            workers.close();
            ServerPlayerRegistry.getInstance().leave(owner);
            ServerPlayerRegistry.getInstance().leave(listener);
        }
    }

    private static <T> T forbidden(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> { throw new AssertionError("Unexpected dependency call: " + method); }));
    }

    private record Player(UUID uuid, String name) implements IPlayerClient {
        public UUID getUUID() { return uuid; }
        public String getName() { return name; }
        public ClientType getClientType() { return ClientType.REMOTE; }
    }
}
