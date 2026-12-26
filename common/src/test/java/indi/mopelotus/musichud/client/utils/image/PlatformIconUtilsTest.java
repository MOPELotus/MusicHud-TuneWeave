package indi.mopelotus.musichud.client.utils.image;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlatformIconUtilsTest {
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
