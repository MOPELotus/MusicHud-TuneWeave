package indi.mopelotus.musichud.server.playback;

import indi.mopelotus.musichud.network.IPlayerClient;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import indi.mopelotus.musichud.server.playback.RadioLibrary.Track;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static indi.mopelotus.musichud.server.playback.RadioLibrary.JSON;

/** Server-owned radio playlists. Only the authenticated operator can read or edit the library. */
public final class RadioPlaylists {
    private RadioPlaylists() {}
    static final String FILE = "server-playlists.json";
    private static final UUID INITIAL = new UUID(0, 0);
    private static final int LIMIT = 3 * 1024 * 1024;

    public enum Action { READ, CREATE, EDIT, ADD, REMOVE, DELETE, UP, DOWN, OPTIONS }
    public record Settings(String name, String hours, String dates, String weekdays,
                           boolean shuffle, boolean enabled) {
        public Settings {
            name = name.strip();
            hours = hours.strip();
            dates = dates.strip();
            weekdays = weekdays.strip();
            if (name.isEmpty() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)
                    || !hours.matches("([0-9]{2}:[0-9]{2}-[0-9]{2}:[0-9]{2})?")
                    || !weekdays.matches("([1-7](,[1-7])*)?") || weekdays.length() > 13
                    || dates.length() > 512 || !dates.matches("[0-9,/-]*"))
                throw new IllegalArgumentException("Invalid playlist settings");
        }
    }
    public record Playlist(Settings settings, List<Track> tracks) {
        public Playlist {
            Objects.requireNonNull(settings);
            tracks = List.copyOf(tracks);
        }
    }
    public record Options(String zone, RadioSchedule.Empty empty, boolean finishTrack, boolean radioFirst) {
        public Options {
            Objects.requireNonNull(empty);
            java.time.ZoneId.of(zone);
        }
    }
    public record Book(UUID revision, List<Playlist> playlists, Options options) {
        public Book(UUID revision, List<Playlist> playlists) { this(revision, playlists, null); }
        public Book {
            Objects.requireNonNull(revision);
            if (options == null) options = new Options("Asia/Shanghai", RadioSchedule.Empty.VIRTUAL, false, false);
            playlists = List.copyOf(playlists);
            if (playlists.size() > 64 || playlists.stream().mapToLong(p -> p.tracks.size()).sum() > 10000)
                throw new IllegalArgumentException("Too many radio entries");
        }
    }
    public record Command(Action action, UUID revision, int playlist, int track, Settings settings, List<Track> add,
                          Options options) {
        public Command(Action action, UUID revision, int playlist, int track, Settings settings, List<Track> add) {
            this(action, revision, playlist, track, settings, add, null);
        }
    }
    public record Reply(String status, Book book, int added) {}

    public static String encode(Object value) {
        String text = JSON.toJson(value);
        if (text.getBytes(StandardCharsets.UTF_8).length > LIMIT) throw new IllegalArgumentException("Radio library too large");
        return text;
    }

    private static boolean authorized(IPlayerClient player) {
        Object token = ServerPlayerRegistry.getInstance().sessionToken(player.getUUID());
        return token instanceof IPlayerClient peer && peer.connectionIdentity() == player.connectionIdentity()
                && player.isConnected() && player.canManageRadio()
                && ServerPlayerRegistry.getInstance().sessionToken(player.getUUID()) == token;
    }

    public static String handle(Path directory, IPlayerClient player, String text) {
        try {
            if (!authorized(player)) return encode(new Reply("denied", null, 0));
            if (text.getBytes(StandardCharsets.UTF_8).length > LIMIT) throw new IllegalArgumentException();
            Command command;
            try { command = RadioSchedule.parse(text, Command.class); }
            catch (IOException malformed) { return encode(new Reply("invalid", null, 0)); }
            return encode(apply(directory, player, command));
        } catch (IOException error) {
            return encode(new Reply("storage", null, 0));
        } catch (RuntimeException invalid) {
            return encode(new Reply("invalid", null, 0));
        }
    }

    private static synchronized Reply apply(Path directory, IPlayerClient player, Command command) throws IOException {
        Path path = directory.resolve(FILE);
        Book before = new Book(INITIAL, List.of());
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
            try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = stream.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException();
                before = RadioSchedule.parse(new String(bytes, StandardCharsets.UTF_8), Book.class);
            }
        }
        if (!authorized(player)) return new Reply("denied", null, 0);
        if (command.action == Action.READ) return new Reply("ok", before, 0);
        if (!before.revision.equals(command.revision)) return new Reply("stale", before, 0);

        var lists = new ArrayList<>(before.playlists);
        int index = command.playlist;
        int added = 0;
        Options options = before.options;
        if (command.action == Action.OPTIONS) {
            options = Objects.requireNonNull(command.options);
        } else if (command.action == Action.DELETE) {
            lists.remove(index);
        } else {
            boolean create = command.action == Action.CREATE;
            if (create) index = lists.size();
            var settings = create || command.action == Action.EDIT ? command.settings : lists.get(index).settings;
            var tracks = create ? new ArrayList<Track>() : new ArrayList<>(lists.get(index).tracks);
            switch (command.action) {
                case ADD, CREATE -> {
                    Set<String> seen = new HashSet<>();
                    for (Track item : tracks) seen.add(item.key());
                    for (Track item : command.add) {
                        if (seen.add(item.key())) { tracks.add(item); added++; }
                    }
                    if (!create && added == 0) return new Reply("ok", before, 0);
                }
                case EDIT -> {}
                case REMOVE -> tracks.remove(command.track);
                case UP -> Collections.swap(tracks, command.track, command.track - 1);
                case DOWN -> Collections.swap(tracks, command.track, command.track + 1);
                default -> throw new IllegalArgumentException();
            }
            for (int i = 0; i < lists.size(); i++) {
                if (i != index && lists.get(i).settings.name.equalsIgnoreCase(settings.name))
                    return new Reply("duplicate", before, 0);
            }
            var changed = new Playlist(settings, tracks);
            if (create) lists.add(changed); else lists.set(index, changed);
        }
        Book next = new Book(UUID.randomUUID(), lists, options);
        Reply reply = new Reply("ok", next, added);
        encode(reply);
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, ".radio-", ".tmp");
        try {
            Files.writeString(temp, encode(next));
            RadioSchedule.validateBook(temp);
            if (!authorized(player)) return new Reply("denied", null, 0);
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        return reply;
    }
}
