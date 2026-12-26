package indi.mopelotus.musichud.client.ui.layouts;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.ViewGroup;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;

import java.util.function.Consumer;
import java.util.function.Function;

public class MusicVirtualizedListLayout extends VirtualizedListLayout<MusicDetail, MusicListItem> {
    public MusicVirtualizedListLayout(Context context) {
        this(context, MusicListFactory::createItem, item -> {});
    }

    public MusicVirtualizedListLayout(Context context, Function<ViewGroup, MusicListItem> create,
                                      Consumer<MusicListItem> onBound) {
        super(context, new Adapter<>() {
            @Override
            public long idOf(MusicDetail item) {
                return item.getId();
            }

            @Override
            public MusicListItem createItem(ViewGroup parent) {
                return create.apply(parent);
            }

            @Override
            public void clearItem(MusicListItem view) {
                view.clearData();
            }

            @Override
            public void bindItem(MusicListItem view, MusicDetail item) {
                // MusicDetail equality only compares ids. A refresh can replace the metadata.
                if (view.getMusicDetail() != null && view.getMusicDetail() != item) view.clearData();
                view.bindData(item);
                onBound.accept(view);
            }

            @Override
            public long boundIdOf(MusicListItem view) {
                return view.getMusicDetail() == null ? -1 : view.getMusicDetail().getId();
            }
        });
        setRevealMode(RevealMode.TOGETHER);
    }
}