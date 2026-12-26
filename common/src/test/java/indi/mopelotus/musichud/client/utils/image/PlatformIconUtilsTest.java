package indi.mopelotus.musichud.client.utils.image;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlatformIconUtilsTest {
    @Test void openingTwiceReusesPreparedIconsButAChangedScaleDropsOldResults() {
        var tasks = new ArrayDeque<Runnable>();
        try {
            PlatformIconUtils.prepare(40, tasks::add);
            PlatformIconUtils.prepare(40, tasks::add);
            int count = TuneWeavePlatform.values().length;
            assertEquals(count, tasks.size());
            PlatformIconUtils.prepare(48, tasks::add);
            assertEquals(2 * count, tasks.size());
            tasks.forEach(Runnable::run);
            for (var platform : TuneWeavePlatform.values()) {
                assertNull(PlatformIconUtils.takePrepared(platform, 40));
                var png = PlatformIconUtils.takePrepared(platform, 48);
                assertNotNull(png, platform.apiName());
                assertTrue(png.length > 8);
                assertNull(PlatformIconUtils.takePrepared(platform, 48));
            }
        } finally {
            PlatformIconUtils.clearCache();
        }
    }

    @Test void unfinishedWorkCannotBlockTheUiOrRepopulateTheCacheAfterShutdown() {
        var tasks = new ArrayDeque<Runnable>();
        try {
            PlatformIconUtils.prepare(40, tasks::add);
            assertNull(PlatformIconUtils.takePrepared(TuneWeavePlatform.QQ, 40));
            PlatformIconUtils.clearCache();
            tasks.forEach(Runnable::run);
            for (var platform : TuneWeavePlatform.values()) {
                assertNull(PlatformIconUtils.takePrepared(platform, 40));
            }
        } finally {
            PlatformIconUtils.clearCache();
        }
    }

    @Test void platformsUseTheirOwnReferencesAndFavorites() {
        for (var platform : TuneWeavePlatform.values()) {
            assertSame(platform, PlatformIconUtils.fromReference(platform.apiName() + ":track:1"));
            assertSame(platform, PlatformIconUtils.fromReference("account:favorite_tracks:" + platform.apiName()));
        }
        assertSame(TuneWeavePlatform.BILIBILI, PlatformIconUtils.fromReference("account:favorites:bilibili"));
        assertSame(TuneWeavePlatform.NETEASE, PlatformIconUtils.fromReference("163:cloud_upload:1"));
        assertSame(TuneWeavePlatform.QQ, PlatformIconUtils.fromReference("Tencent:album:2"));
        assertSame(TuneWeavePlatform.BILIBILI, PlatformIconUtils.fromReference("bili:video:1"));
    }

    @Test void missingOrUnrecognizedReferencesDoNotBorrowAnotherPlatform() {
        assertNull(PlatformIconUtils.fromReference(null));
        assertNull(PlatformIconUtils.platform(null));
        assertNull(PlatformIconUtils.platform(MusicDetail.NONE));
        for (String reference : List.of("", "qq", "qq:", "qq: ", ":id", "unknown:1", "uni:qq:1",
                "account:favorite_tracks:", "account:favorite_tracks:qq:1", "account:favorites:qq")) {
            assertNull(PlatformIconUtils.fromReference(reference), reference);
        }
    }
}
