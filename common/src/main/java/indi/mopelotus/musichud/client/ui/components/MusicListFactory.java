package indi.mopelotus.musichud.client.ui.components;

import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;

import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;

import java.util.function.Function;
import java.util.function.UnaryOperator;

public class MusicListFactory {
    public static MusicListItem createItem(ViewGroup parent) {
        return createItem(parent, (view) -> false);
    }
    public static MusicListItem createItem(ViewGroup parent, Function<View, Boolean> clickFilter) {
        return createItem(parent, clickFilter, UnaryOperator.identity());
    }

    static MusicListItem createItem(ViewGroup parent, Function<View, Boolean> clickFilter,
                                     UnaryOperator<MusicDetail> queueTrack) {
        MusicListItem item = new MusicListItem(parent.getContext());
        item.setShowPusherInfo(false);
        if (item.getBackground() == null) {
            InsetBackgroundFactory.builder()
                    .cornerRadius(item.dp(6))
                    .inset(item.dp(1))
                    .padding(new InsetBackgroundFactory.Padding(item.dp(4), item.dp(4), item.dp(4), item.dp(4)))
                    .build()
                    .applyBackgroundTo(item);
        }
        item.setClickable(true);
        item.setOnClickListener(view -> {
            if (clickFilter.apply(view)) return;
            MusicDetail musicDetail = item.getMusicDetail();
            if (musicDetail == null) return;
            QueueSubmissionFeedback.submit(view, queueTrack.apply(musicDetail));
        });
        return item;
    }
}
