package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedCardGrid;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class VirtualizedCardGridTest {
    @Test void appendRetainsBoundCardsButAnEqualReplacementGetsFreshListeners() {
        var context = new LayoutTestContext();
        var created = new ArrayList<View>();
        var grid = new VirtualizedCardGrid<String>(context, 100, 120, item -> {
            var card = new View(context);
            created.add(card);
            return card;
        });
        String first = new String("same");
        grid.setItems(List.of(first));
        assertEquals(1, created.size());
        View original = created.getFirst();
        grid.syncItems(List.of(first, "next"));
        grid.syncItems(List.of(first, "next"));
        assertEquals(2, created.size());
        assertNotNull(original.getParent());
        grid.syncItems(List.of(new String("same"), "next"));
        assertNull(original.getParent());
        assertEquals(4, created.size());
        grid.syncItems(List.of());
        assertNull(created.getLast().getParent());
    }
}
