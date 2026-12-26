package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.resources.language.I18n;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MusicCollectionPreviewTest {
    @Test void platformPreviewsKeepTheirIdentityWhenReorientedAndHideUnknownSources() {
        var context = new LayoutTestContext();
        var preview = MusicCollectionCard.preview(context, new View(context).dp(200), "", "Catalog",
                "Digital", "/missing-test-icon", TuneWeavePlatform.MIGU);
        MusicPlatformIcon source = preview.findViewByPredicate(MusicPlatformIcon.class::isInstance);
        assertNotNull(source);
        preview.setOrientation(LinearLayout.HORIZONTAL);
        assertSame(source, preview.findViewByPredicate(MusicPlatformIcon.class::isInstance));
        assertEquals(View.VISIBLE, source.getVisibility());
        assertEquals(I18n.get("musichud_tuneweave.platform.migu"), source.getContentDescription());
        assertEquals(0, preview.getButtons().getChildCount());
        source.bindReference("unknown:album:123");
        assertEquals(View.GONE, source.getVisibility());
        assertNull(source.getContentDescription());
    }

    @Test void standaloneCatalogsUseAlbumMetricsAndOnlyTheirOwnActions() {
        var context = new LayoutTestContext();
        var action = new View(context);
        int size = action.dp(200);
        var preview = MusicCollectionCard.preview(context, size, "", "Catalog", "Digital", "/missing-test-icon");
        MusicPlatformIcon source = preview.findViewByPredicate(MusicPlatformIcon.class::isInstance);
        assertNotNull(source);
        assertEquals(View.GONE, source.getVisibility(), "A local catalog must not reserve platform space");
        assertEquals(size, preview.getChildAt(0).getLayoutParams().width);
        assertEquals(size, preview.getChildAt(0).getLayoutParams().height);
        int cardWidth = size + 2 * (preview.dp(6) + preview.dp(1));
        assertEquals(cardWidth, preview.getLayoutParams().width);
        assertEquals(0, preview.getButtons().getChildCount());
        preview.getButtons().addView(action);
        preview.setOrientation(LinearLayout.HORIZONTAL);
        preview.setOrientation(LinearLayout.VERTICAL);
        assertSame(source, preview.findViewByPredicate(MusicPlatformIcon.class::isInstance));
        assertEquals(View.GONE, source.getVisibility());
        assertEquals(cardWidth, preview.getLayoutParams().width);
        assertSame(action, preview.getButtons().getChildAt(0));
        assertEquals(1, preview.getButtons().getChildCount());
    }
}
