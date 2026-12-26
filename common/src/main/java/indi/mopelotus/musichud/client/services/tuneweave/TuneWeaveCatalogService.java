package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.utils.collections.ItemMapping;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import indi.mopelotus.musichud.beans.api.SearchType;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.Lyric;
import indi.mopelotus.musichud.beans.music.LyricInfo;
import indi.mopelotus.musichud.beans.music.MusicCollections;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import indi.mopelotus.musichud.client.services.music.AccountScope;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;

import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.bool;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.elements;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.integer;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.longValue;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.object;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.requiredString;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.string;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.unwrap;

/** Owns collection details, track metadata, video metadata, subtitles, and search. */
final class TuneWeaveCatalogService {
    private static final int PAGE_SIZE = 100;

    private final TuneWeaveGateway gateway;
    private final TuneWeaveEntityMapper entities;
    private final TuneWeaveAccountService account;
    private record PageKey(AccountScope account, String path) {}
    private final ResumableOffsetCollection<PageKey, MusicDetail> pages = new ResumableOffsetCollection<>();
    private final ArtistPageCache artistPages = new ArtistPageCache();

    private final PagedCollectionLoader videoPages;
    boolean isFavoritePlaylist(Playlist playlist) {
        return account.isFavoritePlaylist(playlist);
    }

    void clear() { pages.clear(); videoPages.clear(); artistPages.clear(); }

    // A library edit must not cancel a different playlist, album, artist or video's in-flight pages.
    void invalidatePlaylist(TuneWeavePlatform platform, Playlist playlist) {
        var scope = entities.accountScope(platform);
        String reference = playlist.getSourceRef();
        pages.invalidate(new PageKey(scope, "/v1/playlists/" + TuneWeaveApiClient.encodePathSegment(reference) + "/items"));
        if (platform != TuneWeavePlatform.BILIBILI && (reference.startsWith("account:favorite_tracks:")
                || account.isFavoritePlaylistReference(reference))) {
            pages.invalidate(new PageKey(scope, "/v1/account/favorites/tracks"));
        }
        MusicEntityCache.invalidatePlaylist(scope, playlist);
    }

    void invalidateFavorites(TuneWeavePlatform platform) {
        var scope = entities.accountScope(platform);
        String reference = account.favoritePlaylistReference(platform);
        Playlist playlist = reference == null ? null : entities.playlist(scope, reference);
        if (playlist != null) invalidatePlaylist(platform, playlist);
        else pages.invalidate(new PageKey(scope, "/v1/account/favorites/tracks"));
    }

    Album loadKnownAlbumForImport(String reference) {
        TuneWeavePlatform platform = platform(reference);
        Album metadata = entities.album(entities.accountScope(platform), reference);
        if (metadata == null) return null;
        String path = "/v1/albums/" + TuneWeaveApiClient.encodePathSegment(reference) + "/tracks";
        var checkpoint = pages.peekFresh(new PageKey(entities.accountScope(platform), path));
        if (checkpoint == null || !checkpoint.complete() && checkpoint.nextOffset() == 0 && checkpoint.items().isEmpty()) return null;
        if (!checkpoint.complete()) return loadAlbumDetail(reference, false, ignored -> {});
        Album copy = metadata.copyWithPusherInfo(metadata.getPusherInfo());
        var tracks = new ObservableSequencedSet<MusicDetail>(); tracks.addAll(checkpoint.items());
        copy.setMusicDetails(tracks);
        return copy;
    }

    /** Null means there is no fresh page checkpoint; the caller may materialize a descriptor. */
    Playlist loadKnownPlaylistForImport(String reference) {
        if (TuneWeaveReference.isBilibiliFavoritesPlaceholder(reference)) return loadPlaylistDetail(reference);
        TuneWeavePlatform platform = platform(reference);
        Playlist metadata = entities.playlist(entities.accountScope(platform), reference);
        if (metadata == null) return null;
        boolean favorite = platform != TuneWeavePlatform.BILIBILI && account.isFavoritePlaylistReference(reference);
        String path = favorite ? "/v1/account/favorites/tracks"
                : "/v1/playlists/" + TuneWeaveApiClient.encodePathSegment(reference) + "/items";
        var checkpoint = pages.peekFresh(new PageKey(entities.accountScope(platform), path));
        if (checkpoint == null) return null;
        if (!checkpoint.complete() && checkpoint.nextOffset() == 0 && checkpoint.items().isEmpty()) return null;
        if (checkpoint.complete()) return playlistSnapshot(metadata, checkpoint);
        return loadPlaylistDetail(reference, false, ignored -> {});
    }

