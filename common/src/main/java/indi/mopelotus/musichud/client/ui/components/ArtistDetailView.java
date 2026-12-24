package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedCardGrid;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;

import java.util.LinkedHashMap;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class ArtistDetailView extends LibraryDetailPane {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final MusicService music = MusicService.getInstance();
    private final VirtualizedListLayout<MusicDetail, MusicListItem> rows;
    private final ClampingScrollView scroll;
    private final TextView name, description, albums, songs;
    private final Button footer;
    private final ProgressBar progress;
    private final UrlImageView avatar;
    private final LinkedHashMap<Long, MusicDetail> loaded = new LinkedHashMap<>();
    private int nextOffset;
    private final Artist artist;
    private boolean loading, finished, manual, retrying;
    private final LinkedHashMap<String, Album> records = new LinkedHashMap<>();
    private final VirtualizedCardGrid<Album> grid;
    private final DetailSearch search;
    private final Button mode;
    private final boolean sortable;
    private boolean showAlbums, newest;

    public ArtistDetailView(Context context, Artist artist) {
        super(context);
        this.artist = artist;
        avatar = new UrlImageView(context);
        avatar.setCircular(true);
        name = new TextView(context);
        name.setTextSize(Theme.TEXT_SIZE_LARGER);
        name.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        description = new TextView(context);
        description.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        description.setTextSize(Theme.TEXT_SIZE_NORMAL);

        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(sectionLabel(I18n.get(MusicHud.MOD_ID + ".text.artist")), new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        actions.addView(button("rotate_cw", ".button.refresh", view -> refresh()), new LayoutParams(dp(40), dp(40)));
        LinearLayout stats = new LinearLayout(context);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        albums = stat(stats);
        songs = stat(stats);
        ToggleSubscribeButton subscribe = new ToggleSubscribeButton(context);
        subscribe.bindState(music.getArtistSubscribedState(artist));
        styleButton(subscribe);
        actions.addView(subscribe, new LayoutParams(dp(40), dp(40)));
        var back = button("arrow_left", ".button.back", view -> {
            var router = RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        });

        progress = new ProgressBar(context);
        progress.setIndeterminate(true);
        scroll = new ClampingScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(VERTICAL);
        rows = new VirtualizedListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
            public long idOf(MusicDetail track) { return track.getId(); }
            public MusicListItem createItem(ViewGroup parent) { return MusicListFactory.createItem(parent); }
            public void clearItem(MusicListItem item) { item.clearData(); }
            public void bindItem(MusicListItem item, MusicDetail track) { item.bindData(track); }
            public long boundIdOf(MusicListItem item) { return item.getMusicDetail() == null ? -1 : item.getMusicDetail().getId(); }
        });
        rows.setDefaultItemHeight(dp(64));
        list.addView(rows, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        grid = new VirtualizedCardGrid<>(context, 174, 280, album -> new MusicCollectionCard(context, album));
        list.addView(grid, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        String ref = artist.getSourceRef();
        sortable = ref.startsWith("netease:") || ref.startsWith("qq:") || ref.startsWith("kugou:");
        mode = new Button(context);
        styleButton(mode);
        mode.setOnClickListener(v -> {
            if (!showAlbums && sortable && !newest) newest = true;
            else {
                showAlbums = !showAlbums;
                newest = false;
            }
            refresh();
        });
        actions.addView(mode, new LayoutParams(WRAP_CONTENT, dp(40)));
        search = new DetailSearch(context, () -> {
            scroll.scrollTo(0, 0);
            renderWorks();
        });
        actions.addView(search, new LayoutParams(dp(172), dp(40)));
        footer = new Button(context);
        footer.setTextSize(Theme.TEXT_SIZE_NORMAL);
        footer.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        footer.setVisibility(GONE);
        styleButton(footer);
        list.addView(footer, new LayoutParams(MATCH_PARENT, dp(40)));
        scroll.addView(list, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> updateWindow());
        rows.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> scroll.post(this::updateWindow));
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateWindow());
        assemble(back, actions, avatar, name, stats, description, scroll, progress);
        bindHeader(artist);
    }

    private TextView stat(LinearLayout parent) {
        TextView label = new TextView(getContext());
        label.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        label.setPadding(0, 0, dp(12), 0);
        parent.addView(label, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return label;
    }

    private void styleButton(icyllis.modernui.view.View button) {
        InsetBackgroundFactory.builder().inset(dp(1)).cornerRadius(dp(14))
                .backgroundColor(Theme.GHOST_BUTTON_STATES).build().applyBackgroundTo(button);
    }

    private ImageButton button(String icon, String key, OnClickListener listener) {
        var button = new ImageButton(getContext());
        var image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + icon + ".png");
        if (image != null) button.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), image, dp(16), dp(16)));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        var label = I18n.get(MusicHud.MOD_ID + key);
        button.setContentDescription(label);
        Tooltip.attach(button, label);
        button.setOnClickListener(listener);
        styleButton(button);
        return button;
    }

    private void bindHeader(Artist value) {
        name.setText(value.getName());
        description.setText(value.getDescription());
        bindStat(albums, value.getAlbumCount(), "disc_album");
        bindStat(songs, value.getMusicCount(), "list_music");
        avatar.loadUrl(value.getAvatarThumbnailUrl(dp(280)));
        setArtwork(value.getAvatarThumbnailUrl(1024));
    }

    private void bindStat(TextView text, int count, String icon) {
        text.setVisibility(count > 0 ? VISIBLE : GONE);
        if (count <= 0) return;
        var label = new SpannableString("  " + count);
        var image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + icon + ".png");
        if (image != null) label.setSpan(ImageUtils.getIconSpan(image), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(label);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        tasks.attach();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        tasks.detach();
        super.onDetachedFromWindow();
    }

    private void refresh() {
        if (!tasks.isCurrent()) return;
        loading = true;
        finished = manual = retrying = false;
        nextOffset = 0;
        loaded.clear();
        records.clear();
        grid.setItems(List.of());
        rows.resetItems(List.of());
        grid.setVisibility(showAlbums ? VISIBLE : GONE);
        rows.setVisibility(showAlbums ? GONE : VISIBLE);
        String key = showAlbums ? "albums" : newest ? "latest" : sortable ? "hot" : "tracks";
        mode.setText(I18n.get(MusicHud.MOD_ID + ".detail." + key) + " ↻");
        scroll.scrollTo(0, 0);
        progress.setVisibility(VISIBLE);
        footer.setVisibility(GONE);
        var api = TuneWeaveClientService.getInstance();
        tasks.<Artist>load(ignore -> api.artistHeader(artist.getSourceRef()), value -> {
            bindHeader(value);
            loading = false;
            loadMore();
        }, error -> failed(() -> refresh()));
    }

    private void renderWorks() {
        if (showAlbums) grid.syncItems(records.values().stream().filter(a -> search.matches(a.getName())).toList());
        else rows.updateItems(search.filter(List.copyOf(loaded.values())));
        scroll.post(this::updateWindow);
        if (retrying) return;
        footer.setVisibility(finished || (manual || search.filtering()) && !loading ? VISIBLE : GONE);
        footer.setEnabled(!finished);
        footer.setText(I18n.get(MusicHud.MOD_ID + (finished ? ".text.searchNoMoreResult" : ".detail.more")));
        footer.setOnClickListener(v -> loadMore());
    }

    private void updateWindow() {
        if (!tasks.isCurrent() || scroll.getHeight() <= 0) return;
        int top = scroll.getScrollY() - scroll.getPaddingTop();
        if (!showAlbums) rows.updateWindow(top, scroll.getHeight());
        int height = showAlbums ? grid.getHeight() : rows.getHeight();
        if (!loading && !finished && !manual && !search.filtering() && height - top <= scroll.getHeight() + dp(100)) loadMore();
    }

    private void loadMore() {
        if (!tasks.isCurrent() || loading) return;
        loading = true;
        retrying = finished = false;
        footer.setVisibility(GONE);
        progress.setVisibility(VISIBLE);
        int offset = nextOffset;
        boolean albumsPage = showAlbums, time = newest;
        tasks.read(() -> TuneWeaveClientService.getInstance().artistPage(artist.getSourceRef(), offset, albumsPage, time),
                page -> {
                    int previousSize = loaded.size() + records.size();
                    for (var track : page.tracks()) {
                        if (!MusicDetail.NONE.equals(track)) loaded.putIfAbsent(track.getId(), track);
                    }
                    for (var record : page.albums()) records.putIfAbsent(record.getSourceRef(), record);
                    manual = previousSize == loaded.size() + records.size();
                    nextOffset = page.nextOffset();
                    finished = page.complete() || nextOffset >= 100_000;
                    loading = false;
                    progress.setVisibility(GONE);
                    renderWorks();
                }, error -> failed(this::loadMore));
    }

    private void failed(Runnable retry) {
        loading = false;
        retrying = finished = true;
        progress.setVisibility(GONE);
        footer.setText(I18n.get(MusicHud.MOD_ID + ".button.retry"));
        footer.setEnabled(true);
        footer.setOnClickListener(v -> retry.run());
        footer.setVisibility(VISIBLE);
    }
}
