package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MusicCollectionPreviewTest {
    @Test void standaloneCatalogsUseAlbumMetricsAndOnlyTheirOwnActions() {
        var context = new LayoutTestContext();
        var action = new View(context);
        int size = action.dp(200);
        var preview = MusicCollectionCard.preview(context, size, "", "Catalog", "Digital", "/missing-test-icon");
        assertEquals(size, preview.getChildAt(0).getLayoutParams().width);
        assertEquals(size, preview.getChildAt(0).getLayoutParams().height);
        int cardWidth = size + 2 * (preview.dp(6) + preview.dp(1));
        assertEquals(cardWidth, preview.getLayoutParams().width);
        assertEquals(0, preview.getButtons().getChildCount());
        preview.getButtons().addView(action);
        preview.setOrientation(LinearLayout.HORIZONTAL);
        preview.setOrientation(LinearLayout.VERTICAL);
        assertEquals(cardWidth, preview.getLayoutParams().width);
        assertSame(action, preview.getButtons().getChildAt(0));
        assertEquals(1, preview.getButtons().getChildCount());
    }
}