    TuneWeaveCatalogService(TuneWeaveGateway gateway, TuneWeaveEntityMapper entities,
                            TuneWeaveAccountService account) {
        this.gateway = Objects.requireNonNull(gateway);
        this.entities = Objects.requireNonNull(entities);
        this.account = Objects.requireNonNull(account);
        videoPages = new PagedCollectionLoader(gateway, entities);
    }

    Playlist loadPlaylistDetail(long id) {
        return loadPlaylistDetail(id, false, ignored -> {});
    }

    Playlist loadPlaylistDetail(long id, boolean refresh, Consumer<Playlist> progress) {
        Playlist cached = entities.playlist(id);
        if (cached == null || cached.getSourceRef().isBlank()) {
            return Playlist.EMPTY;
        }
        return loadPlaylistDetail(cached.getSourceRef(), refresh, progress);
    }

    Playlist loadPlaylistDetail(String reference) {
        return loadPlaylistDetail(reference, false, ignored -> {});
    }

    Playlist loadPlaylistDetail(String reference, boolean refresh, Consumer<Playlist> progress) {
        if (reference == null || reference.isBlank()) {
            return Playlist.EMPTY;
        }
        TuneWeavePlatform platform = platform(reference);
        if (TuneWeaveReference.isBilibiliFavoritesPlaceholder(reference)) {
            Playlist current = account.loadPlaylists(TuneWeavePlatform.BILIBILI, refresh, ignored -> {}).getLikeList();
            if (!TuneWeaveReference.isBilibiliFavoritesPlaceholder(current.getSourceRef()))
                return loadPlaylistDetail(current.getSourceRef(), refresh, progress);
            progress.accept(current);
            return current;
        }
        if (platform != TuneWeavePlatform.BILIBILI
                && account.isFavoritePlaylistReference(reference)) {
            return loadFavoritePlaylist(platform, reference, refresh, progress);
        }

        String path = "/v1/playlists/" + TuneWeaveApiClient.encodePathSegment(reference);
        if (refresh) pages.invalidate(new PageKey(entities.accountScope(platform), path + "/items"));
        Playlist playlist = entities.toPlaylist(platform, unwrap(gateway.requestForPlatform(
                platform, "GET", path, Map.of(), null).data()));
        MusicCollections.requireUsable(TuneWeaveIdentity.stableId(platform, "playlist:" + reference), Playlist.class, playlist);
        var snapshot = loadTracks(platform, path + "/items",
                Map.of(), refresh, page -> progress.accept(playlistSnapshot(playlist, page)));
        setPlaylistTracks(playlist, snapshot.items());
        entities.cachePlaylist(playlist);
        return playlist;
    }

    Album loadAlbumDetail(long id) {
        return loadAlbumDetail(id, false, ignored -> {});
    }

    Album loadAlbumDetail(long id, boolean refresh, Consumer<Album> progress) {
        Album cached = entities.album(id);
        return cached == null ? Album.NONE : loadAlbumDetail(cached.getSourceRef(), refresh, progress);
    }

    Album loadAlbumDetail(String reference) {
        return loadAlbumDetail(reference, false, ignored -> {});
    }

