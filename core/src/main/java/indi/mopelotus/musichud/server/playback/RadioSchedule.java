package indi.mopelotus.musichud.server.playback;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;

import static indi.mopelotus.musichud.server.playback.RadioLibrary.*;

/** Immutable playlist snapshots, compiled off the playback lock. */
public final class RadioSchedule {
    public enum Empty { VIRTUAL, PAUSE, RESTART }
    private record Config(Boolean enabled, String zone, Empty empty, boolean finishTrack,
                          boolean radioFirst, List<Rule> programs) {}
    private record Rule(String name, String file, String from, String until, List<Integer> weekdays,
                        List<String> dates, boolean shuffle, long seed, Map<String, Integer> mix) {}
    private record Program(String name, LocalTime from, LocalTime until, Set<Integer> days,
                           List<Predicate<LocalDate>> dates, List<Track> tracks, long duration) {
        int rank(ZonedDateTime now) {
            LocalDate date = now.toLocalDate();
            LocalTime time = now.toLocalTime();
            if (from != null) {
                if (until.isBefore(from) && time.isBefore(until)) date = date.minusDays(1);
                else if (time.isBefore(from) || (from.isBefore(until) && !time.isBefore(until))) return -1;
            }
            if (!days.isEmpty() && !days.contains(date.getDayOfWeek().getValue())) return -1;
            if (!dates.isEmpty() && !matchesDate(date)) return -1;
            return (dates.isEmpty() ? 0 : 4) + (days.isEmpty() ? 0 : 1) + (from == null ? 0 : 2);
        }
        private boolean matchesDate(LocalDate date) {
            for (var match : dates) if (match.test(date)) return true;
            return false;
        }
    }

    private final List<Program> programs = new ArrayList<>();
    // Always check radio.json first. A replacement may have removed its predecessor's lists.
    private final Map<Path, Stamp> files = new LinkedHashMap<>();
    private final ZoneId zone;
    private final Config config;
    private int bytesLeft = 8 * 1024 * 1024;

