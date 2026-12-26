package indi.mopelotus.musichud.client.services.music;

import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AccountModulesByPlatformTest {
    @Test void platformCachesCannotPolluteEachOtherAndInvalidateTogether() {
        var modules = new AccountModulesByPlatform<String, String, String>();
        var netease = modules.forPlatform(TuneWeavePlatform.NETEASE);
        var qq = modules.forPlatform(TuneWeavePlatform.QQ);
        assertEquals("netease", netease.albums(false, () -> "netease", Runnable::run).join());
        assertEquals("qq", qq.albums(false, () -> "qq", Runnable::run).join());
        assertEquals("netease", netease.albums(false, () -> fail("Wrong platform cache"), Runnable::run).join());
        modules.invalidate();
        assertNotSame(netease, modules.forPlatform(TuneWeavePlatform.NETEASE));
        assertEquals("new", modules.forPlatform(TuneWeavePlatform.QQ).albums(false, () -> "new", Runnable::run).join());
    }

    @Test void invalidationWithoutLoadedModulesStillClearsEntityScope() {
        Object before = MusicEntityCache.captureGeneration();
        new AccountModulesByPlatform<>().invalidate();
        assertNotSame(before, MusicEntityCache.captureGeneration());
    }

    @Test void playlistEditsRejectLatePagesAndKeepTheOtherModulesAndAccountScope() {
        var modules = new AccountModulesByPlatform<String, String, String>();
        var netease = modules.forPlatform(TuneWeavePlatform.NETEASE);
        var qq = modules.forPlatform(TuneWeavePlatform.QQ);
        var queued = new java.util.ArrayList<Runnable>();
        Object before = MusicEntityCache.captureGeneration();
        netease.albums(false, () -> "album", Runnable::run).join();
        qq.playlists(false, () -> "other", Runnable::run).join();
        var pending = netease.playlists(false, () -> "old", queued::add);
        netease.invalidatePlaylists();
        assertEquals("new", netease.playlists(false, () -> "new", Runnable::run).join());
        queued.removeFirst().run();
        assertTrue(pending.isCompletedExceptionally());
        assertEquals("new", netease.playlists(false, () -> fail("late page"), Runnable::run).join());
        netease.invalidatePlaylists();
        assertEquals("edited", netease.playlists(false, () -> "edited", Runnable::run).join());
        assertEquals("album", netease.albums(false, () -> fail("album reloaded"), Runnable::run).join());
        assertEquals("other", qq.playlists(false, () -> fail("other platform reloaded"), Runnable::run).join());
        assertSame(before, MusicEntityCache.captureGeneration());
    }
}
