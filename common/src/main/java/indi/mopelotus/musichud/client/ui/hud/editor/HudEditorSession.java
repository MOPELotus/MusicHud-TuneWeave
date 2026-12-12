package indi.mopelotus.musichud.client.ui.hud.editor;

import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudLayoutDocument;

import java.util.function.BiPredicate;

/** Binds a draft to the preset that was opened. Late detach events cannot save it a second time. */
final class HudEditorSession {
    enum Result { CLOSED, INVALID, FAILED }

    private final String preset;
    private final HudLayoutDocument original;
    private final BiPredicate<String, HudLayoutDocument> writer;
    private boolean closed;

    HudEditorSession(String preset, HudLayoutDocument original, BiPredicate<String, HudLayoutDocument> writer) {
        this.preset = preset;
        this.original = original;
        this.writer = writer;
    }

    Result finish(HudLayoutDocument draft, boolean valid) {
        if (closed) return Result.CLOSED;
        if (!original.equals(draft)) {
            if (!valid) return Result.INVALID;
            if (!writer.test(preset, draft)) return Result.FAILED;
        }
        closed = true;
        return Result.CLOSED;
    }

    void discard() {
        closed = true;
    }
}
