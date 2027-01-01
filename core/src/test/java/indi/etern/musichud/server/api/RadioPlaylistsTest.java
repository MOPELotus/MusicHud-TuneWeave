package indi.mopelotus.musichud.server.api;

import com.google.gson.Gson;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.RadioPlaylistRequest;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.RadioPlaylistResponse;
import indi.mopelotus.musichud.network.IPlayerClient;
import indi.mopelotus.musichud.server.ServerPlayerRegistry;
import indi.mopelotus.musichud.server.playback.*;
import indi.mopelotus.musichud.server.playback.RadioLibrary.Track;
import indi.mopelotus.musichud.server.playback.RadioPlaylists.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RadioPlaylistsTest {
    @Test void largeImportsAndRepliesRoundTripAboveVanillaStringLimit() {
        String data = "服务器歌单".repeat(12000);
        var id = UUID.randomUUID();
        var request = new RadioPlaylistRequest(data);
        request.setRequestId(id);
        var response = new RadioPlaylistResponse(data);
        response.setRequestId(id);
        var buffer = io.netty.buffer.Unpooled.buffer();
        try {
            RadioPlaylistRequest.CODEC.encode(buffer, request);
            var decoded = RadioPlaylistRequest.CODEC.decode(buffer);
            assertEquals(id, decoded.getRequestId());
            buffer.clear();
            RadioPlaylistRequest.CODEC.encode(buffer, decoded);
            assertEquals(id, indi.mopelotus.musichud.network.Codecs.UUID.decode(buffer));
            assertEquals(data, indi.mopelotus.musichud.network.Codecs.LARGE_STRING_UTF8.decode(buffer));
            buffer.clear();
            RadioPlaylistResponse.CODEC.encode(buffer, response);
            var reply = RadioPlaylistResponse.CODEC.decode(buffer);
            assertEquals(id, reply.getRequestId());
            assertEquals(data, reply.data);
            assertFalse(buffer.isReadable());
        } finally { buffer.release(); }
    }

    @TempDir Path dir;
    private final ServerPlayerRegistry registry = ServerPlayerRegistry.getInstance();
    private final Peer admin = new Peer(UUID.randomUUID(), true);
    private record Peer(UUID uuid, boolean op) implements IPlayerClient {
        public String getName() { return "tester"; }
        public UUID getUUID() { return uuid; }
        public ClientType getClientType() { return ClientType.REMOTE; }
        public boolean canManageRadio() { return op; }
    }

    private final Settings daily = new Settings("Daily", "", "", "", false, true);
    private final Track a = new Track(1, "qq:1", "track", "", "First", 60000);
    private final Track b = new Track(2, "netease:2", "track", "", "Second", 60000);

    @BeforeEach void join() { registry.join(admin); }
    @AfterEach void leave() { registry.leave(admin); }

    private Reply request(Action action, Book previous, Settings settings, Track... tracks) {
        var command = new Command(action, previous == null ? null : previous.revision(), 0, 0, settings, List.of(tracks));
        return new Gson().fromJson(RadioPlaylists.handle(dir, admin, RadioPlaylists.encode(command)), Reply.class);
    }

    @Test void ownerCanLeaveAndTheScheduleSurvivesReload() throws Exception {
        var initial = request(Action.READ, null, null).book();
        var create = request(Action.CREATE, initial, daily, a, a);
        assertEquals(1, create.added());
        assertEquals("stale", request(Action.DELETE, initial, null).status());
        var add = request(Action.ADD, create.book(), null, b, a);
        assertEquals(1, add.added());
        var reordered = request(Action.DOWN, add.book(), null);
        assertEquals(List.of(b, a), request(Action.READ, null, null).book().playlists().getFirst().tracks());
        assertEquals("invalid", request(Action.EDIT, reordered.book(),
                new Settings("Bad", "10:00-25:00", "", "", false, true)).status());
        assertEquals(reordered.book(), request(Action.READ, null, null).book());
        var holiday = new Settings("New year", "07:00-09:00", "01-01", "4", false, true);
        var special = request(Action.CREATE, reordered.book(), holiday, a);
        assertEquals("duplicate", request(Action.CREATE, special.book(), daily, a).status());
        registry.leave(admin);
        var cursor = RadioSchedule.reload(dir, null).new Cursor();
        assertEquals("New year", cursor.at(0).track().getPusherInfo().getPlayerName());
        assertEquals("Daily", cursor.at(3600000).track().getPusherInfo().getPlayerName());
        assertEquals(2, cursor.at(3600000).track().getId());
    }

    @Test void playbackPreferencesSurviveFurtherImports() throws Exception {
        var original = request(Action.READ, null, null).book();
        var options = new Options("UTC", RadioSchedule.Empty.RESTART, true, true);
        var update = new Command(Action.OPTIONS, original.revision(), -1, -1, null, List.of(), options);
        var saved = new Gson().fromJson(RadioPlaylists.handle(dir, admin, RadioPlaylists.encode(update)), Reply.class);
        var created = request(Action.CREATE, saved.book(), daily, a, b);
        assertEquals(options, created.book().options());
        var schedule = RadioSchedule.reload(dir, null);
        assertTrue(schedule.radioFirst());
        assertTrue(schedule.finishTrack());
        var cursor = schedule.new Cursor();
        cursor.connected(90000);
        assertEquals(1, cursor.at(90000).track().getId());
        assertThrows(java.time.DateTimeException.class, () -> new Options("Invalid/Zone", RadioSchedule.Empty.PAUSE, false, false));
    }

    @Test void editsAreBoundedAndAtomic() throws Exception {
        Book before = request(Action.CREATE, request(Action.READ, null, null).book(), daily, a, b).book();
        assertEquals("invalid", request(Action.UP, before, null).status());
        var after = request(Action.REMOVE, before, null).book();
        assertEquals(List.of(b), after.playlists().getFirst().tracks());
        var off = request(Action.EDIT, after, new Settings("Off", "", "", "", false, false)).book();
        assertNull(RadioSchedule.reload(dir, null).new Cursor().at(0));
        assertTrue(request(Action.DELETE, off, null).book().playlists().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new Settings(" ", "", "", "", false, true));
        assertThrows(IllegalArgumentException.class, () -> new Settings("Bad", "", "", "8", false, true));
        assertThrows(IllegalArgumentException.class, () -> RadioPlaylists.encode("x".repeat(4 * 1024 * 1024)));
        assertThrows(IllegalArgumentException.class, () -> new Book(UUID.randomUUID(),
                List.of(new Playlist(daily, Collections.nCopies(10001, a)))));
    }

    @Test void rejectNonOperatorsMalformedInputAndStaleConnectionsBeforeWriting() throws Exception {
        var book = request(Action.READ, null, null).book();
        assertTrue(RadioPlaylists.handle(dir, admin, "{").contains("invalid"));
        var guest = new Peer(admin.uuid(), false);
        registry.join(guest);
        try {
            assertEquals("denied", request(Action.CREATE, book, daily, a).status());
            var create = new Command(Action.CREATE, book.revision(), 0, 0, daily, List.of(a));
            assertTrue(RadioPlaylists.handle(dir, guest, RadioPlaylists.encode(create)).contains("denied"));
            assertTrue(RadioPlaylists.handle(dir, guest, "not JSON").contains("denied"));
            assertNull(RadioSchedule.reload(dir, null));
        } finally { registry.leave(guest); }
    }
}
