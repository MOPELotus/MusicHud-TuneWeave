package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.text.Editable;
import icyllis.modernui.text.TextWatcher;
import icyllis.modernui.widget.EditText;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import net.minecraft.client.resources.language.I18n;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

final class DetailSearch extends EditText {
    private String query = "";

    DetailSearch(Context context, Runnable changed) {
        super(context);
        setSingleLine(true);
        setHint(I18n.get(MusicHud.MOD_ID + ".detail.filter"));
        addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                query = normalize(s.toString()).strip();
                changed.run();
            }
        });
    }

    private static String normalize(String text) {
        return text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    boolean filtering() { return !query.isEmpty(); }
    boolean matches(String name) { return normalize(name).contains(query); }

    List<MusicDetail> filter(List<MusicDetail> tracks) {
        if (!filtering()) return tracks;
        return tracks.stream().filter(t -> matches(t.getName())
                || t.getAlbum() != null && matches(t.getAlbum().getName())
                || t.getArtists() != null && t.getArtists().stream().anyMatch(a -> a != null && matches(a.getName())))
                .toList();
    }
}