    Album loadAlbumDetail(String reference, boolean refresh, Consumer<Album> progress) {
        if (reference == null || reference.isBlank()) {
            return Album.NONE;
        }
        TuneWeavePlatform platform = platform(reference);
        String path = "/v1/albums/" + TuneWeaveApiClient.encodePathSegment(reference);
        if (refresh) pages.invalidate(new PageKey(entities.accountScope(platform), path + "/tracks"));
        Album album = entities.toAlbum(platform, unwrap(gateway.requestForPlatform(
                platform, "GET", path, Map.of(), null).data()));
        MusicCollections.requireUsable(TuneWeaveIdentity.stableId(platform, "album:" + reference), Album.class, album);
        var snapshot = loadTracks(platform, path + "/tracks",
                Map.of(), refresh, page -> {
                    Album partial = album.copyWithPusherInfo(album.getPusherInfo());
                    ObservableSequencedSet<MusicDetail> values = new ObservableSequencedSet<>();
                    values.addAll(page.items());
                    partial.setMusicDetails(values);
                    progress.accept(partial);
                });
        ObservableSequencedSet<MusicDetail> albumTracks = new ObservableSequencedSet<>();
        albumTracks.addAll(snapshot.items());
        album.setMusicDetails(albumTracks);
        return album;
    }

    Artist loadArtistDetail(long id) {
        Artist cached = entities.artist(id);
        return cached == null ? new Artist() : loadArtistDetail(cached.getSourceRef());
    }

    Artist loadArtistDetail(String reference) {
        Artist metadata = artistHeader(reference);
        if (reference == null || reference.isBlank()) return metadata;
        List<MusicDetail> initialTracks = loadArtistTracks(reference, 0);
        return new Artist(metadata.getId(), metadata.getName(), metadata.getAvatarUrl(),
                metadata.getAlbumCount(), metadata.getMusicCount(), metadata.getDescription(),
                new ArrayList<>(initialTracks), metadata.getTotalMusicCount(), metadata.getSourceRef());
    }

    Artist artistHeader(String reference) {
        if (reference == null || reference.isBlank()) {
            return new Artist();
        }
        TuneWeavePlatform platform = platform(reference);
        return entities.toArtist(platform, unwrap(gateway.requestForPlatform(
                platform, "GET", "/v1/artists/"
                        + TuneWeaveApiClient.encodePathSegment(reference), Map.of(), null).data()));
    }

    java.util.concurrent.CompletableFuture<TuneWeaveClientService.ArtistPage> artistPageAsync(
            String reference, int offset, boolean albums, boolean newest) {
        TuneWeavePlatform platform = platform(reference);
        String order = albums ? "" : artistOrder(platform, newest);
        var key = new ArtistPageCache.Key(entities.accountScope(platform), gateway.accountIdentity(platform),
                entities.captureEpoch(), reference, albums, order, offset);
        var fetch = gateway.capture(entities.capture(() -> artistPage(reference, offset, albums, newest)));
        return artistPages.load(key, () -> java.util.concurrent.CompletableFuture.supplyAsync(
                fetch, indi.mopelotus.musichud.MusicHud.EXECUTOR));
    }

    void invalidateArtistPages(String reference, boolean albums, boolean newest) {
        String order = albums ? "" : artistOrder(platform(reference), newest);
        artistPages.invalidate(reference, albums, order);
    }

    TuneWeaveClientService.ArtistPage artistPage(String reference, int offset, boolean albums, boolean newest) {
        TuneWeavePlatform platform = platform(reference);
        if (offset < 0) throw new IllegalArgumentException("Negative artist offset");
        var query = new LinkedHashMap<String, String>();
        query.put("limit", albums ? "30" : "50");
        query.put("offset", Integer.toString(offset));
        if (!albums) query.put("order", artistOrder(platform, newest));
        var response = gateway.requestForPlatform(platform, "GET", "/v1/artists/"
                + TuneWeaveApiClient.encodePathSegment(reference) + (albums ? "/albums" : "/tracks"), query, null);
        var page = OffsetPagination.readPage(response, offset);
        return new TuneWeaveClientService.ArtistPage(
                albums ? List.of() : ItemMapping.map("artist tracks", page.items(),
                        item -> entities.toTrack(platform, unwrap(item))),
                albums ? ItemMapping.map("artist albums", page.items(),
                        item -> entities.toAlbum(platform, unwrap(item))) : List.of(),
                page.nextOffset(), page.complete());
    }

