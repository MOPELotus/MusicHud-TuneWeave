package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.ArrayAdapter;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.Spinner;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.pages.PlaylistDirectoryUpdates;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.MusicCollectionDetailView;
import indi.mopelotus.musichud.client.ui.components.MusicPlatformIcon;
import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.UrlImageView;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Management surface for playlists owned by the selected platform account. */
public final class PlatformPlaylistManagerView extends LinearLayout {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final indi.mopelotus.musichud.client.ui.layouts.ViewportListLayout<Playlist, LinearLayout> rows;
    private final Button createButton;
    private PlaylistDirectoryUpdates directory;
    private java.util.Set<String> capabilities = java.util.Set.of();
    private record Loaded(java.util.Set<String> capabilities, List<Playlist> playlists) {}
    private final TextView status;
    private List<Playlist> playlists = List.of();

    public PlatformPlaylistManagerView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LinearLayout toolbar = AccountChrome.toolbar(context,
                I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.title"), this::refresh);
        createButton = action(".button.create", v -> showCreateDialog());
        AccountChrome.styleButton(createButton, true);
        createButton.setVisibility(GONE);
        toolbar.addView(createButton, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);

        TextView hint = new TextView(context);
        hint.setText(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.description"));
        hint.setTextSize(Theme.TEXT_SIZE_NORMAL);
        hint.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        LayoutParams hintParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        hintParams.setMargins(dp(10), dp(4), dp(10), dp(12));
        body.addView(hint, hintParams);

        ScrollView scroll = new ClampingScrollView(context);
        scroll.setFillViewport(true);
        rows = new indi.mopelotus.musichud.client.ui.layouts.ViewportListLayout<>(context,
                new indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout.Adapter<>() {
            public long idOf(Playlist item) { return item.getId(); }
            public LinearLayout createItem(icyllis.modernui.view.ViewGroup parent) { return new LinearLayout(context); }
            public void clearItem(LinearLayout view) { view.removeAllViews(); view.setTag(null); }
            public long boundIdOf(LinearLayout view) { return view.getTag() instanceof Long id ? id : -1; }
            public void bindItem(LinearLayout view, Playlist playlist) {
                view.removeAllViews(); view.setTag(playlist.getId());
                view.addView(createRow(playlist, playlists.indexOf(playlist)), rowParams());
            }
        });
        rows.setDefaultItemHeight(dp(80)); rows.setAnimationsEnabled(false);
        body.addView(rows, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addView(AccountChrome.route(toolbar, scroll), new LayoutParams(MATCH_PARENT, 0, 1));

        status = new TextView(context);
        status.setTextSize(Theme.TEXT_SIZE_NORMAL);
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        status.setVisibility(GONE);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(10), dp(8), dp(10), dp(8));
        addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                tasks.attach();
                Object account = tasks.capture().account();
                directory = new PlaylistDirectoryUpdates(
                        () -> tasks.isCurrent() && tasks.capture().account() == account,
                        PlatformPlaylistManagerView.this::isShown, () -> loadPlaylists(true));
                refresh();
            }
            @Override public void onViewDetachedFromWindow(View v) {
                directory.detach();
                directory = null;
                tasks.detach();
            }
        });
    }

    @Override
    protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE && directory != null) directory.flush();
    }

    private void refresh() {
        loadPlaylists(!tasks.failed());
    }

    private void loadPlaylists(boolean refresh) {
        var platform = tuneWeave.defaultPlatform();
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.loading"));
        tasks.<Loaded>load(progress -> {
            var supported = tuneWeave.capabilities(platform);
            var values = tuneWeave.loadAccountPlaylists(platform, refresh,
                    partial -> progress.accept(new Loaded(supported, new ArrayList<>(partial.getCreatedPlaylist()))));
            return new Loaded(supported, new ArrayList<>(values.getCreatedPlaylist()));
        }, this::render, error -> showStatus(message(error)));
    }

    private void render(Loaded loaded) {
        capabilities = loaded.capabilities();
        createButton.setVisibility(capabilities.contains("playlist_write") ? VISIBLE : GONE);
        playlists = List.copyOf(loaded.playlists());
        rows.resetItems(playlists);
        if (playlists.isEmpty()) showStatus(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.empty"));
        else status.setVisibility(GONE);
    }

    private View createRow(Playlist playlist, int index) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        InsetBackgroundFactory.builder().cornerRadius(dp(12)).inset(dp(1))
                .padding(new InsetBackgroundFactory.Padding(dp(10), dp(8), dp(10), dp(8)))
                .build().applyBackgroundTo(row);

        UrlImageView cover = new UrlImageView(getContext());
        cover.setCornerRadius(dp(9));
        cover.loadUrl(playlist.getThumbnailCoverUrl(dp(56)));
        row.addView(cover, new LayoutParams(dp(56), dp(56)));

        LinearLayout text = new LinearLayout(getContext());
        text.setOrientation(VERTICAL);
        TextView name = new TextView(getContext());
        name.setText(playlist.getName());
        name.setTextSize(Theme.TEXT_SIZE_LARGE);
        name.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTooltipText(playlist.getName());
        name.setOnClickListener(v -> row.performClick());
        MusicPlatformIcon.wrapTitle(text, name, new LayoutParams(MATCH_PARENT, WRAP_CONTENT), 16)
                .bindCollection(playlist);
        TextView count = new TextView(getContext());
        count.setText(AccountChrome.trackCount(playlist.getMusicTrackCount()));
        count.setTextSize(Theme.TEXT_SIZE_NORMAL);
        count.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        text.addView(count, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LayoutParams textParams = new LayoutParams(0, WRAP_CONTENT, 1);
        textParams.setMargins(dp(12), 0, dp(8), 0);
        row.addView(text, textParams);

        var binding = tasks.capture();
        row.setFocusable(true);
        row.setContentDescription(I18n.get(MusicHud.MOD_ID + ".button.open") + " " + playlist.getName());
        row.setOnClickListener(v -> {
            var router = RouterContainer.getInstance();
            if (router != null && tasks.isCurrent(binding))
                router.pushNavigate(new MusicCollectionDetailView(getContext(), playlist, true, directory::changed));
        });
        Button more = action(".button.more", v -> showActions(playlist, index));
        row.addView(more, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return row;
    }

    private void showActions(Playlist playlist, int index) {
        if (!tasks.canMutate() || index < 0 || index >= playlists.size() || playlists.get(index) != playlist) return;
        LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(VERTICAL);
        TextView title = playlistTitle(playlist);
        title.setTextStyle(TextPaint.BOLD);
        Modal sheet = new Modal(getContext(), title, actions,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"), (button, modal) -> modal.dismiss()));
        addAction(actions, sheet, ".button.rename", () -> showRenameDialog(playlist));
        if (capabilities.contains("playlist_collection_order_write")) {
            if (index > 0) addAction(actions, sheet, ".button.moveUp", () -> move(index, index - 1));
            if (index + 1 < playlists.size()) addAction(actions, sheet, ".button.moveDown", () -> move(index, index + 1));
        }
        if (capabilities.contains("playlist_submission_write"))
            addAction(actions, sheet, ".button.submitPlaylist", () -> confirmSubmission(playlist));
        addAction(actions, sheet, ".button.delete", () -> confirmDelete(playlist));
        sheet.show();
    }

    private void addAction(LinearLayout actions, Modal sheet, String key, Runnable command) {
        var binding = tasks.capture();
        Button button = action(key, v -> {
            // Let the first modal release its focus before opening a confirmation or text field.
            if (actions.getTag() != null) return;
            actions.setTag(Boolean.TRUE);
            sheet.setOnDismissListener(() -> {
                if (tasks.isCurrent(binding) && tasks.canMutate()) command.run();
            });
            sheet.dismiss();
        });
        if (key.equals(".button.delete")) button.setTextColor(Theme.ERROR_TEXT_COLOR);
        actions.addView(button, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    private void showCreateDialog() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(VERTICAL);
        EditText name = new EditText(getContext(), null, R.attr.editTextOutlinedStyle);
        name.setSingleLine(true);
        name.setHint(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.nameHint"));
        form.addView(name, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        Spinner visibility = new Spinner(getContext());
        visibility.setAdapter(new ArrayAdapter<>(getContext(), new String[]{
                I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.public"),
                I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.private")
        }));
        form.addView(visibility, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView title = modalTitle(".text.platformPlaylist.create");
        new Modal(getContext(), title, form,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (button, modal) -> {
                    String value = name.getText().toString().trim();
                    if (value.isBlank()) return;
                    modal.dismiss();
                    boolean privatePlaylist = visibility.getSelectedItemPosition() == 1;
                    mutate(binding, () -> tuneWeave.createPlatformPlaylist(value, privatePlaylist));
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"),
                        (button, modal) -> modal.dismiss())).show();
    }

    private void showRenameDialog(Playlist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        EditText name = new EditText(getContext(), null, R.attr.editTextOutlinedStyle);
        name.setSingleLine(true);
        name.setText(playlist.getName());
        new Modal(getContext(), modalTitle(".text.platformPlaylist.rename"), name,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (button, modal) -> {
                    String value = name.getText().toString().trim();
                    if (value.isBlank()) return;
                    modal.dismiss();
                    mutate(binding, () -> tuneWeave.updatePlatformPlaylist(playlist, value, null));
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"),
                        (button, modal) -> modal.dismiss())).show();
    }

    private void confirmSubmission(Playlist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        TextView warning = new TextView(getContext());
        warning.setText(I18n.get(MusicHud.MOD_ID + ".text.submission.submitWarning"));
        new Modal(getContext(), playlistTitle(playlist), warning,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (button, modal) -> {
                    modal.dismiss();
                    var result = new java.util.concurrent.atomic.AtomicReference<indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveSubmissionOutcome>();
                    if (tasks.mutate(binding, () -> result.set(tuneWeave.submitSavedPlaylist(playlist.getSourceRef())),
                            () -> showStatus(PersonalLibraryView.submissionMessage(result.get(), false)),
                            error -> showStatus(message(error))))
                        showStatus(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.saving"));
                }), new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"), (button, modal) -> modal.dismiss())).show();
    }

    private void confirmDelete(Playlist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        TextView warning = new TextView(getContext());
        warning.setText(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.deleteWarning"));
        new Modal(getContext(), playlistTitle(playlist), warning,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.delete"), (button, modal) -> {
                    modal.dismiss();
                    mutate(binding, () -> tuneWeave.deletePlatformPlaylist(playlist));
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"),
                        (button, modal) -> modal.dismiss())).show();
    }

    private void move(int from, int to) {
        if (!tasks.canMutate() || from < 0 || to < 0 || from >= playlists.size() || to >= playlists.size()) return;
        List<Playlist> reordered = new ArrayList<>(playlists);
        Playlist moved = reordered.remove(from); reordered.add(to, moved);
        mutate(tasks.capture(), () -> tuneWeave.reorderPlatformPlaylists(List.copyOf(reordered)));
    }

    private void mutate(ScopedViewTasks.Token binding, Runnable mutation) {
        if (tasks.mutate(binding, mutation, this::refresh, error -> showStatus(message(error))))
            showStatus(I18n.get(MusicHud.MOD_ID + ".text.platformPlaylist.saving"));
    }

    private Button action(String key, View.OnClickListener listener) {
        Button button = new Button(getContext());
        button.setText(key.startsWith(".") ? I18n.get(MusicHud.MOD_ID + key) : key);
        AccountChrome.styleButton(button, false);
        var binding = tasks.capture();
        button.setOnClickListener(view -> {
            if (key.endsWith(".back") || key.endsWith(".refresh")
                    || (binding == null ? tasks.isCurrent() : tasks.isCurrent(binding))) listener.onClick(view);
        });
        return button;
    }

    private TextView playlistTitle(Playlist playlist) {
        TextView title = new TextView(getContext());
        var platform = PlatformIconUtils.fromReference(playlist.getSourceRef());
        String prefix = platform == null ? "" : I18n.get(MusicHud.MOD_ID + ".platform." + platform.apiName()) + " · ";
        title.setText(prefix + playlist.getName());
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        return title;
    }

    private TextView modalTitle(String key) {
        TextView title = new TextView(getContext());
        title.setText(key.startsWith(".") ? I18n.get(MusicHud.MOD_ID + key) : key);
        return title;
    }

    private LayoutParams rowParams() {
        LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(6));
        return params;
    }

    private void showStatus(String value) {
        status.setText(value == null ? "" : value);
        status.setVisibility(VISIBLE);
    }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }
}
