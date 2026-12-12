package indi.mopelotus.musichud.client.ui.pages;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveUniPlaylist;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.FlexWrapLayout;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Local TuneWeave Uni Playlist directory and management entry point. */
public final class UniPlaylistView extends LinearLayout {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final FlexWrapLayout list;
    private final TextView progress;
    private final TextView count;

    public UniPlaylistView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(12), dp(12), dp(24));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(VERTICAL);
        UniLibraryStyle.panel(header, 10);
        addView(header, UniLibraryStyle.field(this));

        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UniLibraryStyle.heading(context, I18n.get(MusicHud.MOD_ID + ".text.page.uniPlaylists"));
        title.setTextSize(Theme.TEXT_SIZE_LARGER);
        toolbar.addView(title, new LayoutParams(0, WRAP_CONTENT, 1));
        count = UniLibraryStyle.caption(context, "");
        toolbar.addView(count, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        toolbar.addView(UniLibraryStyle.icon(context, ".button.refresh", "rotate_cw.png", v -> refresh()),
                new LayoutParams(dp(40), dp(40)));
        header.addView(toolbar, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        header.addView(UniLibraryStyle.caption(context, I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.description")),
                UniLibraryStyle.field(this));

        FlexWrapLayout commands = new FlexWrapLayout(context);
        commands.addView(UniLibraryStyle.command(context, ".button.create", v -> showCreateDialog()), commandParams());
        commands.addView(UniLibraryStyle.command(context, ".button.import", v -> {
            if (tasks.canMutate()) showMultiImportDialog();
        }), commandParams());
        commands.addView(UniLibraryStyle.command(context, ".button.importDocument", v -> importDocument()), commandParams());
        header.addView(commands, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        progress = UniLibraryStyle.caption(context, "");
        progress.setGravity(Gravity.CENTER);
        progress.setPadding(dp(8), dp(12), dp(8), dp(12));
        progress.setVisibility(GONE);
        addView(progress, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        list = new FlexWrapLayout(context);
        addView(list, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    public void refresh() {
        progress.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.loading"));
        progress.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        progress.setVisibility(VISIBLE);
        tasks.load(progress -> tuneWeave.listUniPlaylists(), this::render, error -> showProgress(error.getMessage()));
    }

    private void render(List<TuneWeaveUniPlaylist> playlists) {
        list.removeAllViews();
        count.setText(Integer.toString(playlists.size()));
        if (playlists.isEmpty()) {
            showProgress(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.empty"));
            return;
        }
        progress.setVisibility(View.GONE);
        for (TuneWeaveUniPlaylist playlist : playlists) {
            var binding = tasks.capture();
            LinearLayout card = new LinearLayout(getContext());
            card.setOrientation(VERTICAL);
            InsetBackgroundFactory.builder().cornerRadius(dp(16)).inset(dp(1))
                    .padding(new InsetBackgroundFactory.Padding(dp(8), dp(8), dp(8), dp(8)))
                    .build().applyBackgroundTo(card);
            Tooltip.attach(card, playlist.description().isBlank() ? playlist.name()
                    : playlist.name() + "\n" + playlist.description());
            card.setOnClickListener(view -> {
                if (!tasks.isCurrent(binding)) return;
                RouterContainer router = RouterContainer.getInstance();
                if (router != null) router.pushNavigate(new UniPlaylistDetailView(getContext(), playlist));
            });

            // Directory results contain no artwork. A local monogram avoids one detail request per card.
            String name = playlist.name().strip();
            TextView artwork = new TextView(getContext());
            artwork.setGravity(Gravity.CENTER);
            artwork.setText(name.isEmpty() ? "♪" : name.substring(0, name.offsetByCodePoints(0, 1)));
            artwork.setTextSize(40);
            artwork.setTextStyle(TextPaint.BOLD);
            artwork.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            ShapeDrawable tile = new ShapeDrawable();
            tile.setCornerRadius(dp(12));
            tile.setColor(TILE_COLORS[Math.floorMod(playlist.reference().hashCode(), TILE_COLORS.length)]);
            artwork.setBackground(tile);
            card.addView(artwork, new LayoutParams(MATCH_PARENT, dp(112)));

            TextView label = UniLibraryStyle.heading(getContext(), playlist.name());
            label.setPadding(dp(4), dp(8), dp(4), 0);
            card.addView(label, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView caption = UniLibraryStyle.caption(getContext(), playlist.description().isBlank()
                    ? I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.noDescription") : playlist.description());
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setPadding(dp(4), dp(2), dp(4), dp(6));
            card.addView(caption, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            LinearLayout actions = new LinearLayout(getContext());
            actions.setGravity(Gravity.CENTER_VERTICAL);
            TextView size = UniLibraryStyle.caption(getContext(), Integer.toString(playlist.itemCount()));
            size.setPadding(dp(4), 0, 0, 0);
            size.setSingleLine(true);
            actions.addView(size, new LayoutParams(0, WRAP_CONTENT, 1));
            actions.addView(UniLibraryStyle.icon(getContext(), ".button.edit", "settings.png",
                    v -> { if (tasks.isCurrent(binding)) showEditDialog(playlist); }), actionParams());
            actions.addView(UniLibraryStyle.icon(getContext(), ".button.export", "upload.png",
                    v -> { if (tasks.isCurrent(binding)) export(playlist); }), actionParams());
            actions.addView(UniLibraryStyle.icon(getContext(), ".button.delete", "trash_2.png",
                    v -> { if (tasks.isCurrent(binding)) confirmDelete(playlist); }), actionParams());
            card.addView(actions, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            list.addView(card, new LayoutParams(dp(184), WRAP_CONTENT));
        }
    }

    private static final int[] TILE_COLORS = {0xAB755853, 0xAB405E62, 0xAB525D79, 0xAB6C526E, 0xAB506453};

    private LayoutParams actionParams() {
        return new LayoutParams(dp(36), dp(36));
    }

    private LayoutParams commandParams() {
        return new LayoutParams(WRAP_CONTENT, dp(38));
    }

    private void showCreateDialog() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        UniPlaylistMetadataDialog.show(getContext(), ".text.uniPlaylist.create", "", "",
                (name, description) -> tasks.mutate(binding, () -> tuneWeave.createUniPlaylist(name, description),
                        this::refresh, error -> showProgress(error.getMessage())));
    }

    private void showEditDialog(TuneWeaveUniPlaylist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        UniPlaylistMetadataDialog.show(getContext(), ".text.uniPlaylist.edit", playlist.name(), playlist.description(),
                (name, description) -> tasks.mutate(binding, () -> tuneWeave.updateUniPlaylist(playlist.reference(), name, description),
                        this::refresh, error -> showProgress(error.getMessage())));
    }

    private void showMultiImportDialog() {
        UniPlaylistImportDialog.showCreate(getContext(), this::refresh,
                error -> showProgress(error == null ? "" : error));
    }

    private void importDocument() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        String path = TinyFileDialogs.tinyfd_openFileDialog(
                I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.importDocument"), "", null, "JSON document", false);
        if (path == null || path.isBlank()) return;
        tasks.mutate(binding, () -> {
            try (var stream = Files.newInputStream(Path.of(path))) {
                byte[] bytes = stream.readNBytes(4 * 1024 * 1024 + 1);
                if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("Uni Playlist document is too large");
                JsonObject document = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                tuneWeave.importUniPlaylistDocument(document);
            } catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        }, this::refresh, error -> showProgress(error.getMessage()));
    }

    private void export(TuneWeaveUniPlaylist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        String safeName = playlist.name().replaceAll("[^a-zA-Z0-9._-]+", "_");
        String path = TinyFileDialogs.tinyfd_saveFileDialog(
                I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.exportDocument"),
                safeName.isBlank() ? "uni-playlist.json" : safeName + ".json", null, "JSON document");
        if (path == null || path.isBlank()) return;
        tasks.mutate(binding, () -> {
            JsonObject document = tuneWeave.exportUniPlaylist(playlist.reference());
            try { Files.writeString(Path.of(path), document.toString(), StandardCharsets.UTF_8); }
            catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        }, () -> showProgress(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.exported")), error -> showProgress(error.getMessage()));
    }

    private void confirmDelete(TuneWeaveUniPlaylist playlist) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        TextView text = new TextView(getContext());
        text.setText(I18n.get(MusicHud.MOD_ID + ".text.uniPlaylist.deleteWarning"));
        TextView title = new TextView(getContext());
        title.setText(playlist.name());
        new Modal(getContext(), title, text,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.delete"), (button, dialog) -> {
                    dialog.dismiss();
                    tasks.mutate(binding, () -> tuneWeave.deleteUniPlaylist(playlist.reference()), this::refresh, error -> showProgress(error.getMessage()));
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"), (button, dialog) -> dialog.dismiss())).show();
    }

    private void showProgress(String message) {
        if (tasks.failed()) {
            list.removeAllViews();
            count.setText("");
        }
        progress.setTextColor(tasks.failed() ? Theme.ERROR_TEXT_COLOR : Theme.SECONDARY_TEXT_COLOR);
        progress.setText(message == null || message.isBlank() ? I18n.get(MusicHud.MOD_ID + ".button.loadingError") : message);
        progress.setVisibility(VISIBLE);
    }
}
