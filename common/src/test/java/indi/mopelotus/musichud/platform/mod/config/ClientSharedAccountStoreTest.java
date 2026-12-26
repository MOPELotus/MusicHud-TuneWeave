package indi.mopelotus.musichud.platform.mod.config;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.ProjectIdentity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClientSharedAccountStoreTest {
    @TempDir Path directory;
    private Path previousConfig;

    private Path local() { return directory.resolve("instance/client-accounts.json"); }
    private Path shared() { return directory.resolve("shared/client-accounts.json"); }
    private Path configFile() { return directory.resolve("config").resolve(ProjectIdentity.CONFIG_PREFIX + "-client.toml"); }

    @BeforeEach void isolateConfiguration() {
        previousConfig = MusicHud.getConfigDirectory();
        MusicHud.setConfigDirectory(directory.resolve("config"));
    }

    @AfterEach void restoreConfiguration() { MusicHud.setConfigDirectory(previousConfig); }

    private ClientConfigDefinition load() {
        var config = new ClientConfigDefinition(this::local, this::shared);
        config.load();
        return config;
    }

    @Test void switchAtStartupPreservesBothScopesAndLateRotationsStayWithTheirOriginalAccounts() throws Exception {
        var instance = load();
        assertFalse(instance.getUseGlobalCredentials());
        instance.storeLoginAccount("netease", "first-fixture", "1", "One", "");
        instance.storeLoginAccount("netease", "second-fixture", "2", "Two", "");
        instance.storeLoginAccount("qq", "qq-fixture", "3", "Three", "");
        instance.setUseGlobalCredentials(true);
        instance.setUseGlobalCredentials(false);
        instance.setUseGlobalCredentials(true);
        instance.setTuneWeaveCredential("netease", "late-local-fixture");
        assertFalse(Files.exists(shared()));
        assertEquals(local().getParent(), instance.activeAccountDirectory());
        byte[] original = Files.readAllBytes(local());

        var global = load();
        assertTrue(global.getUseGlobalCredentials());
        assertEquals(shared().getParent(), global.activeAccountDirectory());
        assertEquals(instance.getSavedAccounts("netease"), global.getSavedAccounts("netease"));
        assertEquals("late-local-fixture", global.getTuneWeaveCredential("netease"));
        assertEquals("qq-fixture", global.getTuneWeaveCredential("qq"));
        global.setUseGlobalCredentials(false);
        global.setTuneWeaveCredential("netease", "late-global-fixture");

        var restored = load();
        assertFalse(restored.getUseGlobalCredentials());
        assertEquals("late-local-fixture", restored.getTuneWeaveCredential("netease"));
        assertArrayEquals(original, Files.readAllBytes(local()));
        restored.setUseGlobalCredentials(true);
        assertEquals("late-global-fixture", load().getTuneWeaveCredential("netease"));
        assertFalse(Files.readString(configFile()).contains("fixture"));
    }

    @Test void staleInstanceCannotReplaceAnotherInstancesChangesOrRecreateRemovedFile() throws Exception {
        var first = ClientAccountStore.openShared(shared(), null);
        var second = ClientAccountStore.openShared(shared(), null);
        first.setCredential("qq", "first-fixture", true);
        assertThrows(IllegalStateException.class, () -> second.setCredential("qq", "other-fixture", true));
        assertEquals("", second.credential("qq"));
        var current = ClientAccountStore.openShared(shared(), null);
        current.setCredential("qq", "new-fixture", false);
        assertThrows(IllegalStateException.class, () -> first.setCredential("qq", "old-fixture", false));
        assertEquals("new-fixture", new ClientAccountStore(shared()).credential("qq"));
        Files.delete(shared());
        assertThrows(IllegalStateException.class, () -> current.setCredential("qq", "again-fixture", false));
        assertFalse(Files.exists(shared()));
    }

    @Test void invalidSharedFileFallsBackToInstanceWithoutChangingEitherFile() throws Exception {
        var instance = load();
        instance.storeLoginCredential("qq", "local-fixture");
        instance.setUseGlobalCredentials(true);
        Files.createDirectories(shared().getParent());
        Files.writeString(shared(), "{malformed");
        var restored = load();
        assertFalse(restored.getUseGlobalCredentials());
        assertEquals("local-fixture", restored.getTuneWeaveCredential("qq"));
        assertEquals("{malformed", Files.readString(shared()));
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Path other = directory.resolve("other.json");
            Files.move(shared(), other);
            Files.createSymbolicLink(shared(), other);
            restored.setUseGlobalCredentials(true);
            assertFalse(load().getUseGlobalCredentials());
            assertTrue(Files.isSymbolicLink(shared()));
            assertEquals("{malformed", Files.readString(other));
        }
    }

    @Test void legacyDataMigratesOnlyToTheInstanceWhenSharedDataAlreadyExists() throws Exception {
        var store = ClientAccountStore.openShared(shared(), null);
        store.setCredential("qq", "shared-fixture", true);
        byte[] original = Files.readAllBytes(shared());
        SimpleTomlConfig.write(configFile(), List.of(
                new SimpleTomlConfig.Entry("useGlobalCredentials", "", true),
                new SimpleTomlConfig.Entry("seedGlobalCredentials", "", true),
                new SimpleTomlConfig.Entry("tuneWeaveCredentials", "", "{\"netease\":\"local-fixture\"}")));
        var global = load();
        assertEquals("shared-fixture", global.getTuneWeaveCredential("qq"));
        assertEquals("", global.getTuneWeaveCredential("netease"));
        assertArrayEquals(original, Files.readAllBytes(shared()));
        assertEquals("local-fixture", new ClientAccountStore(local()).credential("netease"));
        assertFalse(Files.readString(configFile()).contains("fixture"));
    }

    @Test void debugSettingsRoundTripIndependentlyOfAccountScope() {
        var config = load();
        config.setForceGL32Path(true);
        config.setForceRgba8Fallback(true);
        config.setDebugLogRenderStats(true);
        var restored = load();
        assertTrue(restored.getForceGL32Path());
        assertTrue(restored.getForceRgba8Fallback());
        assertTrue(restored.getDebugLogRenderStats());
        assertFalse(restored.getUseGlobalCredentials());
        assertFalse(Files.exists(shared()));
    }
}
