package indi.mopelotus.musichud.utils;

import indi.mopelotus.musichud.MusicHud;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.Nullable;

/**
 * Session-scoped temporary storage ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0).
 * Each JVM owns a locked s-<uuid> directory. Only this fork's dead sessions are reclaimed;
 * upstream MusicHUD_* directories and unrecognized user files are never touched.
 */
public final class TempService {
    public static final String TEMP_ROOT_PROPERTY = "musichud_tuneweave.temp.root";
    private static final String ROOT_DIR_NAME = "musichud-tuneweave";
    private static final String SESSION_PREFIX = "s-";
    private static final String LOCK_FILE_NAME = ".lock";
    private static final long UNLOCKED_SESSION_GRACE_MS = 120_000L;
    private static final Object INIT_LOCK = new Object();
    private static final Object SHARED_LOCK = new Object();
    private static final Set<SessionImpl> liveSessions = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean shutdownHookRegistered = new AtomicBoolean();
    private static boolean initialized;
    private static Path root;
    private static volatile SessionImpl sharedSession;

    private TempService() {}

    public static @Nullable Path root() {
        synchronized (INIT_LOCK) {
            if (initialized) return root;
            try {
                String override = System.getProperty(TEMP_ROOT_PROPERTY);
                root = override != null && !override.isBlank()
                        ? Path.of(override).toAbsolutePath().normalize()
                        : Path.of(System.getProperty("java.io.tmpdir", ".")).toAbsolutePath().normalize().resolve(ROOT_DIR_NAME);
                Files.createDirectories(root);
                if (Files.isSymbolicLink(root)) throw new IOException("Temporary root is a symbolic link");
                restrictDirectory(root);
                registerShutdownHook();
                sweepRoot(root);
            } catch (IOException | RuntimeException error) {
                MusicHud.LOGGER.warn("TuneWeave temporary storage is unavailable", error);
                root = null;
            }
            initialized = true;
            return root;
        }
    }

    public static @Nullable Session openSession() {
        Path dir = root();
        if (dir == null) return null;
        for (int attempt = 0; attempt < 2; attempt++) {
            Path sessionDir = dir.resolve(SESSION_PREFIX + UUID.randomUUID());
            try {
                Files.createDirectory(sessionDir);
                restrictDirectory(sessionDir);
            } catch (IOException error) {
                MusicHud.LOGGER.warn("Failed to create TuneWeave temporary session", error);
                return null;
            }
            SessionImpl session = SessionImpl.lock(sessionDir);
            if (session != null) {
                liveSessions.add(session);
                return session;
            }
            deleteTree(sessionDir);
        }
        return null;
    }

    public static @Nullable Session shared() {
        SessionImpl current = sharedSession;
        if (current != null && !current.isClosed()) return current;
        synchronized (SHARED_LOCK) {
            current = sharedSession;
            if (current != null && !current.isClosed()) return current;
            Session opened = openSession();
            sharedSession = (SessionImpl) opened;
            return opened;
        }
    }

    public static void sweep() {
        Path dir = root();
        if (dir != null) sweepRoot(dir);
    }

