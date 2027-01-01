package indi.mopelotus.musichud.server.api;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.IdlePlaySource;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.music.actions.MessagedResult;
import indi.mopelotus.musichud.interfaces.RegisterMark;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.interfaces.ServerRegister;
import indi.mopelotus.musichud.network.IPlayerClient;
import indi.mopelotus.musichud.network.IServerNetworkService;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.PlaybackResourceFailureMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.c2s.ResolvePlaybackResultMessage;
import indi.mopelotus.musichud.network.payloads.pushMessages.s2c.*;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.GetInitialStateResponse;
import indi.mopelotus.musichud.platform.Environment;
import indi.mopelotus.musichud.server.IdleSourceAccessPolicy;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import indi.mopelotus.musichud.server.playback.PlaybackResolveCoordinator;
import indi.mopelotus.musichud.server.playback.RadioSchedule;
import indi.mopelotus.musichud.server.playback.SharedResourceValidator;
import indi.mopelotus.musichud.throwable.MusicResourceLoadingException;
import indi.mopelotus.musichud.utils.IClientDistUtil;
import lombok.*;
import org.apache.logging.log4j.Logger;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class MusicPlayerServerService {
    private final ServerConfig serverConfig;
    private static final ServerPlayerRegistry playerRegistry = ServerPlayerRegistry.getInstance();
    private static final long DEBOUNCE_DELAY_MILLIS = 500;
    private static volatile MusicPlayerServerService instance;
    final Map<PusherInfo, Set<IdlePlaySource>> idlePlaySources = new ConcurrentHashMap<>();
    private final CurrentVoteInfo currentVoteInfo = new CurrentVoteInfo();
    private final Logger logger = MusicHud.getLogger(MusicPlayerServerService.class);
    private final IServerNetworkService serverNetworkService;
    private final PlaybackResolveCoordinator playbackResolveCoordinator;
    private final java.util.concurrent.Executor workerExecutor;

    private MusicPlayerServerService() {
        this(ServerConfig.getInstance(),
                IServerNetworkService.getInstance(), MusicHud.EXECUTOR);
    }

    MusicPlayerServerService(ServerConfig config,
                             IServerNetworkService network, java.util.concurrent.Executor executor) {
        serverConfig = Objects.requireNonNull(config);
        serverNetworkService = Objects.requireNonNull(network);
        workerExecutor = Objects.requireNonNull(executor);
        playbackResolveCoordinator = new PlaybackResolveCoordinator(
                network::sendToPlayer, Duration.ofSeconds(10), playerRegistry::contains);
    }
    private final AtomicInteger debounceToken = new AtomicInteger(0);
    private final AtomicInteger pusherGeneration = new AtomicInteger(0);
    private final AtomicLong playbackSequence = new AtomicLong();
    private final Map<SessionRevision, Set<UUID>> playbackFailureReports = new ConcurrentHashMap<>();
    private final Set<SessionRevision> playbackRefreshes = ConcurrentHashMap.newKeySet();
    private volatile int runningPusherGeneration = -1;
    /** Null means no request. A silent skip deliberately carries an empty message. */
    private String pendingSwitchMessage;

    private RadioSchedule radio;
    private RadioSchedule.Cursor cursor;
    private RadioSchedule.Slot radioSlot;
    private int failedRadioTracks;
    private long retryRadioAt;
    private int monitorGeneration;
    private boolean monitoring;
    private boolean radioReady;
    private boolean invalidRadio;

    private void monitorRadio(int token) {
        RadioSchedule previous;
        synchronized (this) {
            if (token != monitorGeneration || !monitoring) return;
            previous = radio;
        }
        RadioSchedule loaded = previous;
        boolean invalid = false;
        try {
            loaded = RadioSchedule.reload(MusicHud.getConfigDirectory().resolve("musichud-tuneweave/radio"), previous);
        } catch (Exception error) {
            invalid = true;
        }
        synchronized (this) {
            if (token != monitorGeneration || !monitoring || playerRegistry.players().isEmpty()) return;
            if (invalid && !invalidRadio) logger.warn("Invalid radio configuration or track list, keeping last valid schedule");
            invalidRadio = invalid;
            applyRadio(loaded);
            java.util.concurrent.CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS, workerExecutor)
                    .execute(() -> monitorRadio(token));
        }
    }

    synchronized void applyRadio(RadioSchedule loaded) {
        long now = System.currentTimeMillis();
        if (radio != loaded) {
            radio = loaded;
            cursor = radio == null ? null : radio.new Cursor();
            failedRadioTracks = 0;
            retryRadioAt = 0;
            if (radioSlot != null) {
                stopSendingMusic();
                if (!playerRegistry.players().isEmpty() && (!musicQueue.isEmpty() || !idlePlaySources.isEmpty()))
                    updateContinuable(true);
            }
        }
        if (cursor == null || playerRegistry.players().isEmpty()) return;
        cursor.connected(now);
        radioReady = true;
        if (!continuable && now >= retryRadioAt && cursor.at(now) != null) updateContinuable(true);
    }

    private void stopRadioMonitor() {
        monitoring = false;
        radioReady = false;
        monitorGeneration++;
        if (cursor != null) cursor.disconnected(System.currentTimeMillis());
    }

    private MusicDetail idlePreview() {
        if (radioSlot != null && (radio.radioFirst() || preload == IdleSelection.NONE)) return radioSlot.next();
        return preload.track();
    }

    private Runnable createMusicPusher(int generation) {
        return new Runnable() {

        @Override
        public void run() {
            Thread thread = Thread.currentThread();
            thread.setName("MHWorker-Music-Data-Pusher");
            synchronized (MusicPlayerServerService.this) {
                if (!continuable || generation != pusherGeneration.get()) return;
                pusherThread = thread;
                pusherThreadRunning = true;
            }
            String message = "";
            while (MusicPlayerServerService.this.continuable && generation == pusherGeneration.get()) {
                MusicDetail switchedToPlay = null;
                RadioSchedule.Slot slot = null;
                try {
                    synchronized (MusicPlayerServerService.this) {
                        if (!continuable || generation != pusherGeneration.get()) break;
                        transitioningGeneration = generation;
                        pendingSwitchMessage = null;
                        radioSlot = null;
                        if (musicQueue.isEmpty()) {
                            ensureIdleSelection();
                            long now = System.currentTimeMillis();
                            if (cursor != null && radioReady && now >= retryRadioAt && !playerRegistry.players().isEmpty()
                                    && (preload == IdleSelection.NONE || radio.radioFirst())) {
                                radioSlot = slot = cursor.at(now);
                            }
                            switchedToPlay = slot == null ? preload.track() : slot.track();
                            if (switchedToPlay.equals(MusicDetail.NONE)) {
                                // Retire atomically with the empty selection. A new source
                                // added after this point must be able to start its own worker.
                                finishMusicPusher(generation, thread);
                                break;
                            }
                            if (slot == null) {
                                preload = selectIdleMusic(null, null).orElse(IdleSelection.NONE);
                            }
                        } else {
                            switchedToPlay = musicQueue.remove().musicDetail();
                            ensureIdleSelection();
                            serverNetworkService.sendToPlayers(playerRegistry.players(),
                                    new RefreshMusicQueueMessage(musicQueue));
                        }
                    }

                    MusicDetail requestedMusic = switchedToPlay;
                    UUID ownerId = requestedMusic.getPusherInfo().getPlayerUUID();
                    if (requestedMusic.isCloudSource() && !playerRegistry.contains(ownerId)) {
                        serverNetworkService.sendToPlayers(playerRegistry.players(),
                                new CommonNotificationMessage(MessagedResult.fail(
                                        MusicHud.MOD_ID + ".text.resourceOwnerUnavailable", null)));
                        logger.info("Skipped owner-scoped cloud resource because owner {} is offline",
                                ownerId);
                        continue;
                    }
                    long expires = slot == null ? Long.MAX_VALUE : slot.end();
                    PlaybackSession playbackSession = resolvePlaybackSession(
                            UUID.randomUUID(), playbackSequence.incrementAndGet(),
                            0, requestedMusic, slot == null ? null :
                                    java.time.Instant.ofEpochMilli(slot.start()).atZone(java.time.ZoneOffset.UTC),
                            () -> continuable && generation == pusherGeneration.get() && System.currentTimeMillis() < expires)
                            .orElseThrow(() -> new MusicResourceLoadingException(
                                    new IllegalStateException("No client could resolve public playback"),
                                    requestedMusic, false));
                    if (!continuable || generation != pusherGeneration.get()) {
                        break;
                    }
                    switchedToPlay = playbackSession.musicDetail();
                    synchronized (MusicPlayerServerService.this) {
                        if (!continuable || generation != pusherGeneration.get()) break;
                        if (slot != null) {
                            long now = System.currentTimeMillis();
                            if (now >= slot.end()) continue;
                            if (now - slot.start() >= switchedToPlay.getDurationMillis())
                                throw new IllegalArgumentException("Radio duration mismatch");
                            failedRadioTracks = 0;
                        }
                        // The source list can change while a client resolves the new track.
                        ensureIdleSelection();
                        currentVoteInfo.resetTo(switchedToPlay);
                        haveSentMusic = true;
                        currentPlaybackSession = playbackSession;
                        nextIdleMusicDetail = idlePreview();
                        nextIdleRevision++;
                        transitioningGeneration = -1;
                        playbackResolveCoordinator.cancelStaleRequests();
                        playbackFailureReports.clear();
                        serverNetworkService.sendToPlayers(
                                playerRegistry.players(),
                                new SwitchMusicMessage(playbackSession, nextIdleMusicDetail, message, nextIdleRevision));
                    }
                    message = "";
                    logger.info("Switched to music: {} (ID: {})", switchedToPlay.getName(), switchedToPlay.getId());
                    message = awaitCurrentTrack(generation, slot == null ? switchedToPlay.getDurationMillis() + 1000L
                            : Math.min(slot.end(), slot.start() + switchedToPlay.getDurationMillis()) - System.currentTimeMillis());
                } catch (Exception e) {
                    if (!continuable || generation != pusherGeneration.get()) break;
                    if (slot != null) {
                        synchronized (MusicPlayerServerService.this) {
                            if (generation != pusherGeneration.get()) break;
                            long now = System.currentTimeMillis();
                            if (now < slot.end()) cursor.advance(slot, now);
                            if (++failedRadioTracks >= Math.min(5, slot.size())) {
                                retryRadioAt = now + 60_000;
                                failedRadioTracks = 0;
                                logger.warn("No playable radio track, retrying in one minute");
                            }
                        }
                        continue;
                    }
                    String message1;
                    if (e instanceof MusicResourceLoadingException e1 && e1.isUsingSubstitute()) {
                        message1 = MusicHud.MOD_ID + ".text.substituteMusicPushError";
                    } else {
                        message1 = MusicHud.MOD_ID + ".text.musicPushError";
                    }
                    serverNetworkService.sendToPlayers(
                            playerRegistry.players(),
                            new CommonNotificationMessage(MessagedResult.fail(message1, null))
                    );
                    logger.error("Failed to push music: {} (id: {})",
                            switchedToPlay != null ? switchedToPlay.getName() : "null",
                            switchedToPlay != null ? switchedToPlay.getId() : "-1",
                            e);
                    try {
                        //noinspection BusyWait
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
            finishMusicPusher(generation, thread);
            logger.info("Music Pusher stopped");
        }

        };
    }

    /** Beta 1 skip handoff (Ephern/MusicHud 7cd9e2fb), serialized with public session changes. */
    private synchronized void requestSkip(String message) {
        if (!continuable || !currentPlaybackSession.isActive() || pendingSwitchMessage != null
                || transitioningGeneration == pusherGeneration.get()) return;
        pendingSwitchMessage = message;
        notifyAll();
    }

    /** Only an explicit skip or the deadline can advance a live session. */
    private synchronized String awaitCurrentTrack(int generation, long millis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (continuable && generation == pusherGeneration.get()) {
            long remaining = deadline - System.nanoTime();
            if (pendingSwitchMessage != null || remaining <= 0) {
                transitioningGeneration = generation;
                long now = System.currentTimeMillis();
                if (radioSlot != null && now < radioSlot.end()) cursor.advance(radioSlot, now);
                String message = pendingSwitchMessage;
                pendingSwitchMessage = null;
                return Objects.requireNonNullElse(message, "");
            }
            try {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            } catch (InterruptedException ignored) {
                // Shutdown retires the generation. A stray interrupt cannot consume a second track.
            }
        }
        return "";
    }

    private String votePassedMessage() {
        if (MusicHud.getCurrentEnvironment().getSide() != Environment.Side.CLIENT
                || (IClientDistUtil.getInstance().inIntegratedServer() && !IClientDistUtil.getInstance().inSinglePlayer())) {
            return MusicHud.MOD_ID + ".text.votePassed";
        }
        return "";
    }

    private record IdleSelection(IdlePlaySource source, MusicDetail track) {
        static final IdleSelection NONE = new IdleSelection(null, MusicDetail.NONE);
    }

    /** The source snapshot owns the pick, even if another playlist contains the same track. */
    private void ensureIdleSelection() {
        if (preload != IdleSelection.NONE) {
            PusherInfo owner = preload.track().getPusherInfo();
            if (playerRegistry.contains(owner.getPlayerUUID())
                    && idlePlaySources.getOrDefault(owner, Set.of()).stream()
                    .anyMatch(source -> source == preload.source())) return;
        }
        preload = selectIdleMusic(null, null).orElse(IdleSelection.NONE);
    }

    private void publishIdleSelection(PlaybackSession current) {
        nextIdleMusicDetail = idlePreview();
        serverNetworkService.sendToPlayers(playerRegistry.players(), new UpdateNextToPlayMessage(
                new IdlePreview(current.sessionId(), current.sequence(), ++nextIdleRevision, nextIdleMusicDetail)));
    }

    /** Choose an online owner fairly, then weight that owner's ready sources by eligible track count. */
    private Optional<IdleSelection> selectIdleMusic(UUID onlyOwner, String excludedReference) {
        var owners = idlePlaySources.entrySet().stream()
                .filter(entry -> playerRegistry.contains(entry.getKey().getPlayerUUID()))
                .filter(entry -> onlyOwner == null || onlyOwner.equals(entry.getKey().getPlayerUUID()))
                .filter(entry -> entry.getValue().stream().anyMatch(source -> eligibleTrackCount(source, excludedReference) > 0))
                .toList();
        if (owners.isEmpty()) return Optional.empty();
        var owner = owners.get(MusicHud.RANDOM.nextInt(owners.size()));
        var sources = List.copyOf(owner.getValue());
        long total = sources.stream().mapToLong(source -> eligibleTrackCount(source, excludedReference)).sum();
        long choice = MusicHud.RANDOM.nextLong(total);
        for (IdlePlaySource source : sources) {
            choice -= eligibleTrackCount(source, excludedReference);
            if (choice >= 0) continue;
            return sequentialProgress.select(source, owner.getKey().getPlayerUUID(), MusicHud.RANDOM, excludedReference).map(track -> {
                MusicDetail selected = track.withPlaybackSource(PlaybackSource.from(
                        source.getMusicCollection(), source.getMode().name()));
                selected.setPusherInfo(owner.getKey());
                return new IdleSelection(source, selected);
            });
        }
        return Optional.empty();
    }

    private long eligibleTrackCount(IdlePlaySource source, String excludedReference) {
        if (!source.isDataLoaded() || source.getMusicCollection() == null) return 0;
        return source.getMusicCollection().getMusicDetails().stream()
                .filter(track -> !track.getSourceRef().equals(excludedReference)).count();
    }

    public synchronized MessagedResult<Boolean> rotateNextToPlay(IPlayerClient player,
            indi.mopelotus.musichud.network.payloads.requestResponseCycle.RotateNextToPlayRequest request) {
        PlaybackSession current = currentPlaybackSession;
        if (!(playerRegistry.sessionToken(player.getUUID()) instanceof IPlayerClient registered)
                || registered.connectionIdentity() != player.connectionIdentity() || !player.isConnected()
                || !current.isActive() || !continuable
                || transitioningGeneration == pusherGeneration.get() || !musicQueue.isEmpty()
                || !current.sessionId().equals(request.getSessionId()) || current.sequence() != request.getSequence()
                || nextIdleRevision != request.getPreviewRevision()) {
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.rotateNextStale", false);
        }
        if (nextIdleMusicDetail.equals(MusicDetail.NONE)
                || !player.getUUID().equals(nextIdleMusicDetail.getPusherInfo().getPlayerUUID())) {
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.rotateNextNotOwned", false);
        }
        var selected = selectIdleMusic(player.getUUID(), nextIdleMusicDetail.getSourceRef());
        if (selected.isEmpty()) return MessagedResult.fail(MusicHud.MOD_ID + ".text.rotateNextNoAlternative", false);
        preload = selected.get();
        publishIdleSelection(current);
        return MessagedResult.success(true);
    }
    @Getter
    Queue<QueueItem> musicQueue = new java.util.concurrent.ConcurrentLinkedQueue<>();
    volatile boolean continuable;
    @Getter
    private volatile PlaybackSession currentPlaybackSession = PlaybackSession.NONE;
    @Getter
    private volatile MusicDetail nextIdleMusicDetail = MusicDetail.NONE;
    private long nextIdleRevision;
    private final indi.mopelotus.musichud.server.playback.IdleSequentialProgress sequentialProgress =
            new indi.mopelotus.musichud.server.playback.IdleSequentialProgress();
    private int transitioningGeneration = -1;
    private IdleSelection preload = IdleSelection.NONE;
    private volatile Thread pusherThread;
    private volatile boolean pusherThreadRunning = false;
    private boolean haveSentMusic = false;

    public static MusicPlayerServerService getInstance() {
        if (instance == null) {
            synchronized (MusicPlayerServerService.class) {
                if (instance == null) {
                    instance = new MusicPlayerServerService();
                }
            }
        }
        return instance;
    }

    private synchronized void updateContinuable(boolean continuable) {
        if (continuable) {
            this.continuable = true;
            startMusicPusher();
        } else {
            // A client/world disconnect must wake a pusher that is sleeping
            // for the previous track, otherwise the next world inherits a
            // live-but-stale thread and queued requests appear to do nothing.
            stopSendingMusic();
        }
    }

    public synchronized PlaybackSession getCurrentPlaybackSession() { return currentPlaybackSession; }
    public synchronized MusicDetail getNextIdleMusicDetail() { return nextIdleMusicDetail; }
    public java.util.Queue<QueueItem> getMusicQueue() { return musicQueue; }
    /** Administrator-only server control; never resolves provider media itself. */
    public synchronized void forceSkipCurrent() {
        requestSkip("");
    }

    private void startMusicPusher() {
        synchronized (this) {
            if (pusherThreadRunning && runningPusherGeneration == pusherGeneration.get()) {
                return;
            }
            int generation = pusherGeneration.incrementAndGet();
            runningPusherGeneration = generation;
            pusherThreadRunning = true;
            workerExecutor.execute(createMusicPusher(generation));
        }
    }

    private synchronized void finishMusicPusher(int generation, Thread thread) {
        if (generation == pusherGeneration.get()) stopSendingMusic();
        if (pusherThread == thread && runningPusherGeneration == generation) {
            pusherThread = null;
            pusherThreadRunning = false;
        }
    }

    private synchronized void stopSendingMusic() {
        radioSlot = null;
        pendingSwitchMessage = null;
        pusherGeneration.incrementAndGet();
        this.continuable = false;
        if (pusherThread != null) {
            pusherThread.interrupt();
        }
        PlaybackSession stoppedSession = PlaybackSession.stopped(playbackSequence.incrementAndGet());
        if (haveSentMusic) {
            haveSentMusic = false;
            serverNetworkService.sendToPlayers(
                    playerRegistry.players(),
                    new SwitchMusicMessage(stoppedSession, MusicDetail.NONE, "", ++nextIdleRevision)
            );
            currentVoteInfo.resetTo(MusicDetail.NONE);
        }
        currentPlaybackSession = stoppedSession;
        preload = IdleSelection.NONE;
        nextIdleMusicDetail = MusicDetail.NONE;
        playbackResolveCoordinator.cancelStaleRequests();
        playbackFailureReports.clear();
        playbackRefreshes.clear();
    }

    /** A backend switch keeps the proxy session, including its stopped state and preview revision. */
    public synchronized void sendBackendSnapshot(IPlayerClient player) {
        if (!(playerRegistry.sessionToken(player.getUUID()) instanceof IPlayerClient registered)
                || registered.connectionIdentity() != player.connectionIdentity() || !player.isConnected()) return;
        var state = buildInitialStateFor(player);
        serverNetworkService.sendToPlayer(player, new SyncCurrentPlayingMessage(
                state.getPlaybackSession(), state.getNextIdle(), state.getPreviewRevision()));
        serverNetworkService.sendToPlayer(player, new RefreshMusicQueueMessage(state.getQueue()));
        serverNetworkService.sendToPlayer(player, new UpdateAllIdlePlaySourcesMessage(
                state.getPlaylistSources(), state.getAlbumSources()));
    }

    public synchronized void sendSyncPlayingStatusToPlayer(IPlayerClient player) {
        serverNetworkService.sendToPlayer(player,
                new RefreshMusicQueueMessage(musicQueue));
        sendUpdateAllIdlePlaySourcesMessageTo(Collections.singleton(player));
        if (currentPlaybackSession.isActive()) {
            haveSentMusic = true;
            serverNetworkService.sendToPlayer(player,
                    new SyncCurrentPlayingMessage(currentPlaybackSession, nextIdleMusicDetail, nextIdleRevision));
        }
    }

    public void sendUpdateAllIdlePlaySourcesMessageTo(Collection<IPlayerClient> players) {
        for (IPlayerClient player : players) {
            IdleSourcesData idleSourcesData = buildIdleSourcesData(player.getUUID());
            serverNetworkService.sendToPlayer(player,
                    new UpdateAllIdlePlaySourcesMessage(idleSourcesData.playlistSources(), idleSourcesData.albumSources()));
        }
    }

    private IdleSourcesData buildIdleSourcesData(UUID viewerId) {
        List<Playlist> publicPlaylists = new ArrayList<>();
        List<Playlist> privatePlaylists = new ArrayList<>();
        List<Album> albums = new ArrayList<>();
        for (IdlePlaySource playSource : idlePlaySources.values().stream().flatMap(Collection::stream).toList()) {
            MusicCollection musicCollection = playSource.getMusicCollection();
            PusherInfo pusherInfo = playSource.getPusherInfo();
            if (musicCollection instanceof Playlist playlist) {
                if (playlist.getPrivacy() == Privacy.PUBLIC) {
                    publicPlaylists.add(playlist.copyWithPusherInfo(pusherInfo));
                } else {
                    privatePlaylists.add(playlist.copyWithPusherInfo(pusherInfo));
                }
            } else if (musicCollection instanceof Album album) {
                albums.add(album.copyWithPusherInfo(pusherInfo));
            } else {
                throw new IllegalArgumentException("Invalid music collection type");
            }
        }

        List<Playlist> processedPrivatePlaylists = new ArrayList<>();
        for (Playlist playlist : privatePlaylists) {
            PusherInfo pusherInfo = playlist.getPusherInfo();
            if (IdleSourceAccessPolicy.canViewPrivateSource(pusherInfo, viewerId)) {
                processedPrivatePlaylists.add(playlist);
            } else {
                processedPrivatePlaylists.add(playlist.copyWithSensitiveErased());
            }
        }
        processedPrivatePlaylists.addAll(publicPlaylists);
        return new IdleSourcesData(processedPrivatePlaylists, albums);
    }

    public synchronized GetInitialStateResponse buildInitialStateFor(IPlayerClient player) {
        // Wait for the peer to complete its handshake before asking it to resolve the first track.
        if (instance == this && !monitoring && playerRegistry.contains(player.getUUID())) {
            monitoring = true;
            int token = ++monitorGeneration;
            workerExecutor.execute(() -> monitorRadio(token));
        }
        IdleSourcesData idleSourcesData = buildIdleSourcesData(player.getUUID());
        return new GetInitialStateResponse(
                currentPlaybackSession,
                nextIdleMusicDetail,
                new ArrayDeque<>(musicQueue),
                idleSourcesData.playlistSources(),
                idleSourcesData.albumSources(), nextIdleRevision
        );
    }

    private void idleSourcesChanged() {
        // A transition will publish its own preview alongside the incoming session.
        if (currentPlaybackSession.isActive() && transitioningGeneration != pusherGeneration.get()
                && pendingSwitchMessage == null) {
            IdleSelection previous = preload;
            ensureIdleSelection();
            if (preload != previous) publishIdleSelection(currentPlaybackSession);
        }
        final int token = debounceToken.incrementAndGet();
        workerExecutor.execute(() -> {
            try {
                Thread.sleep(DEBOUNCE_DELAY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (debounceToken.get() == token) {
                sendUpdateAllIdlePlaySourcesMessageTo(playerRegistry.players());
            }
        });
    }

    public synchronized MessagedResult<Void> pushMusicToQueue(MusicDetail musicDetail, PusherInfo pusherInfo) {
        if (musicDetail == null) return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueInvalidResource", null);
        String reference = musicDetail.getSourceRef();
        if (reference.isBlank() || reference.length() > 512 || !reference.contains(":")) {
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueInvalidResource", null);
        }
        if (!Set.of("track", "video", "podcast_episode", "radio_station")
                .contains(musicDetail.getSourceKind())) {
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueInvalidResource", null);
        }
        if (musicDetail.getName().isBlank() || musicDetail.getName().length() > 500
                || musicDetail.getDurationMillis() <= 0
                || musicDetail.getDurationMillis() > 24 * 60 * 60 * 1000) {
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueInvalidResource", null);
        }
        musicDetail.setPusherInfo(pusherInfo);
        musicQueue.add(new QueueItem(musicDetail, UUID.randomUUID()));
        if (radioSlot != null && (!radio.finishTrack() || transitioningGeneration == pusherGeneration.get()))
            stopSendingMusic();
        serverNetworkService.sendToPlayers(playerRegistry.players(),
                new RefreshMusicQueueMessage(musicQueue));
        updateContinuable(true);
        return MessagedResult.success(null);
    }

    /** Ephern/MusicHud Beta 1 queue ownership/result flow; TuneWeave public track binding. */
    public synchronized MessagedResult<Void> removeMusicDetailFromQueue(long id, UUID queueUniqueID, UUID playerUUID) {
        QueueItem target = null;
        for (QueueItem queueItem : musicQueue) {
            if (queueItem.musicDetail().getId() == id && queueItem.queueUniqueID().equals(queueUniqueID)) {
                target = queueItem;
                break;
            }
        }
        if (target == null) {
            logger.warn("Failed to remove music from queue: id {} with queue unique id {} not found", id, queueUniqueID);
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueRemoveNotFound", null);
        }
        PusherInfo pusher = target.musicDetail().getPusherInfo();
        if (pusher != null && playerUUID.equals(pusher.getPlayerUUID())) {
            musicQueue.remove(target);
            serverNetworkService.sendToPlayers(playerRegistry.players(), new RefreshMusicQueueMessage(musicQueue));
            return MessagedResult.success(null);
        } else {
            logger.warn("Player {} tried to remove music {} (id: {}) not pushed by them", playerUUID,
                    target.musicDetail().getName(), id);
            return MessagedResult.fail(MusicHud.MOD_ID + ".text.queueRemoveNotOwned", null);
        }
    }

    public synchronized void addIdlePlaySource(MusicCollection submitted, PusherInfo pusherInfo) {
        addIdlePlaySource(submitted, indi.mopelotus.musichud.beans.api.IdlePlayMode.RANDOM, pusherInfo);
    }

    public synchronized void addIdlePlaySource(MusicCollection submitted, indi.mopelotus.musichud.beans.api.IdlePlayMode mode, PusherInfo pusherInfo) {
        MusicCollection collection = indi.mopelotus.musichud.server.playback.IdleSourceSnapshotValidator.copy(submitted, pusherInfo);
        IdlePlaySource idlePlaySource = new IdlePlaySource(collection.getId(), collection.getClass(), mode);
        idlePlaySource.setPusherInfo(pusherInfo);
        idlePlaySource.useClientCollection(collection);
        idlePlaySources.compute(pusherInfo, (owner, previous) -> {
            Set<IdlePlaySource> updated = previous == null ? new HashSet<>() : new HashSet<>(previous);
            if (!updated.contains(idlePlaySource) && updated.size() >= 50) throw new IllegalArgumentException("Too many idle sources");
            updated.remove(idlePlaySource);
            updated.add(idlePlaySource);
            return Set.copyOf(updated);
        });
        updateContinuable(true);
        idleSourcesChanged();
    }

    public synchronized void removeIdlePlaySource(long id, Class<?> musicCollectionClass, PusherInfo pusherInfo) {
        idlePlaySources.computeIfPresent(pusherInfo, (owner, previous) -> {
            Set<IdlePlaySource> musicCollections = new HashSet<>(previous);
            IdlePlaySource idlePlaySource = new IdlePlaySource(id, musicCollectionClass);
            idlePlaySource.setPusherInfo(pusherInfo);
            musicCollections.remove(idlePlaySource);
            return musicCollections.isEmpty() ? null : Set.copyOf(musicCollections);
        });
        idleSourcesChanged();
    }

    public synchronized void voteSkipCurrent(long id, UUID playerUUID) {
        if (transitioningGeneration == pusherGeneration.get() || pendingSwitchMessage != null) return;
        currentVoteInfo.vote(id, playerUUID);
    }

    public void acceptPlaybackResolution(IPlayerClient resolver, ResolvePlaybackResultMessage result) {
        playbackResolveCoordinator.accept(resolver, result);
    }

    public void reportPlaybackResourceFailure(IPlayerClient player,
                                              PlaybackResourceFailureMessage report) {
        PlaybackSession current = currentPlaybackSession;
        if (!current.isActive() || !current.sessionId().equals(report.sessionId())
                || current.revision() != report.revision()
                || !playerRegistry.contains(player.getUUID())) {
            return;
        }
        SessionRevision key = new SessionRevision(report.sessionId(), report.revision());
        Set<UUID> reporters = playbackFailureReports.computeIfAbsent(
                key, ignored -> ConcurrentHashMap.newKeySet());
        reporters.add(player.getUUID());
        int onlinePlayers = Math.max(1, playerRegistry.players().size());
        int threshold = Math.min(2, onlinePlayers);
        if (reporters.size() < threshold || !playbackRefreshes.add(key)) {
            return;
        }
        workerExecutor.execute(() -> refreshPlaybackSession(current, key));
    }

    private void refreshPlaybackSession(PlaybackSession staleSession, SessionRevision failureKey) {
        try {
            Optional<PlaybackSession> refreshed = resolvePlaybackSession(
                    staleSession.sessionId(), staleSession.sequence(),
                    staleSession.revision() + 1,
                    staleSession.musicDetail(), staleSession.startTime(),
                    () -> isCurrentSession(staleSession));
            if (refreshed.isEmpty()) return;
            synchronized (this) {
                if (!isCurrentSession(staleSession)) {
                    return;
                }
                currentPlaybackSession = refreshed.get();
                playbackResolveCoordinator.cancelStaleRequests();
                serverNetworkService.sendToPlayers(
                        playerRegistry.players(),
                        new SwitchMusicMessage(refreshed.get(), nextIdleMusicDetail, "", nextIdleRevision));
            }
        } finally {
            playbackFailureReports.remove(failureKey);
            playbackRefreshes.remove(failureKey);
        }
    }

    private boolean isCurrentSession(PlaybackSession expected) {
        PlaybackSession current = currentPlaybackSession;
        return current.isActive() && current.sessionId().equals(expected.sessionId())
                && current.sequence() == expected.sequence() && current.revision() == expected.revision();
    }

    private Optional<PlaybackSession> resolvePlaybackSession(UUID sessionId, long sequence,
                                                             int revision,
                                                             MusicDetail requested,
                                                             ZonedDateTime startTime,
                                                             java.util.function.BooleanSupplier stillCurrent) {
        if (!stillCurrent.getAsBoolean()) return Optional.empty();
        List<IPlayerClient> onlinePlayers = playerRegistry.players();
        List<IPlayerClient> candidates = PlaybackResolveCoordinator.eligibleResolvers(
                onlinePlayers, requested);
        for (IPlayerClient candidate : candidates) {
            if (!stillCurrent.getAsBoolean()) return Optional.empty();
            Optional<PlaybackResolution> resolution = playbackResolveCoordinator.resolveWith(
                    candidate, requested, revision, stillCurrent);
            if (resolution.isEmpty()) continue;
            try {
                MusicDetail canonical = resolution.get().musicDetail();
                canonical.setPusherInfo(requested.getPusherInfo());
                ZonedDateTime authoritativeStartTime = startTime == null
                        ? ZonedDateTime.now() : startTime;
                return Optional.of(SharedResourceValidator.createSession(
                        sessionId, sequence, revision, requested, canonical,
                        resolution.get().resourceInfo(), authoritativeStartTime));
            } catch (IllegalArgumentException error) {
                logger.warn("Rejected invalid public playback resolution from player {}",
                        candidate.getUUID());
            }
        }
        return Optional.empty();
    }

    public synchronized void removeAllIdlePlaySource(PusherInfo pusherInfo) {
        idlePlaySources.remove(pusherInfo);
        idleSourcesChanged();
    }

    public synchronized void reset() {
        stopRadioMonitor();
        radio = null;
        cursor = null;
        sequentialProgress.reset();
        debounceToken.incrementAndGet();
        musicQueue.clear();
        idlePlaySources.clear();
        stopSendingMusic();
        haveSentMusic = false;
    }

    private record IdleSourcesData(List<Playlist> playlistSources, List<Album> albumSources) {
    }

    private record SessionRevision(UUID sessionId, int revision) {
    }

    synchronized void onPlayersChanged() {
        playbackResolveCoordinator.cancelUnavailableResolvers();
        // Delayed notifications must reconcile against the current registry.
        if (idlePlaySources.keySet().removeIf(owner -> !playerRegistry.contains(owner.getPlayerUUID()))) {
            idleSourcesChanged();
        }
        boolean online = !playerRegistry.players().isEmpty();
        if (!online) stopRadioMonitor();
        updateContinuable(online);
    }

    @RegisterMark
    public static class Register implements ServerRegister {
        @Override
        public void register() {
            playerRegistry.addListener(ignored -> {
                if (instance != null) instance.onPlayersChanged();
            });
        }
    }

    private boolean unpublishedIntegratedWorld() {
        return MusicHud.getCurrentEnvironment().getSide() == Environment.Side.CLIENT
                && IClientDistUtil.getInstance().inSinglePlayer();
    }

    @Getter
    @Setter
    private class CurrentVoteInfo {
        final Set<UUID> votedPlayers = new HashSet<>();
        MusicDetail musicDetail;
        float voteRate;

        public synchronized void vote(long id, UUID playerUUID) {
            if (musicDetail == null || musicDetail == MusicDetail.NONE || musicDetail.getId() != id) {
                return;
            }
            // Unpublished integrated-server worlds skip immediately. A published LAN world
            // still runs inside the host client process, so Side.CLIENT must not bypass voting.
            if (unpublishedIntegratedWorld()) {
                requestSkip("");
                logger.info("Skip current music in unpublished singleplayer");
                return;
            }
            if (!votedPlayers.add(playerUUID)) {
                return;
            }
            voteRate += 1.0f / Math.max(1, playerRegistry.players().size());
            if (!PusherInfo.EMPTY.getPlayerUUID().equals(musicDetail.getPusherInfo().getPlayerUUID())
                    && musicDetail.getPusherInfo().getPlayerUUID().equals(playerUUID)) {
                voteRate += (float) serverConfig.getPusherVoteAdditionalRate();
                logger.info("Pusher player \"{}\" voted for skip current music {}:{}", playerUUID, id, musicDetail.getName());
            } else {
                logger.info("Player \"{}\" voted for skip current music {}:{}", playerUUID, id, musicDetail.getName());
            }
            voteRate = Math.clamp(voteRate, 0.0f, 1.0f);
            if (voteRate >= 0.5f) {
                logger.info("Try to skip current music as voting rate reach: {} >= 0.5", voteRate);
                requestSkip(votePassedMessage());
                resetTo(MusicDetail.NONE);
            }
        }
        public synchronized void resetTo(MusicDetail musicDetail) {
            this.musicDetail = musicDetail;
            voteRate = 0;
            votedPlayers.clear();
        }
    }
}
