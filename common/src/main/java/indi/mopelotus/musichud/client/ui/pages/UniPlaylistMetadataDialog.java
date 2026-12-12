package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.Modal;
import net.minecraft.client.resources.language.I18n;

import java.util.function.BiConsumer;

/** Edits the client-owned name and description of a local Uni Playlist. */
final class UniPlaylistMetadataDialog {
    private UniPlaylistMetadataDialog() {
    }

    static void show(Context context, String titleKey, String initialName, String initialDescription,
                     BiConsumer<String, String> onConfirm) {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);

        EditText name = new EditText(context, null, R.attr.editTextOutlinedStyle);
        name.setSingleLine(true);
        name.setHint(text(".text.uniPlaylist.metadataNameHint"));
        name.setText(initialName == null ? "" : initialName);
        form.addView(name, UniLibraryStyle.field(form));
        TextView validation = UniLibraryStyle.caption(context, text(".text.uniPlaylist.nameRequired"));
        validation.setTextColor(Theme.ERROR_TEXT_COLOR);
        validation.setVisibility(View.GONE);
        form.addView(validation, UniLibraryStyle.field(form));

        EditText description = new EditText(context, null, R.attr.editTextOutlinedStyle);
        description.setMinLines(3);
        description.setMaxLines(6);
        description.setGravity(Gravity.TOP | Gravity.LEFT);
        description.setHint(text(".text.uniPlaylist.descriptionHint"));
        description.setText(initialDescription == null ? "" : initialDescription);
        form.addView(description, UniLibraryStyle.field(form));

        TextView title = new TextView(context);
        title.setText(text(titleKey));
        new Modal(context, title, form,
                new Modal.ActionButton(text(".button.confirm"), (button, dialog) -> {
                    String playlistName = name.getText().toString().trim();
                    if (playlistName.isBlank()) {
                        validation.setVisibility(View.VISIBLE);
                        name.requestFocus();
                        return;
                    }
                    dialog.dismiss();
                    onConfirm.accept(playlistName, description.getText().toString().trim());
                }),
                new Modal.ActionButton(text(".button.cancel"),
                        (button, dialog) -> dialog.dismiss())).show();
    }

    private static String text(String suffix) {
        return I18n.get(MusicHud.MOD_ID + suffix);
    }
}
