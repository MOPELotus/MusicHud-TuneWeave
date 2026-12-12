package indi.mopelotus.musichud.client.ui.screen;

import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import java.util.Collection;

/** A single normal line is the provider's instrumental placeholder. */
public final class LyricsPanelPolicy {
    private LyricsPanelPolicy() {}
    public static boolean hasLyrics(Collection<LyricLine> lines) {
        if (lines == null) return false;
        int normal = 0;
        int untimed = 0;
        for (LyricLine line : lines) {
            if (line == null) continue;
            if (line.getType() == LyricLine.Type.NORMAL) normal++;
            else if (line.getType() == LyricLine.Type.UNSYNCED && !line.getText().isBlank()) untimed++;
        }
        return normal > 1 || (normal == 0 && untimed > 1);
    }
}
