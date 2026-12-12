package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.utils.collections.ItemMapping;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.Fee;
import indi.mopelotus.musichud.beans.music.FormatType;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.MusicResourceInfo;
import indi.mopelotus.musichud.beans.music.Quality;
import indi.mopelotus.musichud.beans.music.QualityPriority;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.elements;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.integer;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.longValue;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.object;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.string;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.stringList;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.stringMap;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.unwrap;

/** Resolves playable streams for every TuneWeave-backed Minecraft track kind. */
final class TuneWeavePlaybackService {
    private final TuneWeaveGateway gateway;

    TuneWeavePlaybackService(TuneWeaveGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway);
    }

    MusicResourceInfo resolvePreferred(MusicDetail track, QualityPriority priority) {
        // TuneWeave owns provider selection and may already return a usable fallback. Never repeat
        // a Uni POST, a live station lookup or an account/network failure as a quality probe.
        if (track == null || track.isClientHostedUni() || track.isCloudSource()
                || !"track".equals(track.getSourceKind())) {
            return resolve(track, priority.first());
        }
        return chooseStream(priority, quality -> resolve(track, quality));
    }

    static MusicResourceInfo chooseStream(QualityPriority priority,
                                          java.util.function.Function<Quality, MusicResourceInfo> resolve) {
        List<Quality> order = priority.enabledOrder();
        MusicResourceInfo best = MusicResourceInfo.NONE;
        int bestRank = order.size();
        for (int i = 0; i < bestRank; i++) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            MusicResourceInfo candidate;
            try {
                candidate = resolve.apply(order.get(i));
            } catch (TuneWeaveApiClient.TuneWeaveException failure) {
                if (best == MusicResourceInfo.NONE || failure.getStatusCode() == 401
                        || failure.getStatusCode() == 403 || Thread.currentThread().isInterrupted()) throw failure;
                return best;
            }
            if (candidate == null || candidate.getUrl().isBlank()) continue;
            Quality actual = candidate.getActualQuality().canonical();
            if (actual == Quality.NONE) return best == MusicResourceInfo.NONE ? candidate : best;
            int rank = order.indexOf(actual);
            if (rank < 0) {
                // Disabled qualities are never requested. Keep a service-selected substitute
                // playable as a last resort if the provider offers no preferred tier.
                if (best == MusicResourceInfo.NONE) best = candidate;
            } else if (rank < bestRank) {
                best = candidate;
                bestRank = rank;
            }
        }
        return best;
    }

    MusicResourceInfo resolve(MusicDetail musicDetail, Quality quality) {
        if (musicDetail == null || musicDetail.getSourceRef().isBlank()) {
            return MusicResourceInfo.NONE;
        }
        String reference = musicDetail.getSourceRef();
        TuneWeavePlatform platform = TuneWeaveReference.platformOrDefault(
                reference, gateway.defaultPlatform());
        if (musicDetail.isClientHostedUni()) {
            return resolveUniItem(musicDetail, quality);
        }
        if ("radio_station".equals(musicDetail.getSourceKind())) {
            return resolveRadio(musicDetail, platform);
        }

        String path = switch (musicDetail.getSourceKind()) {
            case "video" -> "/v1/videos/" + TuneWeaveApiClient.encodePathSegment(reference)
                    + "/audio-stream";
            case "podcast_episode" -> "/v1/episodes/"
                    + TuneWeaveApiClient.encodePathSegment(reference) + "/stream";
            default -> "/v1/tracks/" + TuneWeaveApiClient.encodePathSegment(reference) + "/stream";
        };
        Map<String, String> query = new LinkedHashMap<>();
        query.put("quality", qualityName(quality));
        if ("video".equals(musicDetail.getSourceKind())) {
            query.put("type", "video");
            if (!musicDetail.getSourcePartRef().isBlank()) {
                query.put("part", musicDetail.getSourcePartRef());
            }
        }
        JsonObject response = unwrap(gateway.requestForPlatform(
                platform, "GET", path, query, null).data());
        JsonObject stream = "podcast_episode".equals(musicDetail.getSourceKind())
                ? object(response.get("stream")) : response;
        return streamResource(musicDetail, stream, true, quality);
    }

    boolean scrobble(MusicDetail detail, long playedMs, MusicResourceInfo resource, Quality quality) {
        if (!scrobbleEligible(detail, playedMs, resource)) return false;
        return scrobble(resolvedReference(detail.getSourceRef(), detail.isClientHostedUni() || detail.isCloudSource(), resource),
                resource.getTime() > 0 ? resource.getTime() : detail.getDurationMillis(), playedMs, resource, resource.getActualQuality());
    }

    static boolean scrobbleEligible(MusicDetail detail, long playedMs, MusicResourceInfo resource) {
        if (detail == null || resource == null || !"track".equals(detail.getSourceKind())) return false;
        String reference = resolvedReference(detail.getSourceRef(), detail.isClientHostedUni() || detail.isCloudSource(), resource);
        return reference.startsWith("netease:") && isValidScrobble(playedMs,
                resource.getTime() > 0 ? resource.getTime() : detail.getDurationMillis(), resource.getBitrate(), resource.getActualQuality());
    }

    private static String resolvedReference(String requested, boolean requiresResolved, MusicResourceInfo resource) {
        String resolved = resource.getResolvedTrackReference();
        return !resolved.isBlank() ? resolved : requiresResolved ? "" : requested;
    }

    java.util.function.BiConsumer<Long, MusicResourceInfo> prepareScrobble(MusicDetail detail) {
        String reference = detail.getSourceRef();
        long duration = detail.getDurationMillis();
        boolean supported = "track".equals(detail.getSourceKind());
        boolean requiresResolved = detail.isClientHostedUni() || detail.isCloudSource();
        record Submission(long played, MusicResourceInfo resource) {}
        var submit = gateway.<Submission, Boolean>captureFunction(value -> supported
                && scrobble(resolvedReference(reference, requiresResolved, value.resource()),
                value.resource().getTime() > 0 ? value.resource().getTime() : duration,
                value.played(), value.resource(), value.resource().getActualQuality()));
        return (played, resource) -> submit.apply(new Submission(played, resource));
    }

    private boolean scrobble(String reference, long duration, long playedMs, MusicResourceInfo resource, Quality quality) {
        if (!reference.startsWith("netease:") || !gateway.hasCredential(TuneWeavePlatform.NETEASE)
                || !isValidScrobble(playedMs, duration, resource.getBitrate(), quality)) {
            return false;
        }
        TuneWeavePlatform platform = TuneWeavePlatform.NETEASE;
        JsonElement capabilities = gateway.requestForPlatform(platform, "GET", "/v1/capabilities",
                Map.of("platform", platform.apiName()), null).data();
        if (!supportsScrobble(capabilities)) return false;
        JsonObject body = new JsonObject();
        body.addProperty("played_ms", playedMs);
        body.addProperty("duration_ms", duration);
        body.addProperty("bitrate", resource.getBitrate());
        body.addProperty("quality", qualityName(quality));
        JsonObject response = object(gateway.requestForPlatform(platform, "POST", "/v1/tracks/"
                + TuneWeaveApiClient.encodePathSegment(reference) + "/scrobble",
                Map.of(), body).data());
        JsonElement accepted = response.get("accepted");
        return accepted != null && accepted.isJsonPrimitive() && accepted.getAsJsonPrimitive().isBoolean()
                && accepted.getAsBoolean() && isString(response.get("track_ref"), reference);
    }

    static boolean supportsScrobble(JsonElement data) {
        return TuneWeaveCapabilities.supports(data, "netease", "scrobble_write");
    }

    private static boolean isString(JsonElement value, String expected) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                && expected.equals(value.getAsString());
    }

    static boolean isValidScrobble(long playedMs, long durationMs, long bitrate, Quality quality) {
        return playedMs > 0 && durationMs > 0 && playedMs <= durationMs
                && durationMs <= (long) Integer.MAX_VALUE * 1000L
                && bitrate > 0 && bitrate <= Integer.MAX_VALUE
                && quality != null && quality != Quality.NONE;
    }

    private MusicResourceInfo resolveRadio(MusicDetail musicDetail, TuneWeavePlatform platform) {
        if (!TuneWeaveReference.isStyledRadio(musicDetail.getSourceRef())) {
            JsonObject station = unwrap(gateway.requestForPlatform(
                    platform, "GET", "/v1/radio/stations/"
                            + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()),
                    Map.of(), null).data());
            String url = string(station, "stream_url", "");
            return url.isBlank() ? MusicResourceInfo.NONE : new MusicResourceInfo(
                    musicDetail.getId(), url, 0, 0L, FormatType.AUTO, "", Fee.UNSET,
                    musicDetail.getDurationMillis(), stringMap(station.get("headers")));
        }

        JsonObject queue = object(gateway.requestForPlatform(
                platform, "GET", "/v1/radio/stations/"
                        + TuneWeaveApiClient.encodePathSegment(musicDetail.getSourceRef()) + "/tracks",
                Map.of("limit", musicDetail.getSourcePartRef().isBlank() ? "1" : "100"), null).data());
        var items = ItemMapping.map("radio resource candidates", elements(queue.get("items")), raw -> {
            JsonObject value = unwrap(raw);
            String candidateUrl = string(value, "stream_url", "");
            if (candidateUrl.isBlank()) return null;
            string(value, "ref", "");
            integer(value, "duration_ms", musicDetail.getDurationMillis());
            return value;
        });
        JsonObject item = items.stream()
                .filter(value -> musicDetail.getSourcePartRef().equals(string(value, "ref", "")))
                .findFirst().or(() -> items.stream().findFirst()).orElseGet(JsonObject::new);
        String url = string(item, "stream_url", "");
        return url.isBlank() ? MusicResourceInfo.NONE : new MusicResourceInfo(
                musicDetail.getId(), url, 0, 0L, FormatType.AUTO, "", Fee.UNSET,
                integer(item, "duration_ms", musicDetail.getDurationMillis()),
                stringMap(item.get("headers")));
    }

    private MusicResourceInfo resolveUniItem(MusicDetail musicDetail, Quality quality) {
        JsonObject body = new JsonObject();
        body.add("item", uniItem(musicDetail));
        body.addProperty("quality", qualityName(quality));
        JsonObject data = object(gateway.requestWithAllCredentials(
                "POST", "/v1/uni/items/stream", Map.of(), body).data());
        return streamResource(musicDetail, object(data.get("stream")), false, quality);
    }

    private static JsonObject uniItem(MusicDetail musicDetail) {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("title", musicDetail.getName());
        JsonArray artists = new JsonArray();
        musicDetail.getArtists().stream().map(Artist::getName).forEach(artists::add);
        snapshot.add("artists", artists);
        addNullable(snapshot, "album", musicDetail.getAlbum().getName());
        snapshot.addProperty("duration_ms", musicDetail.getDurationMillis());
        snapshot.add("isrc", JsonNull.INSTANCE);
        String coverUrl = musicDetail.getAlbum().getPicUrl();
        if (coverUrl != null && coverUrl.startsWith("https://")) {
            snapshot.addProperty("cover_url", coverUrl);
        } else {
            snapshot.add("cover_url", JsonNull.INSTANCE);
        }
        snapshot.add("version_tags", new JsonArray());

        JsonObject snapshotExtensions = new JsonObject();
        snapshotExtensions.addProperty("canonical_ref", musicDetail.getSourceRef());
        snapshotExtensions.add("playable", JsonNull.INSTANCE);
        snapshotExtensions.add("available_qualities", new JsonArray());
        addNulls(snapshotExtensions, List.of("mv_ref", "video_kind", "published_at",
                "podcast_ref", "audio_ref", "serial_number", "description", "category",
                "region", "current_program", "has_direct_stream"));
        snapshot.add("extensions", snapshotExtensions);

        JsonObject item = new JsonObject();
        item.addProperty("id", String.format(Locale.ROOT, "item_%016x", musicDetail.getId()));
        item.addProperty("position", 0);
        item.addProperty("kind", musicDetail.getSourceKind());
        item.addProperty("source_ref", musicDetail.getSourceRef());
        item.add("snapshot", snapshot);
        item.addProperty("added_at_ms", System.currentTimeMillis());
        JsonObject itemExtensions = new JsonObject();
        addNulls(itemExtensions, List.of("import_source_index", "import_source_ref",
                "import_source_type", "imported_from_item_id"));
        item.add("extensions", itemExtensions);
        return item;
    }

    private static MusicResourceInfo streamResource(MusicDetail musicDetail,
                                                     JsonObject stream, boolean includeBackups,
                                                     Quality requestedQuality) {
        String url = string(stream, "url", "");
        if (url.isBlank()) {
            return MusicResourceInfo.NONE;
        }
        if (!includeBackups) {
            MusicResourceInfo result = new MusicResourceInfo(musicDetail.getId(), url,
                    integer(stream, "bitrate", 0), longValue(stream, "size", 0L),
                    FormatType.fromSerializedName(string(stream, "format", string(stream, "codec", ""))),
                    "", Fee.UNSET, integer(stream, "duration_ms", musicDetail.getDurationMillis()),
                    stringMap(stream.get("headers")));
            result.setQualityMetadata(requestedQuality, parseQuality(stream, "actual_quality"));
            setResolvedIdentity(result, musicDetail, stream);
            return result;
        }
        MusicResourceInfo result = new MusicResourceInfo(musicDetail.getId(), url,
                integer(stream, "bitrate", 0), longValue(stream, "size", 0L),
                FormatType.fromSerializedName(string(stream, "format", string(stream, "codec", ""))),
                "", Fee.UNSET, integer(stream, "duration_ms", musicDetail.getDurationMillis()),
                stringMap(stream.get("headers")), stringList(stream.get("backup_urls")));
        result.setQualityMetadata(requestedQuality, parseQuality(stream, "actual_quality"));
        setResolvedIdentity(result, musicDetail, stream);
        return result;
    }

    static Quality parseQuality(JsonObject stream, String field) {
        String value = string(stream, field, "none").toUpperCase(Locale.ROOT);
        value = switch (value) {
            case "HIGH" -> "EX_HIGH";
            case "SPATIAL" -> "JY_EFFECT";
            case "SURROUND" -> "SKY";
            case "MASTER" -> "JY_MASTER";
            default -> value;
        };
        try { return Quality.valueOf(value); } catch (IllegalArgumentException ignored) { return Quality.NONE; }
    }

    private static void setResolvedIdentity(MusicResourceInfo resource, MusicDetail track, JsonObject stream) {
        if (!"track".equals(track.getSourceKind())) return;
        JsonElement value = stream.get("resolved_track");
        if (value != null && !value.isJsonNull()) resource.setResolvedTrackReference(TuneWeaveJson.referenceValue(value));
    }

    private static void addNullable(JsonObject target, String property, String value) {
        if (value == null || value.isBlank()) {
            target.add(property, JsonNull.INSTANCE);
        } else {
            target.addProperty(property, value);
        }
    }

    private static void addNulls(JsonObject target, List<String> properties) {
        properties.forEach(property -> target.add(property, JsonNull.INSTANCE));
    }

    private static String qualityName(Quality quality) {
        if (quality == null) {
            return "auto";
        }
        return switch (quality) {
            case STANDARD -> "standard";
            case HIGHER -> "higher";
            case EX_HIGH -> "high";
            case LOSSLESS -> "lossless";
            case HIRES -> "hires";
            case JY_EFFECT -> "spatial";
            case SKY -> "surround";
            case DOLBY -> "dolby";
            case JY_MASTER -> "master";
            case VIVID -> "vivid";
            case NONE -> "auto";
        };
    }
}
