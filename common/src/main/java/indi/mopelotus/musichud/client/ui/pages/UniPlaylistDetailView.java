package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.ArrayAdapter;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.Spinner;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.widget.Toast;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniItem;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniPlaylist;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.QueueSubmissionFeedback;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.TrackQueueBatch;
import indi.mopelotus.musichud.client.ui.components.LibraryDetailPane;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.MusicListItem;
import indi.mopelotus.musichud.client.ui.components.PlatformSelector;
import indi.mopelotus.musichud.client.ui.components.MinecraftBackgroundView;
import indi.mopelotus.musichud.client.ui.components.MusicListFactory;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class UniPlaylistDetailView extends LibraryDetailPane implements RouterContainer.RefreshesOnLogin {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private TuneWeaveUniPlaylist playlist;
    private final ImageButton playButton;
    private final UniPlaylistRows rows = new UniPlaylistRows();
    private List<TuneWeaveUniItem> items = List.of();
    private Unregister loginChanges;
    private Object filterAccount = MusicEntityCache.captureGeneration();
    private boolean routeActive;
    private String artwork;

    public UniPlaylistDetailView(Context context, TuneWeaveUniPlaylist playlist) {
        super(context);
        this.playlist = playlist;
        typeText.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.name"));
        playedCountView.setVisibility(GONE);
        imageView.loadUrl(MusicHud.ICON_BASE64);
        updateMetadataViews();
        updateCount(playlist.itemCount());

        addCommand(".button.edit", "settings.png", this::editMetadata);
        playButton = addCommand(".button.playAll", "skip_forward_filled.png", this::playAll);
        playButton.setEnabled(false);
        addCommand(".text.uniPlaylist.addPlatformPlaylists", "list_plus.png", this::showImportDialog);
        addCommand(".text.uniPlaylist.add", "audio_lines.png", this::showAddDialog);
    }

    private ImageButton addCommand(String key, String icon, Runnable action) {
        ImageButton button = UniLibraryStyle.icon(getContext(), key, icon, v -> {
            if (tasks.canMutate()) action.run();
        });
        buttonBackgroundFactory.applyBackgroundTo(button);
        actions.addView(button, new LinearLayout.LayoutParams(dp(40), dp(40)));
        return button;
    }

    @Override public void onRoutePushed() {
        routeActive = true;
        if (isAttachedToWindow()) MinecraftBackgroundView.setArtworkOverride(this, artwork);
    }

    @Override public void onRoutePopped() {
        routeActive = false;
        tasks.detach();
        disposeFilter();
        MinecraftBackgroundView.clearArtworkOverride(this);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (routeActive) MinecraftBackgroundView.setArtworkOverride(this, artwork);
        tasks.attach();
        loginChanges = ClientViewTasks.refreshOnLogin(tasks, this::refresh);
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        tasks.detach();
        if (loginChanges != null) {
            loginChanges.unregister();
            loginChanges = null;
        }
        MinecraftBackgroundView.clearArtworkOverride(this);
        super.onDetachedFromWindow();
    }

    private void updateCount(int count) {
        SpannableString text = new SpannableString("  " + count);
        var icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/list_music.png");
        if (icon != null) text.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        musicTrackCountView.setText(text);
    }

    @Override protected void refresh() {
        if (tasks.capture() == null) return;
        Object account = MusicEntityCache.captureGeneration();
        if (account != filterAccount) {
            filterAccount = account;
            resetSearchForAccount();
        }
        playButton.setEnabled(false);
        progressBar.setVisibility(VISIBLE);
        progressBar.setIndeterminate(true);
        noMatches.setVisibility(GONE);
        String reference = playlist.reference();
        tasks.<List<TuneWeaveUniItem>>load(progress -> tuneWeave.listUniPlaylistItems(reference),
                loaded -> render(loaded, null), error -> render(List.of(), error.getMessage() == null || error.getMessage().isBlank()
                        ? I18n.get(MusicHud.MOD_ID + ".button.loadingError") : error.getMessage()));
    }

    private void render(List<TuneWeaveUniItem> loaded, String failure) {
        items = List.copyOf(loaded);
        progressBar.setVisibility(GONE);
        updateCount(items.size());
        musicTrackCountView.setVisibility(failure == null ? VISIBLE : GONE);
        playButton.setEnabled(!items.isEmpty());
        artwork = items.stream().map(TuneWeaveUniItem::coverUrl).filter(url -> url != null && !url.isBlank())
                .findFirst().orElse(null);
        imageView.loadUrl(artwork == null ? MusicHud.ICON_BASE64 : artwork);
        if (routeActive) MinecraftBackgroundView.setArtworkOverride(this, artwork);
        noMatches.setTextColor(failure == null ? Theme.SECONDARY_TEXT_COLOR : Theme.ERROR_TEXT_COLOR);
        setEmptyMessage(!items.isEmpty() ? null : failure == null
                ? I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.emptyItems") : failure);
        replaceTracks(rows.replace(items));
    }

    @Override protected MusicListItem createTrackItem(ViewGroup parent) {
        MusicListItem row = MusicListFactory.createItem(parent);
        row.setPlatformActionsEnabled(false);
        row.setOnClickListener(v -> {
            int index = currentIndex(row);
            if (index >= 0) play(items.get(index));
        });
        var up = row.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png",
                I18n.get(MusicHud.MOD_ID + ".button.moveUp"), v -> move(currentIndex(row), -1));
        up.setRotation(90);
        var down = row.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/arrow_left.png",
                I18n.get(MusicHud.MOD_ID + ".button.moveDown"), v -> move(currentIndex(row), 1));
        down.setRotation(-90);
        row.addActionButton("/assets/musichud_tuneweave/textures/gui/icons/trash_2.png",
                I18n.get(MusicHud.MOD_ID + ".button.remove"), v -> {
                    int index = currentIndex(row);
                    if (index >= 0) remove(items.get(index));
                });
        return row;
    }

    @Override protected void setItemEditingEnabled(MusicListItem item) {
        item.setExtraActionsEnabled(rows.position(item.getMusicDetail()) >= 0);
    }

    private int currentIndex(MusicListItem item) {
        return tasks.canMutate() ? rows.position(item.getMusicDetail()) : -1;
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
        nameView.setText(playlist.name());
        Tooltip.attach(nameView, playlist.name());
        extraInfo.setText(playlist.description().isBlank()
                ? I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.noDescription") : playlist.description());
    }

    private void showToast(String message) {
        ToastUtil.show(Toast.makeText(getContext(), message, Toast.LENGTH_SHORT));
    }

    private void showAddDialog() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(LinearLayout.VERTICAL);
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
        form.addView(input, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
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
        var binding = tasks.capture();
        try {
            MusicDetail track = tuneWeave.uniPlaylistItemTrack(item);
            if (tasks.isCurrent(binding)) QueueSubmissionFeedback.submit(this, track);
        } catch (CancellationException changedScope) {
            // Account changes invalidate the initiating click.
        } catch (RuntimeException error) {
            if (!tasks.isCurrent(binding)) return;
            String message = error.getMessage() == null || error.getMessage().isBlank()
                    ? I18n.get(MusicHud.MOD_ID + ".text.musicPushError") : error.getMessage();
            ToastUtil.show(Toast.makeText(getContext(), message, Toast.LENGTH_SHORT));
        }
    }

    private void playAll() {
        if (!tasks.canMutate() || items.isEmpty() || !playButton.isEnabled()) return;
        playButton.setEnabled(false);
        var selection = items;
        var binding = tasks.capture();
        TrackQueueBatch.play(selection.size(), index -> tuneWeave.uniPlaylistItemTrack(selection.get(index)),
                () -> tasks.isCurrent(binding), result -> {
                    playButton.setEnabled(true);
                    if (!result.expired()) showToast(result.message(selection.size()));
                });
    }

    private void remove(TuneWeaveUniItem item) {
        String target = playlist.reference();
        tasks.mutate(tasks.capture(), () -> tuneWeave.deleteUniPlaylistItem(target, item.id()), this::refresh,
                error -> showToast(error.getMessage()));
    }

    private void move(int from, int delta) {
        int to = from + delta;
        if (!tasks.canMutate() || from < 0 || to < 0 || from >= items.size() || to >= items.size()) return;
        List<String> ids = new ArrayList<>(items.stream().map(TuneWeaveUniItem::id).toList());
        String id = ids.remove(from); ids.add(to, id);
        String target = playlist.reference();
        tasks.mutate(tasks.capture(), () -> tuneWeave.reorderUniPlaylistItems(target, List.copyOf(ids)), this::refresh,
                error -> showToast(error.getMessage()));
    }
}