    private record Stamp(long size, java.nio.file.attribute.FileTime modified, Object key) {}
    private static Stamp stamp(Path file) throws IOException {
        BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!a.isRegularFile()) throw new IOException("Expected a regular radio file");
        return new Stamp(a.size(), a.lastModifiedTime(), a.fileKey());
    }

    private String read(Path file, int limit) throws IOException {
        Stamp before = stamp(file);
        files.put(file, before);
        if (before.size > limit || (bytesLeft -= (int) before.size) < 0) throw new IOException("Radio files too large");
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = stream.readNBytes((int) before.size + 1);
            if (data.length != before.size || !before.equals(stamp(file))) throw new IOException("Radio file changed");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        }
    }

    public static RadioSchedule reload(Path directory, RadioSchedule previous) throws IOException {
        Path file = directory.resolve(RadioPlaylists.FILE);
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) file = directory.resolve("radio.json");
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (previous != null && previous.files.containsKey(file)) {
            boolean changed = false;
            for (var entry : previous.files.entrySet()) {
                if (!entry.getValue().equals(stamp(entry.getKey()))) { changed = true; break; }
            }
            if (!changed) return previous;
        }
        return new RadioSchedule(file, file.endsWith(RadioPlaylists.FILE));
    }

    static <T> T parse(String text, Class<T> type) throws IOException {
        try (var reader = new JsonReader(new StringReader(text))) {
            T result = JSON.getAdapter(type).read(reader);
            if (result == null || reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Invalid radio JSON");
            return result;
        }
    }

    static void validateBook(Path file) throws IOException {
        new RadioSchedule(file, true);
    }

    private RadioSchedule(Path file, boolean managed) throws IOException {
        Map<String, List<Track>> imported = new HashMap<>();
        if (managed) {
            var book = parse(read(file, MAX_BYTES), RadioPlaylists.Book.class);
            List<Rule> rules = new ArrayList<>();
            for (var playlist : book.playlists()) {
                var settings = playlist.settings();
                String key = "list-" + rules.size();
                String[] hours = settings.hours().split("-");
                List<Integer> days = settings.weekdays().isEmpty() ? List.of()
                        : Arrays.stream(settings.weekdays().split(",")).map(Integer::valueOf).toList();
                List<String> dates = settings.dates().isEmpty() ? List.of() : List.of(settings.dates().split(",", -1));
                rules.add(new Rule(settings.name(), key, hours.length == 2 ? hours[0] : null,
                        hours.length == 2 ? hours[1] : null, days, dates, settings.shuffle(), settings.name().hashCode(), null));
                imported.put(key, settings.enabled() ? playlist.tracks() : List.of());
            }
            var options = book.options();
            config = new Config(!rules.isEmpty(), options.zone(), options.empty(),
                    options.finishTrack(), options.radioFirst(), rules);
        } else {
            config = parse(read(file, 65536), Config.class);
        }
        zone = ZoneId.of(Objects.requireNonNullElse(config.zone, "Asia/Shanghai"));
        if (config.enabled == null) throw new IllegalArgumentException("Missing radio switch");
        if (!config.enabled) return;
        if (config.programs.isEmpty() || config.programs.size() > 64) throw new IllegalArgumentException("Invalid program count");
        int count = 0;
        for (Rule rule : config.programs) {
            if (rule.name.isBlank() || rule.name.length() > 64 || rule.name.chars().anyMatch(Character::isISOControl)
                    || (rule.file == null) == (rule.mix == null))
                throw new IllegalArgumentException("Invalid station or filename");
            LocalTime from = rule.from == null ? null : LocalTime.parse(rule.from);
            LocalTime until = rule.until == null ? null : LocalTime.parse(rule.until);
            if ((from == null) != (until == null) || from != null && from.equals(until))
                throw new IllegalArgumentException("Invalid radio time range");
            Set<Integer> days = rule.weekdays == null ? Set.of() : Set.copyOf(rule.weekdays);
            days.forEach(DayOfWeek::of);
            List<Predicate<LocalDate>> dates = rule.dates == null ? List.of()
                    : rule.dates.stream().map(RadioSchedule::dateMatcher).toList();
            Map<String, Integer> sources = rule.mix == null ? Map.of(rule.file, 1) : rule.mix;
            if (sources.isEmpty() || sources.size() > 32) throw new IllegalArgumentException("Invalid radio mix");
            var tracks = new ArrayList<Track>();
            if (managed) {
                tracks.addAll(imported.get(rule.file));
                if (tracks.isEmpty()) continue;
            } else for (var entry : sources.entrySet()) {
                String name = entry.getKey();
                int weight = entry.getValue();
                if (!name.matches("[a-zA-Z0-9_-]{1,100}\\.json") || name.equalsIgnoreCase("radio.json")
                        || weight < 1 || weight > 16) throw new IllegalArgumentException("Invalid radio source");
                var list = List.of(parse(read(file.resolveSibling(name), MAX_BYTES), Track[].class));
                if (list.isEmpty() || (count += list.size() * weight) > 10000)
                    throw new IllegalArgumentException("Invalid track count");
                for (int i = 0; i < weight; i++) tracks.addAll(list);
            }
            if (rule.shuffle || rule.mix != null) {
                Collections.shuffle(tracks, new Random(rule.seed));
                separateRepeats(tracks);
            }
            programs.add(new Program(rule.name, from, until, days, dates, List.copyOf(tracks),
                    tracks.stream().mapToLong(Track::durationMs).sum()));
        }
    }

    // Bounded look-ahead keeps even an all-identical mix linear.
    private static void separateRepeats(List<Track> tracks) {
        for (int i = 1; i < tracks.size(); i++) {
            Track previous = tracks.get(i - 1);
            if (!previous.ref().equals(tracks.get(i).ref())) continue;
            for (int j = i + 1; j < Math.min(i + 33, tracks.size()); j++) {
                if (!previous.ref().equals(tracks.get(j).ref())) {
                    Collections.swap(tracks, i, j);
                    break;
                }
            }
        }
    }

    private static Predicate<LocalDate> dateMatcher(String text) {
        String[] range = text.split("/", -1);
        if (range.length > 2) throw new IllegalArgumentException("Invalid radio dates");
        String first = range[0], last = range[range.length - 1];
        if (first.length() == 5) {
            MonthDay a = MonthDay.parse("--" + first), b = MonthDay.parse("--" + last);
            return date -> {
                MonthDay day = MonthDay.from(date);
                return b.isBefore(a) ? !day.isBefore(a) || !day.isAfter(b) : !day.isBefore(a) && !day.isAfter(b);
            };
        }
        LocalDate a = LocalDate.parse(first), b = LocalDate.parse(last);
        if (b.isBefore(a)) throw new IllegalArgumentException("Reversed radio dates");
        return date -> !date.isBefore(a) && !date.isAfter(b);
    }

    public boolean finishTrack() { return config.finishTrack; }
    public boolean radioFirst() { return config.radioFirst; }

    private Program program(long millis) {
        ZonedDateTime now = Instant.ofEpochMilli(millis).atZone(zone);
        Program selected = null;
        int best = -1;
        for (Program p : programs) {
            int rank = p.rank(now);
            if (rank > best) { best = rank; selected = p; }
        }
        return selected;
    }

    public record Slot(MusicDetail track, long start, long end, int size, MusicDetail next) {}

    /** Accessed only under the server service lock. Empty virtual stations need no worker or timer. */
    public final class Cursor {
        private long shift;
        private Long paused;
        private boolean restart = config.empty == Empty.RESTART;

        public void disconnected(long now) {
            if (config.empty == Empty.PAUSE && paused == null) paused = now;
            if (config.empty == Empty.RESTART) restart = true;
        }

        public void connected(long now) {
            if (paused != null) { shift -= now - paused; paused = null; }
            if (restart) { shift = -now; restart = false; }
        }

        public void advance(Slot slot, long now) {
            shift += slot.end - now;
        }

        public Slot at(long now) {
            return locate(now, true);
        }

        private Slot locate(long now, boolean preview) {
            Program p = program(now);
            if (p == null) return null;
            long offset = Math.floorMod(now + shift, p.duration);
            for (int i = 0; i < p.tracks.size(); i++) {
                Track track = p.tracks.get(i);
                if (offset < track.durationMs()) {
                    long start = now - offset;
                    long end = start + track.durationMs();
                    Slot next = preview ? locate(end, false) : null;
                    return new Slot(track.detail(p.name), start, end, p.tracks.size(),
                            next == null ? MusicDetail.NONE : next.track());
                }
                offset -= track.durationMs();
            }
            throw new AssertionError("Radio cursor outside program");
        }
    }
}