    static String artistOrder(TuneWeavePlatform platform, boolean newest) {
        return switch (platform) {
            case KUWO, MIGU, SODA -> "platform_default";
            default -> newest ? "time" : "hot";
        };
    }

    List<MusicDetail> loadArtistTracks(long id, int offset) {
        Artist cached = entities.artist(id);
        return cached == null ? List.of() : loadArtistTracks(cached.getSourceRef(), offset);
    }

    List<MusicDetail> loadArtistTracks(String reference, int offset) {
        if (reference == null || reference.isBlank()) {
            return List.of();
        }
        TuneWeavePlatform platform = platform(reference);
        return ItemMapping.map("artist tracks", elements(gateway.requestForPlatform(
                platform, "GET", "/v1/artists/"
                        + TuneWeaveApiClient.encodePathSegment(reference) + "/tracks",
                Map.of("limit", "50", "offset", Integer.toString(Math.max(0, offset)), "order",
                        artistOrder(platform, false)), null).data()), item -> {
            MusicDetail track = entities.toTrack(platform, unwrap(item));
            return track == MusicDetail.NONE ? null : track;
        });
    }

    MusicDetail loadTrackDetail(MusicDetail musicDetail) {
        if (musicDetail == null || musicDetail.getSourceRef().isBlank()
                || "video".equals(musicDetail.getSourceKind())) {
            return musicDetail == null ? MusicDetail.NONE : musicDetail;
        }
        TuneWeavePlatform platform = platform(musicDetail.getSourceRef());
        MusicDetail detail = entities.toTrack(platform, unwrap(gateway.requestForPlatform(
                platform, "GET", "/v1/tracks/"
                        + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()),
                Map.of(), null).data()));
        entities.cacheTrack(detail);
        return detail;
    }

    TuneWeaveVideo loadVideoDetail(MusicDetail musicDetail) {
        TuneWeaveReference.require(musicDetail == null ? null : musicDetail.getSourceRef(), "video");
        TuneWeavePlatform platform = platform(musicDetail.getSourceRef());
        JsonObject detail = object(gateway.requestForPlatform(
                platform, "GET", "/v1/videos/"
                        + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()),
                Map.of("type", "video"), null).data());
        JsonObject video = detail.has("video") && detail.get("video").isJsonObject()
                ? detail.getAsJsonObject("video") : detail;
        return entities.toVideoInfo(platform, video);
    }

    MusicDetail loadVideoPlaybackDetail(MusicDetail requested) {
        TuneWeaveVideo video = loadVideoDetail(requested);
        if (!requested.getSourcePartRef().isBlank()) {
            TuneWeaveVideoPart part = loadVideoParts(video.reference()).stream()
                    .filter(candidate -> requested.getSourcePartRef().equals(candidate.reference()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "TuneWeave video part is no longer available"));
            return videoPartTrack(video, part);
        }
        TuneWeavePlatform platform = platform(video.reference());
        List<Artist> creators = video.creators().stream()
                .map(creator -> entities.videoCreatorArtist(platform, creator)).toList();
        Album album = entities.videoAlbum(platform, video.reference(), video.title(),
                video.coverUrl(), creators);
        MusicDetail result = MusicDetail.fromTuneWeave(
                entities.stableId(platform, "video:" + video.reference()),
                video.reference(), "video", video.title(), video.durationMillis(), album, creators);
        result.setPusherInfo(PusherInfo.EMPTY);
        entities.cacheTrack(result);
        return result;
    }

    List<TuneWeaveVideoPart> loadVideoParts(String reference) { return loadVideoParts(reference, false, ignored -> {}); }

    List<TuneWeaveVideoPart> loadVideoParts(String reference, boolean refresh, Consumer<List<TuneWeaveVideoPart>> progress) {
        TuneWeaveReference.require(reference, "video");
        TuneWeavePlatform platform = platform(reference);
        return videoPages.load(platform, "/v1/videos/" + TuneWeaveApiClient.encodePathSegment(reference) + "/parts",
                Map.of("type", "video"), refresh, false, item -> {
                    JsonObject value = unwrap(item);
                    return new TuneWeaveVideoPart(requiredString(value, "ref"), integer(value, "page", 1),
                            string(value, "title", reference), integer(value, "duration_ms", 0),
                            integer(value, "width", 0), integer(value, "height", 0));
                }, (parts, metadata) -> progress.accept(parts));
    }

    MusicDetail videoPartTrack(TuneWeaveVideo video, TuneWeaveVideoPart part) {
        TuneWeavePlatform platform = platform(video.reference());
        List<Artist> creators = video.creators().stream()
                .map(creator -> entities.videoCreatorArtist(platform, creator)).toList();
        Album album = entities.videoAlbum(
                platform, video.reference(), video.title(), video.coverUrl(), creators);
        MusicDetail result = MusicDetail.fromTuneWeave(
                entities.stableId(platform,
                        "video-part:" + video.reference() + ':' + part.reference()),
                video.reference(), "video", part.title(), part.durationMillis(), album, creators);
        result.setSourcePartRef(part.reference());
        result.setPusherInfo(PusherInfo.EMPTY);
        entities.cacheTrack(result);
        return result;
    }

    LyricInfo loadLyrics(MusicDetail musicDetail) {
        if (musicDetail == null || musicDetail.getSourceRef().isBlank()
                || "video".equals(musicDetail.getSourceKind())
                || "radio_station".equals(musicDetail.getSourceKind())) {
            return LyricInfo.NONE;
        }
        TuneWeavePlatform platform = platform(musicDetail.getSourceRef());
        JsonObject lyrics;
        if ("podcast_episode".equals(musicDetail.getSourceKind())) {
            JsonObject data = object(gateway.requestForPlatform(
                    platform, "GET", "/v1/episodes/"
                            + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()) + "/lyrics",
                    Map.of(), null).data());
            lyrics = object(data.get("lyrics"));
        } else {
            lyrics = unwrap(gateway.requestForPlatform(
                    platform, "GET", "/v1/tracks/"
                            + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()) + "/lyrics",
                    Map.of("word_synced", "true", "translated", "true", "romanized", "true"),
                    null).data());
        }
        JsonObject extensions = object(lyrics.get("extensions"));
        String wordSyncedTranslated = string(extensions, "word_synced_translated",
                string(lyrics, "translated", ""));
        return new LyricInfo(new Lyric(string(lyrics, "plain", "")),
                new Lyric(string(lyrics, "translated", "")),
                new Lyric(string(lyrics, "word_synced", "")),
                new Lyric(wordSyncedTranslated));
    }

    LyricInfo loadVideoLyrics(MusicDetail musicDetail) {
        TuneWeaveReference.require(musicDetail == null ? null : musicDetail.getSourceRef(), "video");
        TuneWeavePlatform platform = platform(musicDetail.getSourceRef());
        String partReference = musicDetail.getSourcePartRef();
        if (partReference == null || partReference.isBlank()) {
            List<JsonElement> parts = elements(gateway.requestForPlatform(
                    platform, "GET", "/v1/videos/"
                            + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()) + "/parts",
                    Map.of("type", "video", "limit", "1", "offset", "0"), null).data());
            if (parts.isEmpty()) {
                return LyricInfo.NONE;
            }
            partReference = string(unwrap(parts.getFirst()), "ref", "");
            if (partReference.isBlank()) {
                return LyricInfo.NONE;
            }
        }

        String videoPath = "/v1/videos/"
                + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef());
        Map<String, String> query = Map.of("type", "video", "part", partReference);
        JsonObject catalog = object(gateway.requestForPlatform(
                platform, "GET", videoPath + "/subtitles", query, null).data());
        JsonObject selected = selectSubtitle(catalog);
        if (selected == null) {
            return LyricInfo.NONE;
        }

        JsonObject document = object(gateway.requestForPlatform(
                platform, "GET", videoPath + "/subtitles/"
                        + TuneWeaveApiClient.encodePathSegment(string(selected, "ref", "")),
                query, null).data());
        StringBuilder lrc = new StringBuilder();
        for (String line : ItemMapping.map("subtitle cues", elements(document.get("cues")), element -> {
            JsonObject cue = unwrap(element);
            String text = string(cue, "text", "").replace('\r', ' ').replace('\n', ' ').trim();
            if (text.isBlank()) return null;
            long startMillis = Math.max(0L, longValue(cue, "start_ms", 0L));
            long minutes = startMillis / 60_000L;
            long seconds = (startMillis / 1_000L) % 60L;
            long millis = startMillis % 1_000L;
            return String.format(Locale.ROOT, "[%02d:%02d.%03d]%s%n", minutes, seconds, millis, text);
        })) lrc.append(line);
        return lrc.isEmpty()
                ? LyricInfo.NONE
                : new LyricInfo(new Lyric(lrc.toString()), Lyric.NONE, Lyric.NONE, Lyric.NONE);
    }

    List<?> search(String keywords, SearchType type, int offset, TuneWeavePlatform platform) {
        return searchPage(keywords, type, offset, platform).items();
    }

    TuneWeaveSearchPage searchPage(String keywords, SearchType searchType, int offset, TuneWeavePlatform platform) {
        if (keywords == null || keywords.isBlank() || keywords.length() > 1000 || offset < 0 || offset > OffsetPagination.MAX_ITEMS)
            throw new IllegalArgumentException("Invalid search bounds");
        String type = switch (searchType) {
            case ALBUM -> "album";
            case ARTIST -> "artist";
            case PLAYLIST -> "playlist";
            case RADIO -> "podcast";
            default -> platform == TuneWeavePlatform.BILIBILI ? "video" : "track";
        };
        Map<String, String> query = new LinkedHashMap<>();
        query.put("q", keywords);
        query.put("type", type);
        query.put("platform", platform.apiName());
        query.put("limit", "50");
        query.put("offset", Integer.toString(Math.max(0, offset)));
        if (platform == TuneWeavePlatform.BILIBILI && "video".equals(type)) {
            query.put("order", "relevance");
        }

        List<JsonObject> rawItems = new ArrayList<>();
        boolean publicSearch = platform == TuneWeavePlatform.KUWO
                || (platform == TuneWeavePlatform.KUGOU || platform == TuneWeavePlatform.MIGU) && searchType != SearchType.MUSIC;
        var response = publicSearch
                ? gateway.requestWithoutCredential("GET", "/v1/search", query, null)
                : gateway.requestForPlatform(platform, "GET", "/v1/search", query, null);
        var page = OffsetPagination.readPage(response, offset);
        rawItems.addAll(ItemMapping.map("search entries", page.items(), item -> {
            JsonObject value = unwrap(item);
            return value.isEmpty() ? null : value;
        }));
        List<?> mapped = switch (searchType) {
            case ALBUM -> ItemMapping.map("album search", page.items(), item -> {
                JsonObject wrapper = TuneWeaveJson.object(item);
                JsonObject value = unwrap(item);
                if ("digital_album".equals(TuneWeaveJson.string(wrapper, "type")))
                    return (Object) TuneWeavePersonalLibrary.parse(entities, platform,
                            TuneWeavePersonalLibrary.Kind.DIGITAL_ALBUMS, 0, value);
                return (Object) entities.toAlbum(platform, value);
            });
            case ARTIST -> ItemMapping.map("artist search", rawItems, value -> entities.toArtist(platform, value));
            case PLAYLIST -> ItemMapping.map("playlist search", rawItems, value -> entities.toPlaylist(platform, value));
            case RADIO -> ItemMapping.map("radio search", rawItems, value -> entities.toPodcast(platform, value));
            default -> ItemMapping.map("track search", rawItems, value -> platform == TuneWeavePlatform.BILIBILI
                    ? entities.toVideoTrack(platform, value) : entities.toTrack(platform, value));
        };
        mapped = mapped.stream().filter(value -> value != MusicDetail.NONE && value != Album.NONE
                && value != Playlist.EMPTY && (!(value instanceof Artist artist) || !artist.getSourceRef().isBlank())).toList();
        return new TuneWeaveSearchPage(mapped, page.nextOffset(), !page.complete());
    }

    private Playlist loadFavoritePlaylist(TuneWeavePlatform platform, String reference, boolean refresh, Consumer<Playlist> progress) {
        Playlist playlist = entities.playlist(entities.accountScope(platform), reference);
        if (playlist == null) return Playlist.EMPTY;
        var snapshot = loadTracks(platform, "/v1/account/favorites/tracks",
                Map.of("platform", platform.apiName()), refresh,
                page -> progress.accept(playlistSnapshot(playlist, page)));
        setPlaylistTracks(playlist, snapshot.items());
        entities.cachePlaylist(playlist);
        return playlist;
    }

    private static Playlist playlistSnapshot(Playlist metadata, ResumableOffsetCollection.Snapshot<MusicDetail> page) {
        Playlist snapshot = metadata.copyWithPusherInfo(metadata.getPusherInfo());
        setPlaylistTracks(snapshot, page.items());
        if (!page.complete()) snapshot.setMusicTrackCount(Math.max(metadata.getMusicTrackCount(), page.items().size()));
        return snapshot;
    }

    private ResumableOffsetCollection.Snapshot<MusicDetail> loadTracks(TuneWeavePlatform platform, String path,
            Map<String, String> baseQuery, boolean refresh, Consumer<ResumableOffsetCollection.Snapshot<MusicDetail>> progress) {
        return pages.load(new PageKey(entities.accountScope(platform), path), refresh, offset -> {
            Map<String, String> query = new LinkedHashMap<>(baseQuery);
            query.put("limit", Integer.toString(PAGE_SIZE));
            query.put("offset", Integer.toString(offset));
            return gateway.requestForPlatform(platform, "GET", path, query, null);
        }, item -> {
            JsonObject raw = unwrap(item);
            MusicDetail track = "video".equals(string(raw, "kind", "track"))
                    ? entities.toVideoTrack(platform, raw) : entities.toTrack(platform, raw);
            return track == MusicDetail.NONE ? null : track;
        }, MusicDetail::getSourceRef, progress);
    }

    private List<JsonElement> loadAllOffsetPages(TuneWeavePlatform platform, String path,
                                                  Map<String, String> baseQuery) {
        return OffsetPagination.loadAll(offset -> {
            Map<String, String> query = new LinkedHashMap<>(baseQuery);
            query.put("limit", Integer.toString(PAGE_SIZE));
            query.put("offset", Integer.toString(offset));
            return gateway.requestForPlatform(platform, "GET", path, query, null);
        });
    }

    private JsonObject selectSubtitle(JsonObject catalog) {
        String defaultLanguage = string(catalog, "default_language", "");
        JsonObject selected = null;
        var candidates = ItemMapping.map("subtitle candidates", elements(catalog.get("items")), element -> {
            JsonObject candidate = unwrap(element);
            if (string(candidate, "ref", "").isBlank()) return null;
            string(candidate, "language", "");
            return candidate;
        });
        for (JsonObject candidate : candidates) {
            if (selected == null || (!defaultLanguage.isBlank()
                    && defaultLanguage.equals(string(candidate, "language", "")))) {
                selected = candidate;
            }
            if (!defaultLanguage.isBlank()
                    && defaultLanguage.equals(string(candidate, "language", ""))) {
                break;
            }
        }
        return selected;
    }

    private TuneWeavePlatform platform(String reference) {
        return TuneWeaveReference.platformOrDefault(reference, gateway.defaultPlatform());
    }

    private static void setPlaylistTracks(Playlist playlist, List<MusicDetail> tracks) {
        ObservableSequencedSet<MusicDetail> playlistTracks = new ObservableSequencedSet<>();
        playlistTracks.addAll(tracks);
        playlist.setTracks(playlistTracks);
        playlist.setMusicTrackCount(tracks.size());
    }
}
