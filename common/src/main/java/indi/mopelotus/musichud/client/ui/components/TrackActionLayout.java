package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.LinearLayout.LayoutParams;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;

import java.util.IdentityHashMap;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Fits track actions beside the duration on narrow rows without adding a fourth line. */
final class TrackActionLayout {
    private final LinearLayout track, thirdRow, metadata, provenance, actions;
    private final IdentityHashMap<View, Integer> wideWidths = new IdentityHashMap<>();
    private boolean compact;
    private int styledCount = -1;

    TrackActionLayout(LinearLayout track, LinearLayout thirdRow, LinearLayout metadata,
                      LinearLayout provenance, LinearLayout actions) {
        this.track = track;
        this.thirdRow = thirdRow;
        this.metadata = metadata;
        this.provenance = provenance;
        this.actions = actions;
        attachActions();
    }

    boolean isCompact() { return compact; }

    boolean update(int width) {
        // Hysteresis prevents scrollbar changes from toggling the layout on every frame.
        boolean next = width <= 0 ? compact : width < track.dp(compact ? 416 : 400);
        boolean changed = next != compact;
        if (changed) {
            compact = next;
            (compact ? track : thirdRow).removeView(actions);
            metadata.setLayoutParams(new LayoutParams(compact ? 0 : WRAP_CONTENT, MATCH_PARENT, compact ? 1 : 0));
            provenance.setLayoutParams(new LayoutParams(compact ? WRAP_CONTENT : 0, MATCH_PARENT, compact ? 0 : 1));
            attachActions();
        }
        if (changed || styledCount != actions.getChildCount()) styleButtons();
        return changed;
    }

    private void attachActions() {
        var params = new LayoutParams(WRAP_CONTENT, MATCH_PARENT);
        if (compact) {
            thirdRow.addView(actions, params);
        } else {
            params.rightMargin = track.dp(10);
            track.addView(actions, params);
        }
    }

    private void styleButtons() {
        int pad = compact ? track.dp(2) : 0;
        var background = InsetBackgroundFactory.builder()
                .inset(compact ? 0 : track.dp(1))
                .cornerRadius(track.dp(4))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .padding(new InsetBackgroundFactory.Padding(pad, pad, pad, pad)).build();
        styledCount = actions.getChildCount();
        for (int i = 0; i < styledCount; i++) {
            View action = actions.getChildAt(i);
            var params = (LayoutParams) action.getLayoutParams();
            // Preserve intrinsic text actions (e.g. podcast details) and each editor's wide width.
            int width = wideWidths.computeIfAbsent(action, ignored -> params.width);
            if (width > 0) {
                params.width = compact ? track.dp(22) : width;
                background.applyBackgroundTo(action);
            }
            params.height = track.dp(compact ? 22 : 40);
            action.setLayoutParams(params);
        }
    }
}
