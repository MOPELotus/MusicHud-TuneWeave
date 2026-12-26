package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.mc.ui.ClampingScrollView;
import indi.mopelotus.musichud.beans.api.SearchType;
import indi.mopelotus.musichud.client.ui.pages.search.SearchResultTabPage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchResultLayoutTest {
    @Test void floatingToolbarOnlyChangesTheTopInsetOfEachSearchPage() {
        var context = new LayoutTestContext();
        var tabs = new SearchResultTabPage(context, null, List.of(SearchType.MUSIC, SearchType.ALBUM));
        var songs = new ClampingScrollView(context);
        var albums = new ClampingScrollView(context);
        albums.setPadding(3, 0, 4, 5);
        tabs.getPager().addView(songs);
        tabs.getPager().addView(albums);
        for (int top : new int[] {72, 96, 0}) {
            tabs.setContentTopInset(top);
            assertEquals(top, songs.getPaddingTop());
            assertEquals(top, albums.getPaddingTop());
            assertEquals(0, songs.getPaddingLeft());
            assertEquals(0, songs.getPaddingRight());
            assertEquals(0, songs.getPaddingBottom());
            assertEquals(3, albums.getPaddingLeft());
            assertEquals(4, albums.getPaddingRight());
            assertEquals(5, albums.getPaddingBottom());
        }
    }
}
