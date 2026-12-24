package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DetailSearchIndexTest {
    @Test void termsMayMatchDifferentFieldsIncludingAliasesAndTranslations() {
        Artist artist = new Artist(3, "Aurora", "", 0, 0, "", List.of(), 0, "qq:artist:3");
        Album album = new Album(2, "Night Garden", "", "", "", 1,
                new ObservableSequencedSet<>(0), new LinkedHashSet<>(List.of(artist)), PusherInfo.EMPTY, "qq:album:2");
        album.setAlias(List.of("夜花园"));
        MusicDetail track = MusicDetail.fromTuneWeave(1, "qq:track:1", "track", "ＨＡＬＯ", 1000, album, List.of(artist));
        track.setSearchNames(List.of("光环"), List.of("Shining"));
        DetailSearchIndex index = DetailSearchIndex.track(track);
        assertTrue(index.matches(DetailSearchIndex.terms("halo\u2003Aurora\u00a0garden")));
        assertTrue(index.matches(DetailSearchIndex.terms("光环 shining")));
        assertFalse(index.matches(DetailSearchIndex.terms("halo absent")));
        assertTrue(DetailSearchIndex.album(album).matches(DetailSearchIndex.terms("夜花园 aurora")));
    }

    @Test void oneEditIsAllowedOnlyForLongTermsAndEveryTermMustMatch() {
        DetailSearchIndex index = new DetailSearchIndex(List.of("halo", "night", "garden"));
        assertTrue(index.matches(DetailSearchIndex.terms("haloo nigh garden")));
        assertFalse(index.matches(DetailSearchIndex.terms("hlo")));
        assertFalse(index.matches(DetailSearchIndex.terms("halxx")));
        assertTrue(index.matches(DetailSearchIndex.terms("\t \u2003")));
    }
}
