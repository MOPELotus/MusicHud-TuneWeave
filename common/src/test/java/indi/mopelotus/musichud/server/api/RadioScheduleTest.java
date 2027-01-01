package indi.mopelotus.musichud.server.api;

import indi.mopelotus.musichud.server.playback.RadioSchedule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class RadioScheduleTest {
    @TempDir Path dir;

    private RadioSchedule read(String mode, String extra) throws Exception {
        Files.writeString(dir.resolve("radio.json"), """
                {"enabled":true,"zone":"Asia/Shanghai","empty":"%s","programs":[
                {"name":"Default","file":"list.json"}%s]}
                """.formatted(mode, extra));
        Files.writeString(dir.resolve("list.json"), """
                [{"id":1,"ref":"qq:1","durationMs":10000,"name":"A"},
                 {"id":2,"ref":"netease:2","durationMs":20000,"name":"B"}]
                """);
        return RadioSchedule.reload(dir, null);
    }

    private String station(RadioSchedule.Cursor cursor, String date) {
        return cursor.at(LocalDateTime.parse(date).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli())
                .track().getPusherInfo().getPlayerName();
    }

    @Test void festivalWinsAndOvernightUsesStartDate() throws Exception {
        var cursor = read("VIRTUAL", """
                ,{"name":"Night","file":"list.json","from":"21:00","until":"06:00","weekdays":[5]}
                ,{"name":"Holiday","file":"list.json","dates":["12-31/01-01"]}
                ,{"name":"Party","file":"list.json","dates":["2027-01-01"],"from":"23:00","until":"01:00"}
                """).new Cursor();
        assertEquals("Holiday", station(cursor, "2026-12-31T12:00"));
        assertEquals("Holiday", station(cursor, "2027-01-01T22:00"));
        assertEquals("Party", station(cursor, "2027-01-02T00:59"));
        assertEquals("Night", station(cursor, "2027-01-02T01:00"));
        assertEquals("Default", station(cursor, "2027-01-02T06:00"));
        assertEquals("Holiday", station(cursor, "2028-01-01T23:30"));
    }

    @Test void emptyServerNeedsNoResolutionOrTick() throws Exception {
        for (String mode : new String[]{"VIRTUAL", "PAUSE", "RESTART"}) {
            var cursor = read(mode, "").new Cursor();
            cursor.connected(0);
            cursor.disconnected(5000);
            cursor.connected(86000);
            var slot = cursor.at(86000);
            assertEquals(mode.equals("VIRTUAL") ? 2 : 1, slot.track().getId());
            assertEquals(switch (mode) { case "PAUSE" -> 5000; case "RESTART" -> 0; default -> 16000; },
                    86000 - slot.start());
            cursor.advance(slot, 86000);
            assertEquals(slot.next().getId(), cursor.at(86000).track().getId());
        }
    }

    @Test void invalidReplacementCannotMutatePublishedSchedule() throws Exception {
        var good = read("VIRTUAL", "");
        assertSame(good, RadioSchedule.reload(dir, good));
        for (String invalid : new String[]{"[]", "null", "{", "[null]",
                "[{\"ref\":\"https://invalid.invalid/x\",\"id\":1,\"name\":\"A\",\"durationMs\":1000}]",
                "[{\"ref\":\"qq:1\",\"id\":1,\"name\":\"A\",\"durationMs\":86400001}]"}) {
            Files.writeString(dir.resolve("list.json"), invalid);
            assertThrows(Exception.class, () -> RadioSchedule.reload(dir, good));
            assertEquals(1, good.new Cursor().at(0).track().getId());
        }
        assertThrows(Exception.class, () -> read("VIRTUAL", ",{\"name\":\"X\",\"file\":\"../list.json\"}"));
        assertThrows(Exception.class, () -> read("VIRTUAL", ",{\"name\":\"X\",\"file\":\"list.json\",\"dates\":[\"02-30\"]}"));
        Files.delete(dir.resolve("radio.json"));
        assertNull(RadioSchedule.reload(dir, good));
    }

    @Test void disableWinsEvenIfPreviousListWasDeleted() throws Exception {
        var old = read("VIRTUAL", "");
        Files.delete(dir.resolve("list.json"));
        Files.writeString(dir.resolve("radio.json"), "{\"enabled\":false}");
        var disabled = RadioSchedule.reload(dir, old);
        assertNull(disabled.new Cursor().at(0));
        assertEquals(1, old.new Cursor().at(0).track().getId());
    }

    @Test void weightedMixAndPreviewHonorProgramBoundary() throws Exception {
        Files.writeString(dir.resolve("special.json"), """
                [{"id":3,"ref":"qq:3","durationMs":10000,"name":"C"}]
                """);
        var cursor = read("VIRTUAL", """
                ,{"name":"Mix","from":"08:00","until":"09:00","mix":{"special.json":2,"list.json":1}}
                """).new Cursor();
        assertEquals("Mix", cursor.at(-1).next().getPusherInfo().getPlayerName());
        long position = 0;
        int special = 0;
        for (int i = 0; i < 4; i++) {
            var slot = cursor.at(position);
            if (slot.track().getId() == 3) special++;
            position = slot.end();
        }
        assertEquals(2, special);
        assertEquals(50000, position);
        assertThrows(Exception.class, () -> read("VIRTUAL", ",{\"name\":\"X\",\"mix\":{\"list.json\":17}}"));
    }
}
