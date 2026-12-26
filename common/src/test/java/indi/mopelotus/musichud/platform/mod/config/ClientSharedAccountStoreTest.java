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

    @Test void switchImmediatelyPreservesBothScopesAndPersistsPreference() throws Exception {
        var instance = load();
        assertFalse(instance.getUseGlobalCredentials());
        instance.storeLoginAccount("netease", "first-fixture", "1", "One", "");
        instance.storeLoginAccount("netease", "second-fixture", "2", "Two", "");
        instance.storeLoginAccount("qq", "qq-fixture", "3", "Three", "");
        var saved = instance.getSavedAccounts("netease");
        byte[] original = Files.readAllBytes(local());

        instance.setUseGlobalCredentials(true);
        assertEquals(shared().getParent(), instance.activeAccountDirectory());
        assertEquals(saved, instance.getSavedAccounts("netease"));
        assertEquals("qq-fixture", instance.getTuneWeaveCredential("qq"));
        instance.setTuneWeaveCredential("netease", "global-fixture");
        assertTrue(load().getUseGlobalCredentials());
        assertEquals("global-fixture", load().getTuneWeaveCredential("netease"));

        instance.setUseGlobalCredentials(false);
        assertEquals(local().getParent(), instance.activeAccountDirectory());
        assertEquals("second-fixture", instance.getTuneWeaveCredential("netease"));
        assertArrayEquals(original, Files.readAllBytes(local()));
        assertFalse(load().getUseGlobalCredentials());
        instance.setUseGlobalCredentials(true);
        assertEquals("global-fixture", instance.getTuneWeaveCredential("netease"));
        assertFalse(Files.readString(configFile()).contains("fixture"));
    }

    @Test void existingSharedDataAndProfileNeverMergeWithLocalOrAcceptOldReferences() throws Exception {
        var sharedStore = ClientAccountStore.openShared(shared(), null);
        sharedStore.setCredential("qq", "shared-fixture", true);
        var config = load();
        config.storeLoginCredential("netease", "instance-fixture");
        var original = config.getClientAccountConfig();
        original.setProfile(new indi.mopelotus.musichud.beans.user.Profile("Local", "", 42, null));
        config.setClientAccountConfig(original);
        byte[] localBefore = Files.readAllBytes(local());
        byte[] sharedBefore = Files.readAllBytes(shared());
        config.setUseGlobalCredentials(true);
        assertEquals("shared-fixture", config.getTuneWeaveCredential("qq"));
        assertEquals("", config.getTuneWeaveCredential("netease"));
        assertNull(config.getClientAccountConfig().getProfile());
        assertThrows(java.util.concurrent.CancellationException.class, () -> config.setClientAccountConfig(original));
        config.setUseGlobalCredentials(false);
        assertEquals("Local", config.getClientAccountConfig().getProfile().getNickname());
        assertThrows(java.util.concurrent.CancellationException.class, () -> config.setClientAccountConfig(original));
        assertArrayEquals(localBefore, Files.readAllBytes(local()));
        assertArrayEquals(sharedBefore, Files.readAllBytes(shared()));
    }

    @Test void legacyOptInStillSeedsOnStartupOnlyOnce() throws Exception {
        load().storeLoginCredential("qq", "initial-fixture");
        SimpleTomlConfig.write(configFile(), List.of(
                new SimpleTomlConfig.Entry("useGlobalCredentials", "", true),
                new SimpleTomlConfig.Entry("seedGlobalCredentials", "", true)));
        var config = load();
        assertEquals("initial-fixture", config.getTuneWeaveCredential("qq"));
        assertEquals(shared().getParent(), config.activeAccountDirectory());
        Files.delete(shared());
        assertEquals("", load().getTuneWeaveCredential("qq"));
        assertFalse(Files.exists(shared()));
    }

    @Test void failedConfigWriteKeepsOriginalStoreWithoutSeeding() throws Exception {
        var config = load();
        config.storeLoginCredential("qq", "private-fixture");
        Files.delete(configFile());
        Files.createDirectory(configFile());
        assertThrows(IllegalStateException.class, () -> config.setUseGlobalCredentials(true));
        assertFalse(config.getUseGlobalCredentials());
        assertEquals(local().getParent(), config.activeAccountDirectory());
        assertFalse(Files.exists(shared()));
    }

    @Test void changingApiDirectoryWhileSharingCannotAdoptAnotherInstancesAccounts() {
        var path = new java.util.concurrent.atomic.AtomicReference<>(local());
        var config = new ClientConfigDefinition(path::get, this::shared);
        config.load();
        config.setUseGlobalCredentials(true);
        path.set(directory.resolve("other/client-accounts.json"));
        assertThrows(IllegalStateException.class, () -> config.setUseGlobalCredentials(false));
        assertTrue(config.getUseGlobalCredentials());
        assertEquals(shared().getParent(), config.activeAccountDirectory());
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
        assertThrows(IllegalStateException.class, () -> restored.setUseGlobalCredentials(true));
        assertEquals(local().getParent(), restored.activeAccountDirectory());
        assertEquals("local-fixture", restored.getTuneWeaveCredential("qq"));
        assertEquals("{malformed", Files.readString(shared()));
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Path other = directory.resolve("other.json");
            Files.move(shared(), other);
            Files.createSymbolicLink(shared(), other);
            assertThrows(IllegalStateException.class, () -> restored.setUseGlobalCredentials(true));
            assertFalse(restored.getUseGlobalCredentials());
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
