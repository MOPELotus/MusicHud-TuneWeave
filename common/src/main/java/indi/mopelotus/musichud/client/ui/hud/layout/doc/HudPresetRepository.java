package indi.mopelotus.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonParser;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.ProjectIdentity;
import indi.mopelotus.musichud.interfaces.ClientConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** User layouts override the packaged default without changing the jar. */
public final class HudPresetRepository {
    public static final String DEFAULT_ID = "default";
    // MusicHud 1.4 layouts by Ephern (7cd9e2fb), with a separate TuneWeave migration default.
    public static final List<String> BUILT_INS = List.of("default", "compact", "compact_glass",
            "horizontal", "horizontal_glass", "horizontal_separated", "vertical", "vertical_glass", "vertical_separated");
    private static final int MAX_BYTES = 512 * 1024;
    private static final Pattern ID = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N}_ -]{0,63}");
    private static final Pattern DEVICE = Pattern.compile("(?i)con|prn|aux|nul|(?:com|lpt)[0-9¹²³]");
    private static final String RESOURCE_DIR = "/assets/" + ProjectIdentity.RESOURCE_NAMESPACE + "/hud/layout/";

    public record Preset(String id, boolean builtIn) {
    }

    private HudPresetRepository() {
    }

    public static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches() && !id.endsWith(" ") && !DEVICE.matcher(id).matches();
    }

    private static Path directory() {
        return MusicHud.getConfigDirectory().resolve(ProjectIdentity.PROJECT_ID).resolve("layout");
    }

    private static boolean safeDirectory(Path dir) {
        return !Files.isSymbolicLink(dir.getParent()) && !Files.isSymbolicLink(dir);
    }

    public static List<Preset> list() {
        List<Preset> presets = new ArrayList<>();
        for (String id : BUILT_INS) presets.add(new Preset(id, !hasUserCopy(id)));
        Path dir = directory();
        if (safeDirectory(dir) && Files.isDirectory(dir, NOFOLLOW_LINKS)) {
            try (var files = Files.list(dir)) {
                files.filter(path -> Files.isRegularFile(path, NOFOLLOW_LINKS))
                        .map(path -> path.getFileName().toString())
                        .filter(name -> name.endsWith(".json"))
                        .map(name -> name.substring(0, name.length() - ".json".length()))
                        .filter(id -> isValidId(id) && !BUILT_INS.contains(id))
                        .sorted().forEach(id -> presets.add(new Preset(id, false)));
            } catch (IOException | java.io.UncheckedIOException error) {
                MusicHud.LOGGER.warn("Cannot list HUD layouts", error);
            }
        }
        return presets;
    }

    public static Path userPath(String id) {
        if (!isValidId(id)) throw new IllegalArgumentException("Invalid layout id");
        return directory().resolve(id + ".json");
    }

    public static boolean hasUserCopy(String id) {
        return isValidId(id) && safeDirectory(directory()) && Files.isRegularFile(userPath(id), NOFOLLOW_LINKS);
    }

    public static HudLayoutJsonCodec.LoadResult load(String id) {
        if (!isValidId(id)) return error("invalid layout id");
        if (!hasUserCopy(id)) return loadBuiltIn(id);
        try (InputStream stream = Files.newInputStream(userPath(id), NOFOLLOW_LINKS)) {
            return read(stream, id);
        } catch (IOException failure) {
            return error("cannot read layout '" + id + "'");
        }
    }

    public static HudLayoutJsonCodec.LoadResult loadBuiltIn(String id) {
        if (!BUILT_INS.contains(id)) return error("unknown layout");
        try (InputStream stream = HudPresetRepository.class.getResourceAsStream(RESOURCE_DIR + id + ".json")) {
            if (stream == null) return error("missing built-in layout");
            return read(stream, id);
        } catch (IOException failure) {
            return error("cannot read built-in layout");
        }
    }

    private static HudLayoutJsonCodec.LoadResult read(InputStream stream, String id) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) return error("layout too large");
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        return parse(json, id);
    }

    private static HudLayoutJsonCodec.LoadResult parse(String json, String id) {
        try {
            return new HudLayoutJsonCodec().read(JsonParser.parseString(json).getAsJsonObject(), id);
        } catch (RuntimeException e) {
            return error("malformed layout '" + id + "'");
        }
    }

    private static HudLayoutJsonCodec.LoadResult error(String message) {
        return new HudLayoutJsonCodec.LoadResult(null, List.of(LayoutIssue.error("$", message)));
    }

    public static synchronized boolean save(String id, HudLayoutDocument document) {
        if (!isValidId(id) || document == null || !safeDirectory(directory())) return false;
        Path file = userPath(id);
        try {
            // Never replace an unreadable, unrelated or newer-format user file during migration.
            if (!Files.notExists(file, NOFOLLOW_LINKS) && (!hasUserCopy(id) || !load(id).ok())) return false;
            String json = new HudLayoutJsonCodec().write(document);
            byte[] content = json.getBytes(StandardCharsets.UTF_8);
            if (content.length > MAX_BYTES || !parse(json, id).ok()) return false;
            Path dir = Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(dir, ".hud-", ".tmp");
            try {
                Files.write(temp, content);
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return true;
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException failure) {
            MusicHud.LOGGER.warn("Cannot save HUD layout {}", id, failure);
            return false;
        }
    }

    public static synchronized boolean delete(String id) {
        if (!hasUserCopy(id) || !load(id).ok()) return false;
        try {
            String active = MusicHud.getCurrentEnvironment() == null
                    ? DEFAULT_ID : ClientConfig.getInstance().getActiveLayout();
            if (!isValidId(active) || active.equalsIgnoreCase(id)) return false;
            return Files.deleteIfExists(userPath(id));
        } catch (IOException | RuntimeException failure) {
            MusicHud.LOGGER.warn("Cannot remove HUD layout {}", id, failure);
            return false;
        }
    }
}
