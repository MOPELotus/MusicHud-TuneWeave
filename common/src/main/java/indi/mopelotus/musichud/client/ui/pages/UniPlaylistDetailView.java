package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.ArrayAdapter;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.Spinner;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.widget.Toast;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniItem;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniPlaylist;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.PlatformSelector;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.components.UrlImageView;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.ArrayList;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class UniPlaylistDetailView extends LinearLayout {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private TuneWeaveUniPlaylist playlist;
    private final LinearLayout panel;
    private final LinearLayout details;
    private final LinearLayout content;
    private final TextView titleView;
    private final TextView countView;
    private final Button playButton;
    private Boolean widePanel;
    private final TextView descriptionView;
    private final VirtualizedListLayout<TuneWeaveUniItem, UniRow> itemsLayout;
    private final ClampingScrollView scroll;
    private final TextView status;
    private final UrlImageView cover;
    private final Map<String, Long> rowIds = new HashMap<>();
    private long nextRowId = 1;
    private List<TuneWeaveUniItem> items = List.of();

    public UniPlaylistDetailView(Context context, TuneWeaveUniPlaylist playlist) {
        super(context);
        this.playlist = playlist;
        setOrientation(VERTICAL);
        FrameLayout body = new FrameLayout(context);
        addView(body, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        body.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        status = UniLibraryStyle.caption(context, "");
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(12), dp(16), dp(12), dp(16));
        status.setVisibility(GONE);
        content.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        panel = new LinearLayout(context);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setClickable(true);
        UniLibraryStyle.panel(panel, 10);
        body.addView(panel, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        cover = new UrlImageView(context);
        cover.setCornerRadius(dp(12));
        cover.loadUrl(MusicHud.ICON_BASE64);
        panel.addView(cover, new LayoutParams(dp(96), dp(96)));

        details = new LinearLayout(context);
        details.setOrientation(VERTICAL);
        panel.addView(details, new LayoutParams(0, MATCH_PARENT, 1));
        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(UniLibraryStyle.icon(context, ".button.back", "arrow_left.png", v -> {
            RouterContainer router = RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        }), actionParams());
        titleView = UniLibraryStyle.heading(context, playlist.name());
        heading.addView(titleView, new LayoutParams(0, WRAP_CONTENT, 1));
        heading.addView(UniLibraryStyle.icon(context, ".button.edit", "settings.png", v -> editMetadata()), actionParams());
        heading.addView(UniLibraryStyle.icon(context, ".button.refresh", "rotate_cw.png", v -> refresh()), actionParams());
        details.addView(heading, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        countView = UniLibraryStyle.caption(context, "");
        countView.setTextColor(Theme.PRIMARY_COLOR);
        countView.setPadding(dp(8), 0, dp(8), dp(2));
        details.addView(countView, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ScrollView descriptionScroll = new ScrollView(context);
        details.addView(descriptionScroll, new LayoutParams(MATCH_PARENT, 0, 1));
        descriptionView = UniLibraryStyle.caption(context, "");
        descriptionView.setPadding(dp(8), 0, dp(8), dp(4));
        descriptionScroll.addView(descriptionView, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        updateMetadataViews();
        updateCount(playlist.itemCount());

        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        playButton = UniLibraryStyle.command(context, ".button.playAll", v -> playAll());
        playButton.setEnabled(false);
        toolbar.addView(playButton, new LayoutParams(0, dp(40), 1));
        toolbar.addView(UniLibraryStyle.icon(context, ".text.uniPlaylist.addPlatformPlaylists", "list_plus.png",
                v -> { if (tasks.canMutate()) showImportDialog(); }), actionParams());
        toolbar.addView(UniLibraryStyle.icon(context, ".text.uniPlaylist.add", "audio_lines.png",
                v -> showAddDialog()), actionParams());
        details.addView(toolbar, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        scroll = new ClampingScrollView(context);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        itemsLayout = new VirtualizedListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
            public long idOf(TuneWeaveUniItem item) { return rowIds.computeIfAbsent(item.id(), ignored -> nextRowId++); }
            public UniRow createItem(ViewGroup parent) { return new UniRow(); }
            public void clearItem(UniRow row) { row.item = null; row.binding = null; row.clearData(); }
            public long boundIdOf(UniRow row) { return row.item == null ? -1 : idOf(row.item); }
            public void bindItem(UniRow row, TuneWeaveUniItem item) {
                row.item = item;
                row.binding = tasks.capture();
                row.bindData(preview(item, idOf(item)));
                int index = items.indexOf(item);
                row.up.setVisibility(index > 0 ? VISIBLE : INVISIBLE);
                row.down.setVisibility(index + 1 < items.size() ? VISIBLE : INVISIBLE);
            }
        });
        itemsLayout.setDefaultItemHeight(dp(64));
        scroll.addView(itemsLayout, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> itemsLayout.updateWindow(y, v.getHeight()));
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> itemsLayout.updateWindow(v.getScrollY(), b - t));
        content.addView(scroll, new LayoutParams(MATCH_PARENT, 0, 1));
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        boolean wide = width >= dp(780) && height >= dp(440);
        if (widePanel == null || widePanel != wide) {
            widePanel = wide;
            int gap = dp(12);
            int side = dp(248);
            int compact = dp(144);
            panel.setOrientation(wide ? VERTICAL : HORIZONTAL);
            var panelParams = (FrameLayout.LayoutParams) panel.getLayoutParams();
            panelParams.width = wide ? side : MATCH_PARENT;
            panelParams.height = wide ? MATCH_PARENT : compact;
            panelParams.gravity = Gravity.TOP | Gravity.END;
            panelParams.setMargins(gap, gap, gap, gap);
            var listParams = (FrameLayout.LayoutParams) content.getLayoutParams();
            listParams.setMargins(0, wide ? gap : compact + gap * 2, wide ? side + gap * 2 : 0, gap);
            int artwork = wide ? dp(228) : dp(96);
            cover.setLayoutParams(new LayoutParams(artwork, artwork));
            LayoutParams info = new LayoutParams(wide ? MATCH_PARENT : 0, wide ? 0 : MATCH_PARENT, 1);
            info.setMargins(wide ? 0 : gap, wide ? gap : 0, 0, 0);
            details.setLayoutParams(info);
        }
        cover.setVisibility(width < dp(380) ? GONE : VISIBLE);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private void updateCount(int count) {
        countView.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.itemCount")
                .replace("{}", Integer.toString(count)));
    }

    private void refresh() {
        playButton.setEnabled(false);
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        status.setVisibility(VISIBLE);
        status.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.loading"));
        tasks.<List<TuneWeaveUniItem>>load(progress -> tuneWeave.listUniPlaylistItems(playlist.reference()),
                loaded -> { items = loaded; render(); }, error -> showMessage(error.getMessage()));
    }

    private void render() {
        updateCount(items.size());
        playButton.setEnabled(!items.isEmpty());
        status.setVisibility(items.isEmpty() ? VISIBLE : GONE);
        status.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.emptyItems"));
        cover.loadUrl(items.stream().map(TuneWeaveUniItem::coverUrl).filter(url -> url != null && !url.isBlank())
                .findFirst().orElse(MusicHud.ICON_BASE64));
        itemsLayout.updateItems(items);
        itemsLayout.updateWindow(scroll.getScrollY(), scroll.getHeight());
    }

    private MusicDetail preview(TuneWeaveUniItem item, long id) {
        var album = new Album(0, item.album(), item.coverUrl(), "", "", 0,
                new ObservableSequencedSet<>(), new LinkedHashSet<>(), PusherInfo.EMPTY, "");
        var artists = item.artists().stream().map(name -> new Artist(0, name, "", 0, 0, "", List.of(), 0, "")).toList();
        return MusicDetail.fromTuneWeave(id, "", item.kind(), item.title(), Math.max(0, item.durationMillis()), album, artists);
    }

    private final class UniRow extends MusicListItem {
        TuneWeaveUniItem item;
        ScopedViewTasks.Token binding;
        final ImageButton up, down;
        UniRow() {
            super(UniPlaylistDetailView.this.getContext());
            setShowPusherInfo(false);
            setPlatformActionsEnabled(false);
            InsetBackgroundFactory.builder().cornerRadius(dp(7)).inset(dp(1))
                    .padding(new InsetBackgroundFactory.Padding(dp(4), dp(4), dp(4), dp(4)))
                    .build().applyBackgroundTo(this);
            setOnClickListener(v -> { if (current()) play(item); });
            up = rowAction(".button.moveUp", "arrow_left.png", 90, () -> move(items.indexOf(item), items.indexOf(item) - 1));
            down = rowAction(".button.moveDown", "arrow_left.png", -90, () -> move(items.indexOf(item), items.indexOf(item) + 1));
            rowAction(".button.remove", "trash_2.png", 0, () -> remove(item));
        }
        private boolean current() { return item != null && tasks.isCurrent(binding); }
        private ImageButton rowAction(String key, String icon, float rotation, Runnable call) {
            ImageButton button = addActionButton("/assets/musichud_tuneweave/textures/gui/icons/" + icon,
                    I18n.get(MusicHud.MOD_ID + key), v -> { if (current()) call.run(); });
            button.setRotation(rotation);
            return button;
        }
    }

    private LayoutParams actionParams() {
        LayoutParams params = new LayoutParams(dp(36), dp(36));
        params.setMargins(dp(1), 0, dp(1), 0);
        return params;
    }

    private void showImportDialog() {
        UniPlaylistImportDialog.show(getContext(), playlist, this::refresh, this::showToast);
    }

    private void editMetadata() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        var original = playlist;
        UniPlaylistMetadataDialog.show(getContext(), ".text.uniPlaylist.edit", original.name(), original.description(),
                (name, description) -> {
                    var updated = new java.util.concurrent.atomic.AtomicReference<TuneWeaveUniPlaylist>();
                    tasks.mutate(binding, () -> updated.set(tuneWeave.updateUniPlaylist(original.reference(), name, description)),
                            () -> { playlist = updated.get(); updateMetadataViews(); refresh(); }, error -> showToast(error.getMessage()));
                });
    }

    private void updateMetadataViews() {
        titleView.setText(playlist.name());
        Tooltip.attach(titleView, playlist.name());
        descriptionView.setText(playlist.description().isBlank()
                ? I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.noDescription") : playlist.description());
    }

    private void showToast(String message) {
        ToastUtil.show(Toast.makeText(getContext(), message, Toast.LENGTH_SHORT));
    }

    private void showAddDialog() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(VERTICAL);
        PlatformSelector platform = new PlatformSelector(getContext(), TuneWeavePlatform.values());
        platform.setSelectedPlatform(tuneWeave.defaultPlatform());
        form.addView(platform, UniLibraryStyle.field(form));
        Spinner kind = new Spinner(getContext());
        kind.setAdapter(new ArrayAdapter<>(getContext(), new String[]{
                I18n.get(MusicHud.MOD_ID + ".uniPlaylist.item.track"),
                I18n.get(MusicHud.MOD_ID + ".uniPlaylist.item.video")
        }));
        form.addView(kind, UniLibraryStyle.field(form));
        EditText input = new EditText(getContext(), null, R.attr.editTextOutlinedStyle);
        input.setHint(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.refHint"));
        input.setSingleLine(true);
        form.addView(input, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView title = new TextView(getContext());
        title.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.add"));
        new Modal(getContext(), title, form,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (b, modal) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isBlank()) {
                        String prefix = platform.getSelectedPlatform().apiName();
                        String itemKind = kind.getSelectedItemPosition() == 1 ? "video" : "track";
                        modal.dismiss();
                        add(binding, value.startsWith(prefix + ":") ? value : prefix + ":" + value, itemKind);
                    }
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"), (b, modal) -> modal.dismiss())).show();
    }

    private void add(ScopedViewTasks.Token binding, String reference, String kind) {
        String target = playlist.reference();
        tasks.mutate(binding, () -> tuneWeave.addUniPlaylistItem(target, reference, kind), this::refresh,
                error -> showToast(error.getMessage()));
    }

    private void play(TuneWeaveUniItem item) {
        try {
            QueueSubmissionFeedback.submit(this, tuneWeave.uniPlaylistItemTrack(item));
        } catch (RuntimeException error) {
            String message = error.getMessage() == null || error.getMessage().isBlank()
                    ? I18n.get(MusicHud.MOD_ID + ".text.musicPushError") : error.getMessage();
            ToastUtil.show(Toast.makeText(getContext(), message, Toast.LENGTH_SHORT));
        }
    }

    private void playAll() {
        if (!tasks.canMutate()) return;
        for (TuneWeaveUniItem item : items) play(item);
    }

    private void remove(TuneWeaveUniItem item) {
        String target = playlist.reference();
        tasks.mutate(tasks.capture(), () -> tuneWeave.deleteUniPlaylistItem(target, item.id()), this::refresh,
                error -> showToast(error.getMessage()));
    }

    private void move(int from, int to) {
        if (!tasks.canMutate() || from < 0 || to < 0 || from >= items.size() || to >= items.size()) return;
        List<String> ids = new ArrayList<>(items.stream().map(TuneWeaveUniItem::id).toList());
        String id = ids.remove(from); ids.add(to, id);
        String target = playlist.reference();
        tasks.mutate(tasks.capture(), () -> tuneWeave.reorderUniPlaylistItems(target, List.copyOf(ids)), this::refresh,
                error -> showToast(error.getMessage()));
    }

    private void showMessage(String message) {
        items = List.of();
        itemsLayout.resetItems(items);
        countView.setText("");
        playButton.setEnabled(false);
        status.setTextColor(Theme.ERROR_TEXT_COLOR);
        status.setVisibility(VISIBLE);
        status.setText(message == null || message.isBlank() ? I18n.get(MusicHud.MOD_ID + ".button.loadingError") : message);
    }
}