    private static void sweepRoot(Path dir) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, SESSION_PREFIX + "*")) {
            for (Path sessionDir : stream) {
                if (!Files.isDirectory(sessionDir, LinkOption.NOFOLLOW_LINKS) || !isSessionName(sessionDir)) continue;
                Path lockPath = sessionDir.resolve(LOCK_FILE_NAME);
                if (!Files.exists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
                    if (ageMillis(sessionDir) > UNLOCKED_SESSION_GRACE_MS) deleteTree(sessionDir);
                    continue;
                }
                if (!Files.isRegularFile(lockPath, LinkOption.NOFOLLOW_LINKS)) continue;
                // Hold the liveness lock while removing payloads. A failed lock probe is never
                // evidence of death (permissions and transient I/O failures can affect live owners).
                try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                    FileLock lock = channel.tryLock();
                    if (lock == null) continue;
                    try (lock) { Files.walkFileTree(sessionDir, payloadVisitor(sessionDir)); }
                } catch (OverlappingFileLockException | IOException unavailable) {
                    continue;
                }
                Files.deleteIfExists(lockPath);
                Files.deleteIfExists(sessionDir);
            }
        } catch (IOException error) {
            MusicHud.LOGGER.warn("Failed to scan TuneWeave temporary sessions", error);
        }
    }

    private static boolean isSessionName(Path directory) {
        String name = directory.getFileName().toString();
        try { return name.equals(SESSION_PREFIX + UUID.fromString(name.substring(SESSION_PREFIX.length()))); }
        catch (IllegalArgumentException malformed) { return false; }
    }

    private static long ageMillis(Path path) {
        try { return System.currentTimeMillis() - Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis(); }
        catch (IOException unavailable) { return 0; }
    }

    private static void restrictDirectory(Path directory) throws IOException {
        try { Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------")); }
        catch (UnsupportedOperationException ignored) { /* Non-POSIX host. */ }
    }

    private static void registerShutdownHook() {
        if (!shutdownHookRegistered.compareAndSet(false, true)) return;
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(TempService::shutdown, "MHTW-TempCleanup"));
        } catch (IllegalStateException | SecurityException error) {
            MusicHud.LOGGER.warn("Failed to register TuneWeave temporary cleanup hook", error);
        }
    }

    private static void shutdown() {
        for (SessionImpl session : List.copyOf(liveSessions)) session.close();
    }

    private static FileVisitor<Path> payloadVisitor(Path directory) {
        Path lockPath = directory.resolve(LOCK_FILE_NAME);
        return new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!file.equals(lockPath)) Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path visited, IOException error) throws IOException {
                if (error != null) throw error;
                if (!visited.equals(directory)) Files.deleteIfExists(visited);
                return FileVisitResult.CONTINUE;
            }
        };
    }

    static void deleteTree(Path directory) {
        try {
            Files.walkFileTree(directory, payloadVisitor(directory));
            Files.deleteIfExists(directory.resolve(LOCK_FILE_NAME));
            Files.deleteIfExists(directory);
        } catch (IOException error) {
            MusicHud.LOGGER.warn("Failed to remove TuneWeave temporary session", error);
        }
    }

    static void resetForTesting() {
        shutdown();
        synchronized (INIT_LOCK) {
            root = null;
            sharedSession = null;
            initialized = false;
        }
    }

    public interface Session extends AutoCloseable {
        Path directory();
        Path audioDirectory();
        Path albumDirectory();
        Path allocateAudio(String prefix, String suffix) throws IOException;
        Path allocateAlbum(String prefix, String suffix) throws IOException;
        long usableSpace();
        boolean isClosed();
        @Override void close();
    }

    private static final class SessionImpl implements Session {
        private final Path directory;
        private final FileChannel lockChannel;
        private final FileLock lock;
        private final FileVisitor<Path> cleanup;
        private volatile boolean closed;

        private SessionImpl(Path directory, FileChannel channel, FileLock lock) {
            this.directory = directory;
            this.lockChannel = channel;
            this.lock = lock;
            // NeoForge can close the mod class loader before JVM shutdown hooks run.
            this.cleanup = payloadVisitor(directory);
        }

        private static @Nullable SessionImpl lock(Path directory) {
            FileChannel channel = null;
            try {
                channel = FileChannel.open(directory.resolve(LOCK_FILE_NAME), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                FileLock lock = channel.tryLock();
                if (lock != null) return new SessionImpl(directory, channel, lock);
            } catch (OverlappingFileLockException | IOException error) {
                MusicHud.LOGGER.warn("Failed to lock TuneWeave temporary session", error);
            }
            if (channel != null) try { channel.close(); } catch (IOException ignored) {}
            return null;
        }

        @Override public Path directory() { return directory; }
        @Override public synchronized Path audioDirectory() { return ensure("audio"); }
        @Override public synchronized Path albumDirectory() { return ensure("albums"); }

        private Path ensure(String name) {
            if (closed) throw new IllegalStateException("Temp session already closed");
            Path dir = directory.resolve(name);
            try {
                Files.createDirectories(dir);
                restrictDirectory(dir);
            } catch (IOException error) {
                throw new IllegalStateException("Failed to create temporary namespace", error);
            }
            return dir;
        }

        @Override public synchronized Path allocateAudio(String prefix, String suffix) throws IOException {
            return Files.createTempFile(audioDirectory(), sanitizePrefix(prefix), suffix);
        }
        @Override public synchronized Path allocateAlbum(String prefix, String suffix) throws IOException {
            return Files.createTempFile(albumDirectory(), sanitizePrefix(prefix), suffix);
        }
        @Override public long usableSpace() {
            try { return Files.getFileStore(directory).getUsableSpace(); }
            catch (IOException unavailable) { return 0; }
        }
        @Override public boolean isClosed() { return closed; }

        @Override public synchronized void close() {
            if (closed) return;
            closed = true;
            liveSessions.remove(this);
            if (sharedSession == this) sharedSession = null;
            try { Files.walkFileTree(directory, cleanup); }
            catch (IOException error) { MusicHud.LOGGER.warn("Failed to remove temporary payloads", error); }
            try { lock.release(); } catch (IOException ignored) {}
            try { lockChannel.close(); } catch (IOException ignored) {}
            deleteTree(directory);
        }
    }

    private static String sanitizePrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return "";
        StringBuilder builder = new StringBuilder(prefix.length());
        for (int i = 0; i < prefix.length(); i++) {
            char c = prefix.charAt(i);
            boolean safe = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '-' || c == '_' || c == '.';
            builder.append(safe ? c : '_');
        }
        return builder.toString();
    }
}
