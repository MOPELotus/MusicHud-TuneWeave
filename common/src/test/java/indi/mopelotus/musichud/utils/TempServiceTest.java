package indi.mopelotus.musichud.utils;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TempServiceTest {
    @TempDir Path directory;
    private String previous;
    private Path root;

    @BeforeEach void start() {
        previous = System.getProperty(TempService.TEMP_ROOT_PROPERTY);
        TempService.resetForTesting();
        root = directory.resolve("musichud-tuneweave");
        System.setProperty(TempService.TEMP_ROOT_PROPERTY, root.toString());
    }

    @AfterEach void stop() {
        TempService.resetForTesting();
        if (previous == null) System.clearProperty(TempService.TEMP_ROOT_PROPERTY);
        else System.setProperty(TempService.TEMP_ROOT_PROPERTY, previous);
    }

    @Test void sweepReclaimsDeadSessionsButRetainsActiveCreatingUnrelatedAndSymlinkTargets() throws Exception {
        var live = TempService.openSession();
        assertNotNull(live);
        Path active = live.allocateAudio("live", ".cache");
        Path dead = Files.createDirectory(root.resolve("s-" + UUID.randomUUID()));
        Files.createFile(dead.resolve(".lock"));
        Files.writeString(dead.resolve("payload"), "dead");
        Path creating = Files.createDirectory(root.resolve("s-" + UUID.randomUUID()));
        Path stale = Files.createDirectory(root.resolve("s-" + UUID.randomUUID()));
        Files.setLastModifiedTime(stale, FileTime.fromMillis(System.currentTimeMillis() - 180_000));
        Path unrelated = Files.createDirectory(root.resolve("s-user-files"));
        Files.writeString(unrelated.resolve("keep"), "user");
        Files.setLastModifiedTime(unrelated, FileTime.fromMillis(0));
        Path external = Files.writeString(directory.resolve("external"), "keep");
        Files.createSymbolicLink(dead.resolve("link"), external);
        Path liveLink = Files.createSymbolicLink(root.resolve("s-" + UUID.randomUUID()), directory);
        TempService.sweep();
        assertTrue(Files.exists(active));
        assertTrue(Files.exists(creating));
        assertTrue(Files.exists(unrelated.resolve("keep")));
        assertTrue(Files.isSymbolicLink(liveLink));
        assertEquals("keep", Files.readString(external));
        assertFalse(Files.exists(dead));
        assertFalse(Files.exists(stale));
        live.close();
        assertFalse(Files.exists(active));
        assertThrows(IllegalStateException.class, () -> live.allocateAudio("late", ".cache"));
    }

    @Test void sessionCanCleanUpAfterTheModClassLoaderCloses() throws Exception {
        URL core = TempService.class.getProtectionDomain().getCodeSource().getLocation();
        AutoCloseable session;
        Path owned;
        try (var loader = new URLClassLoader(new URL[]{core}, ClassLoader.getPlatformClassLoader())) {
            Class<?> service = loader.loadClass(TempService.class.getName());
            var open = service.getMethod("openSession");
            session = (AutoCloseable) open.invoke(null);
            assertNotNull(session);
            owned = (Path) open.getReturnType().getMethod("directory").invoke(session);
            Files.writeString(Files.createDirectory(owned.resolve("audio")).resolve("payload"), "cached");
        }
        session.close();
        assertFalse(Files.exists(owned));
        assertTrue(Files.isDirectory(root));
    }

    @Test void sharedSessionAndNamespacesRemainIsolatedAndCloseIsIdempotent() throws Exception {
        var first = TempService.shared();
        assertNotNull(first);
        assertSame(first, TempService.shared());
        Path audio = first.allocateAudio("../track", ".cache");
        Path album = first.allocateAlbum("cover", ".png");
        assertEquals(first.audioDirectory(), audio.getParent());
        assertEquals(first.albumDirectory(), album.getParent());
        first.close();
        first.close();
        assertFalse(Files.exists(first.directory()));
        assertNotEquals(first.directory(), TempService.shared().directory());
    }
}
