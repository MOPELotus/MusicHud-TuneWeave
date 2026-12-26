package indi.mopelotus.musichud.client.utils.ui;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.util.List;
import java.util.function.Consumer;

/** Pre-SDL file picker from Ephern/MusicHud CloudDriveView.pickAndUpload (LGPL-3.0). */
public final class FileDialogs {
    private FileDialogs() {}

    public static void openFiles(String title, String filterLabel, List<String> extensions,
                                 @Nullable String defaultLocation, boolean allowMany,
                                 Consumer<List<String>> onResult) {
        String selected;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer patterns = stack.mallocPointer(extensions.size());
            for (String extension : extensions) patterns.put(stack.UTF8("*." + extension));
            patterns.flip();
            selected = TinyFileDialogs.tinyfd_openFileDialog(
                    title, defaultLocation, patterns, filterLabel, allowMany);
        }
        onResult.accept(selected == null || selected.isBlank() ? List.of() : List.of(selected.split("\\|")));
    }
}
