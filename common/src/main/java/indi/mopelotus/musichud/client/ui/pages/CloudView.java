package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ProgressBar;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.widget.Toast;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.cloud.CloudUploadService;
import indi.mopelotus.musichud.client.services.cloud.CloudUploadTask;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudLibrary;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudTrack;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.components.CloudTrackItem;
import indi.mopelotus.musichud.client.ui.components.LinearProgressBar;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.dto.CloudEntryState;
import indi.mopelotus.musichud.client.ui.dto.CloudTrackEntry;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.ByteUnitFormatter;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.FileDialogs;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.LayoutTransitionReflow;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.client.utils.ui.StagedLayoutTransition;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.interfaces.Unregister;
import net.minecraft.client.resources.language.I18n;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.Locale;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Ephern/MusicHud Beta 1 CloudDriveView (LGPL-3.0), with client-owned TuneWeave operations. */
public final class CloudView extends FrameLayout {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final CloudPageLoader pages = new CloudPageLoader(tasks, ClientViewTasks.create(),
            tuneWeave::loadCloudPage, this::render, this::showPageError);
    private final VirtualizedListLayout<CloudTrackEntry, CloudTrackItem> rows;
    private final ScrollView scrollView;
    private final ProgressBar loadingRing;
    private final LinearProgressBar usageBar;
    private final LinearLayout usageInfo;
    private final TextView usageText;
    private final CloudUploadService uploads = CloudUploadService.getInstance();
    private Unregister uploadSubscription;
    private List<TuneWeaveCloudTrack> libraryTracks = List.of();
    private final Map<String, Long> cloudIds = new HashMap<>();
    private final Map<String, TuneWeaveCloudTrack> tracksByReference = new HashMap<>();
    private long nextCloudId = 1;
    private final Map<Long, Runnable> scheduledCompletion = new HashMap<>();
    private Object viewLifetime;
    private Object libraryAccount;
    private final Map<Long, Preview> previews = new HashMap<>();
    private record Preview(String song, String artist, String album, String cover, long size,
                           int duration, long bitrate, TuneWeaveCloudTrack track) {}
    private final Set<Long> refreshedUploads = new HashSet<>();
    private final TextView status;
    private boolean showingEmpty;
    private final LinearLayout topBar;
    private Set<Long> lastEntryIds = Set.of();
    private boolean initialRevealPending;
    private boolean refreshRequested;

    public CloudView(Context context) {
        super(context);
        setLayoutParams(new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        FrameLayout content = new FrameLayout(context);
        addView(content, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scrollView = new ScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scrollView.setClipToPadding(false);
        content.addView(scrollView, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        rows = new VirtualizedListLayout<>(context, new VirtualizedListLayout.Adapter<>() {
            public long idOf(CloudTrackEntry entry) { return entry.id(); }
            public CloudTrackItem createItem(ViewGroup parent) { return new CloudTrackItem(context); }
            public void clearItem(CloudTrackItem item) { item.clearData(); }
            public long boundIdOf(CloudTrackItem item) { return item.boundId(); }
            public void bindItem(CloudTrackItem item, CloudTrackEntry entry) {
                var token = tasks.capture();
                item.setActionsAllowed(() -> tasks.isCurrent(token));
                item.setOnDelete(e -> { if (tasks.isCurrent(token)) confirmDelete(e.cloudTrackInfo()); });
                item.setOnMore(e -> { if (tasks.isCurrent(token)) showTrackActions(e.cloudTrackInfo()); });
                item.setOnRetry(e -> { if (tasks.isCurrent(token)) uploads.retry(e.id()); });
                item.setOnCancel(e -> { if (tasks.isCurrent(token)) uploads.cancel(e.id()); });
                item.setOnRemove(e -> { if (tasks.isCurrent(token)) uploads.remove(e.id()); });
                item.bindData(entry);
            }
        });
        rows.setDefaultItemHeight(dp(72));
        scrollView.addView(rows, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scrollView.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            updateVirtualWindow();
            pages.maybeLoadMore(y, v.getHeight(), scrollView.getPaddingTop(), rows.getHeight(), dp(64));
        });
        scrollView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateVirtualWindow());
        scrollView.post(this::updateVirtualWindow);
        loadingRing = new ProgressBar(context);
        loadingRing.setIndeterminate(true);
        loadingRing.setVisibility(GONE);
        FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(dp(48), dp(48));
        loadingParams.gravity = Gravity.CENTER;
        content.addView(loadingRing, loadingParams);

        status = new TextView(context);
        status.setTextSize(Theme.TEXT_SIZE_NORMAL);
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(3);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setVisibility(GONE);
        content.addView(status, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));

        topBar = new LinearLayout(context);
        var layoutTransition = StagedLayoutTransition.standard();
        layoutTransition.setAnimateParentHierarchy(true);
        LayoutTransitionReflow.attach(layoutTransition);
        topBar.setLayoutTransition(layoutTransition);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setClickable(true);

        InsetBackgroundFactory buttonBackground = InsetBackgroundFactory.builder()
                .inset(dp(1)).cornerRadius(dp(14)).build();
        ImageButton back = toolbarButton(context, buttonBackground, "arrow_left.png", ".button.back", false, () -> {
            RouterContainer router = RouterContainer.getInstance();
            if (router != null) router.popNavigate();
        });
        topBar.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = new TextView(context);
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(I18n.get(MusicHud.MOD_ID + ".button.cloud"));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        titleParams.setMargins(dp(4), 0, dp(4), 0);
        topBar.addView(title, titleParams);
        topBar.addView(toolbarButton(context, buttonBackground, "rotate_cw.png", ".button.refresh", true, this::refresh),
                new LinearLayout.LayoutParams(dp(40), dp(40)));
        topBar.addView(toolbarButton(context, buttonBackground, "upload.png", ".button.upload", true, this::selectUpload),
                new LinearLayout.LayoutParams(dp(40), dp(40)));
        topBar.addView(toolbarButton(context, buttonBackground, "link.png", ".text.cloud.import", false, () -> {
            if (tasks.canMutate()) showImport();
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));

        usageInfo = new LinearLayout(context);
        usageInfo.setVisibility(GONE);
        usageInfo.setOrientation(LinearLayout.HORIZONTAL);
        usageInfo.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams usageParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        usageParams.setMargins(0, 0, dp(12), 0);
        topBar.addView(usageInfo, usageParams);
        usageBar = new LinearProgressBar(context, Theme.mediaProgressStyle());
        LinearLayout.LayoutParams usageBarParams = new LinearLayout.LayoutParams(dp(160), WRAP_CONTENT);
        usageBarParams.setMargins(dp(12), 0, dp(8), 0);
        usageInfo.addView(usageBar, usageBarParams);
        usageText = new TextView(context);
        usageText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        usageText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        usageInfo.addView(usageText, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        PanelStyle.applyDynamically(topBar, dp(16),
                new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        FrameLayout.LayoutParams topBarParams = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP);
        topBarParams.setMargins(0, dp(12), 0, dp(12));
        addView(topBar, topBarParams);

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                tasks.attach();
                viewLifetime = new Object();
                uploadSubscription = uploads.addOnChange(() -> {
                    var token = tasks.capture();
                    MuiModApi.postToUiThread(() -> {
                        if (!tasks.isCurrent(token)) return;
                        rebuildRows();
                        refreshCompletedUploads();
                    });
                });
                refresh();
                tryRevealTracks();
            }
            @Override public void onViewDetachedFromWindow(View v) {
                pages.detach();
                tasks.detach();
                if (uploadSubscription != null) { uploadSubscription.unregister(); uploadSubscription = null; }
                viewLifetime = null;
                scheduledCompletion.values().forEach(CloudView.this::removeCallbacks);
                scheduledCompletion.clear();
            }
        });
    }

    private ImageButton toolbarButton(Context context, InsetBackgroundFactory background, String iconName,
                                      String key, boolean inset, Runnable action) {
        ImageButton button = new ImageButton(context);
        background.applyBackgroundTo(button);
        Tooltip.attach(button, I18n.get(MusicHud.MOD_ID + key));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Image image = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/" + iconName);
        if (image != null) {
            var drawable = new ScaledImageDrawable(context.getResources(), image, dp(inset ? 12 : 16), dp(16));
            button.setImageDrawable(inset ? new InsetDrawable(drawable, dp(3)) : drawable);
        }
        button.setOnClickListener(view -> action.run());
        return button;
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        int inset = params.topMargin + topBar.getMeasuredHeight() + params.bottomMargin;
        if (scrollView.getPaddingTop() != inset) scrollView.setPadding(0, inset, 0, 0);
        super.onLayout(changed, left, top, right, bottom);
    }

    @Override protected void onVisibilityChanged(@icyllis.modernui.annotation.NonNull View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE && scrollView != null) scrollView.post(this::updateVirtualWindow);
    }

    private void updateVirtualWindow() {
        int viewport = scrollView.getHeight();
        if (viewport <= 0) return;
        rows.updateWindow(scrollView.getScrollY() - scrollView.getPaddingTop(), viewport);
        tryRevealTracks();
    }

    private void tryRevealTracks() {
        if (!initialRevealPending || !isShown() || scrollView.getHeight() <= 0 || rows.getChildCount() == 0) return;
        initialRevealPending = false;
        rows.setStaggerNewViews(true);
        rows.staggerReveal();
    }

    private void refresh() {
        if (pages.isDeleting()) {
            refreshRequested = true;
            return;
        }
        refreshRequested = false;
        Object account = indi.mopelotus.musichud.client.services.music.MusicEntityCache.captureGeneration();
        if (libraryAccount != account) {
            libraryAccount = account;
            cloudIds.clear();
            refreshedUploads.clear();
            previews.clear();
            scheduledCompletion.values().forEach(this::removeCallbacks);
            scheduledCompletion.clear();
        }
        // load() invalidates the old row callbacks, including when the new request fails.
        libraryTracks = List.of();
        tracksByReference.clear();
        lastEntryIds = Set.of();
        initialRevealPending = false;
        rows.setStaggerNewViews(false);
        rows.resetItems(List.of());
        usageInfo.setVisibility(GONE);
        // A refresh accounts for completions that existed when its request started.
        for (var task : uploads.snapshot()) {
            if (isCompleted(task)) refreshedUploads.add(task.getId());
        }
        showStatus("");
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        loadingRing.setVisibility(VISIBLE);
        pages.refresh();
        if (!uploads.snapshot().isEmpty()) rebuildRows();
    }

    private void showPageError(RuntimeException error) {
        loadingRing.setVisibility(GONE);
        showError(".text.cloudLoadError", error);
    }

    private void showError(String titleKey, RuntimeException error) {
        String detail = error.getMessage();
        showStatus(I18n.get(MusicHud.MOD_ID + titleKey)
                + (detail == null || detail.isBlank() ? "" : "\n" + detail));
        status.setTextColor(Theme.ERROR_TEXT_COLOR);
    }

    private void render(TuneWeaveCloudLibrary library) {
        loadingRing.setVisibility(GONE);
        libraryTracks = library.tracks();
        usageInfo.setVisibility(library.storageSize() >= 0 ? VISIBLE : GONE);
        usageText.setText(ByteUnitFormatter.formatSize(library.storageSize()) + " / "
                + (library.storageMaxSize() >= 0 ? ByteUnitFormatter.formatSize(library.storageMaxSize()) : "-"));
        usageBar.setVisibility(library.storageMaxSize() > 0 ? VISIBLE : GONE);
        usageBar.setProgressFraction(library.storageMaxSize() > 0
                ? (float) library.storageSize() / library.storageMaxSize() : 0);
        showStatus("");
        tracksByReference.clear();
        for (var track : libraryTracks) {
            tracksByReference.putIfAbsent(track.reference(), track);
            tracksByReference.putIfAbsent(track.track().getSourceRef(), track);
        }
        uploads.reconcileReferences(tracksByReference.keySet());
        rebuildRows();
        refreshCompletedUploads();
    }

    private static boolean isCompleted(CloudUploadTask task) {
        return task.getState() == CloudEntryState.COMPLETED || task.getState() == CloudEntryState.COMPLETED_PRESENTED;
    }

    private void refreshCompletedUploads() {
        if (tasks.canMutate() && uploads.snapshot().stream()
                .anyMatch(task -> isCompleted(task) && !refreshedUploads.contains(task.getId()))) refresh();
    }

    private void rebuildRows() {
        List<CloudTrackEntry> entries = new ArrayList<>();
        Set<TuneWeaveCloudTrack> showingCompletion = Collections.newSetFromMap(new IdentityHashMap<>());
        for (CloudUploadTask task : uploads.snapshot()) {
            String reference = task.getResolvedTrackId();
            TuneWeaveCloudTrack matched = reference == null || reference.isBlank() ? null : tracksByReference.get(reference);
            if (matched != null) showingCompletion.add(matched);
            entries.add(new CloudTrackEntry(task.getId(), matched == null ? uploadPreview(task) : matched, task));
            if (task.getState() == CloudEntryState.COMPLETED && !scheduledCompletion.containsKey(task.getId())) {
                Object lifetime = viewLifetime;
                Object account = libraryAccount;
                Runnable complete = () -> {
                    scheduledCompletion.remove(task.getId());
                    if (viewLifetime != lifetime || libraryAccount != account || !tasks.isCurrent()) return;
                    uploads.markPresented(task.getId());
                    uploads.reconcileReferences(tracksByReference.keySet());
                    rebuildRows();
                };
                scheduledCompletion.put(task.getId(), complete);
                postDelayed(complete, CloudUploadService.COMPLETION_PRESENTATION_MILLIS);
            }
        }
        for (TuneWeaveCloudTrack track : libraryTracks) {
            if (!showingCompletion.contains(track)) {
                entries.add(new CloudTrackEntry(cloudIds.computeIfAbsent(track.reference(), key -> nextCloudId++), track, null));
            }
        }
        Set<Long> activeUploads = new HashSet<>();
        for (var entry : entries) if (entry.task() != null) activeUploads.add(entry.id());
        previews.keySet().retainAll(activeUploads);
        Set<Long> ids = new HashSet<>();
        for (var entry : entries) ids.add(entry.id());
        if (ids.equals(lastEntryIds)) {
            rows.updateItems(entries);
        } else if (lastEntryIds.isEmpty()) {
            rows.resetItems(entries);
            lastEntryIds = ids;
            initialRevealPending = !entries.isEmpty();
        } else {
            rows.syncItems(entries);
            lastEntryIds = ids;
        }
        if (entries.isEmpty() && loadingRing.getVisibility() == GONE && status.getVisibility() == GONE) {
            showStatus(I18n.get(MusicHud.MOD_ID + ".text.cloudEmpty"));
            showingEmpty = true;
        } else if (showingEmpty && !entries.isEmpty()) {
            showStatus("");
        }
        updateVirtualWindow();
    }

    private TuneWeaveCloudTrack uploadPreview(CloudUploadTask task) {
        Preview cached = previews.get(task.getId());
        if (cached != null && Objects.equals(cached.song(), task.getSong())
                && Objects.equals(cached.artist(), task.getArtist()) && Objects.equals(cached.album(), task.getAlbum())
                && Objects.equals(cached.cover(), task.getCoverDataUri()) && cached.size() == task.getFileSize()
                && cached.duration() == task.getDurationMillis() && cached.bitrate() == task.getBitrate()) return cached.track();
        var album = new indi.mopelotus.musichud.beans.music.Album(0, task.getAlbum(), task.getCoverDataUri(), "", "", 0,
                new indi.mopelotus.musichud.utils.collections.ObservableSequencedSet<>(), new LinkedHashSet<>(),
                indi.mopelotus.musichud.beans.music.PusherInfo.EMPTY, "");
        List<Artist> artists = task.getArtist().isBlank() ? List.of()
                : List.of(new Artist(0, task.getArtist(), "", 0, 0, "", List.of(), 0, ""));
        var detail = MusicDetail.fromTuneWeave(task.getId(), "", "cloud_upload",
                task.getSong().isBlank() ? task.getFileName() : task.getSong(), task.getDurationMillis(), album, artists);
        var track = new TuneWeaveCloudTrack("", detail, task.getFileName(), task.getFileSize(), "", task.getBitrate(), "", "", "");
        previews.put(task.getId(), new Preview(task.getSong(), task.getArtist(), task.getAlbum(), task.getCoverDataUri(),
                task.getFileSize(), task.getDurationMillis(), task.getBitrate(), track));
        return track;
    }

    private void selectUpload() {
        var token = tasks.capture();
        if (!tasks.canMutate()) return;
        List<String> extensions = List.of("mp3", "wav", "flac", "m4a", "mp4", "ogg", "opus");
        FileDialogs.openFiles(
                I18n.get(MusicHud.MOD_ID + ".text.cloudUploadTitle"),
                I18n.get(MusicHud.MOD_ID + ".text.cloudUploadFilter").replace("{}", String.join(", ", extensions)),
                extensions, null, true, paths -> {
                    if (paths.isEmpty() || !tasks.isCurrent(token)) return;
                    RuntimeException failure = null;
                    for (String path : paths) {
                        if (!tasks.isCurrent(token)) return;
                        if (path.isBlank()) continue;
                        try { uploads.enqueue(Path.of(path)); }
                        catch (java.util.concurrent.CancellationException cancelled) { return; }
                        catch (RuntimeException error) { if (failure == null) failure = error; }
                    }
                    if (!tasks.isCurrent(token)) return;
                    rebuildRows();
                    if (failure != null) showStatus(message(failure));
                });
    }

    private void showTrackActions(TuneWeaveCloudTrack track) {
        if (!tasks.canMutate()) return;
        LinearLayout actions = form();
        TextView metadata = UniLibraryStyle.caption(getContext(), cloudMetadata(track));
        metadata.setMaxLines(3);
        metadata.setEllipsize(TextUtils.TruncateAt.END);
        actions.addView(metadata, UniLibraryStyle.field(actions));
        Modal[] holder = new Modal[1];
        actions.addView(action(".button.download", v -> { holder[0].dismiss(); selectDownload(track); }));
        actions.addView(action(".button.match", v -> { holder[0].dismiss(); showMatch(track); }));
        actions.addView(action(".button.lyrics", v -> { holder[0].dismiss(); showLyrics(track); }));
        holder[0] = new Modal(getContext(), title(track.track().getName()), actions, cancel());
        holder[0].show();
    }

    private void selectDownload(TuneWeaveCloudTrack cloudTrack) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        String fallback = cloudTrack.filename().isBlank() ? cloudTrack.track().getName() + ".audio"
                : cloudTrack.filename();
        String path = TinyFileDialogs.tinyfd_saveFileDialog(
                I18n.get(MusicHud.MOD_ID + ".text.cloud.download"), fallback, null, "Audio file");
        if (path == null || path.isBlank()) return;
        mutate(binding, ".text.cloud.downloading", () -> tuneWeave.downloadCloudTrack(cloudTrack, Path.of(path)));
    }

    private void showImport() {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        LinearLayout form = form();
        EditText song = input(".text.cloud.requiredSong");
        EditText artist = input(".text.cloud.artistHint");
        EditText album = input(".text.cloud.albumHint");
        EditText md5 = input(".text.cloud.md5Hint");
        EditText source = input(".text.cloud.sourceHint");
        EditText bitrate = input(".text.cloud.bitrateHint");
        EditText size = input(".text.cloud.sizeHint");
        EditText type = input(".text.cloud.typeHint");
        TextView validation = UniLibraryStyle.caption(getContext(), I18n.get(MusicHud.MOD_ID + ".text.cloud.invalidFields"));
        validation.setTextColor(Theme.ERROR_TEXT_COLOR);
        validation.setVisibility(GONE);
        form.addView(validation, UniLibraryStyle.field(form));
        for (EditText value : List.of(song, md5, bitrate, size, type, artist, album, source)) {
            form.addView(value, UniLibraryStyle.field(form));
        }
        ScrollView fields = new ScrollView(getContext());
        fields.addView(form, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        new Modal(getContext(), title(".text.cloud.import"), fields,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.import"), (button, modal) -> {
                    try {
                        long bitrateValue = Long.parseLong(text(bitrate));
                        long sizeValue = Long.parseLong(text(size));
                        if (text(song).isBlank() || text(md5).isBlank() || text(type).isBlank()
                                || bitrateValue < 1000 || sizeValue <= 0) {
                            validation.setVisibility(VISIBLE);
                            fields.scrollTo(0, 0);
                            return;
                        }
                        modal.dismiss();
                        String md5Value = text(md5), sourceValue = text(source), typeValue = text(type);
                        String songValue = text(song), artistValue = text(artist), albumValue = text(album);
                        mutate(binding, ".text.cloud.saving", () -> tuneWeave.importCloudTrack(md5Value, sourceValue,
                                bitrateValue, sizeValue, typeValue, songValue, artistValue, albumValue));
                    } catch (NumberFormatException ignored) {
                        validation.setVisibility(VISIBLE);
                        fields.scrollTo(0, 0);
                    }
                }), cancel()).show();
    }

    private void showMatch(TuneWeaveCloudTrack cloudTrack) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        EditText target = input(".text.cloud.targetHint");
        new Modal(getContext(), title(".text.cloud.match"), target,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (button, modal) -> {
                    modal.dismiss();
                    String targetValue = text(target);
                    mutate(binding, ".text.cloud.saving", () -> tuneWeave.matchCloudTrack(cloudTrack, targetValue));
                }), cancel()).show();
    }

    private void showLyrics(TuneWeaveCloudTrack cloudTrack) {
        tasks.read(() -> {
            var lyrics = tuneWeave.loadCloudLyrics(cloudTrack);
            String advanced = lyrics.getWordByWordLyric().getLyric();
            return advanced.isBlank() ? lyrics.getLyric().getLyric() : advanced;
        }, content -> showTextModal(cloudTrack.track().getName(), content), error -> showStatus(message(error)));
    }

    private void confirmDelete(TuneWeaveCloudTrack cloudTrack) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        TextView warning = Modal.text(getContext(), I18n.get(MusicHud.MOD_ID + ".modal.deleteCloudTrack.warning"),
                Theme.NORMAL_TEXT_COLOR);
        Modal.titled(getContext(), I18n.get(MusicHud.MOD_ID + ".modal.deleteCloudTrack.title"), Modal.scrollable(warning),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.deleteCloudTrack.button1"), (button, modal) -> {
                    modal.dismiss();
                    deleteTrack(binding, cloudTrack);
                }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.deleteCloudTrack.button2"), (button, modal) -> modal.dismiss())
        ).show();
    }

    private void deleteTrack(ScopedViewTasks.Token binding, TuneWeaveCloudTrack cloudTrack) {
        pages.delete(binding, cloudTrack.reference(), () -> tuneWeave.deleteCloudTrack(cloudTrack), () -> {
            ToastUtil.showOnUiThread(Toast.makeText(getContext(),
                    I18n.get(MusicHud.MOD_ID + ".text.cloudDeleteSuccess"), Toast.LENGTH_SHORT));
            afterDelete(binding);
        }, error -> {
            showError(".text.cloudDeleteFailed", error);
            afterDelete(binding);
        });
    }

    private void afterDelete(ScopedViewTasks.Token binding) {
        // The mutation guard is released after the success/failure callback returns.
        post(() -> {
            if (!tasks.isCurrent(binding)) return;
            if (refreshRequested) refresh();
            else refreshCompletedUploads();
        });
    }

    private void mutate(ScopedViewTasks.Token binding, String pendingKey, Runnable operation) {
        if (tasks.mutate(binding, operation, this::refresh, error -> showStatus(message(error))))
            showStatus(I18n.get(MusicHud.MOD_ID + pendingKey));
    }

    private void showTextModal(String heading, String content) {
        TextView body = new TextView(getContext());
        body.setText(content == null || content.isBlank()
                ? I18n.get(MusicHud.MOD_ID + ".text.cloud.noLyrics") : content);
        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        new Modal(getContext(), title(heading), scroll,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"),
                        (button, modal) -> modal.dismiss())).show();
    }

    private Button action(String key, View.OnClickListener listener) {
        var binding = tasks.capture();
        return UniLibraryStyle.command(getContext(), key, view -> {
            if (tasks.isCurrent(binding)) listener.onClick(view);
        });
    }

    private EditText input(String key) {
        EditText input = new EditText(getContext(), null, R.attr.editTextOutlinedStyle);
        input.setHint(I18n.get(MusicHud.MOD_ID + key));
        input.setSingleLine(true);
        return input;
    }

    private LinearLayout form() {
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(LinearLayout.VERTICAL);
        return form;
    }

    private TextView title(String keyOrText) {
        TextView title = new TextView(getContext());
        title.setText(keyOrText.startsWith(".") ? I18n.get(MusicHud.MOD_ID + keyOrText) : keyOrText);
        return title;
    }

    private Modal.ActionButton cancel() {
        return new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"),
                (button, modal) -> modal.dismiss());
    }

    private void showStatus(String value) {
        showingEmpty = false;
        status.setTextColor(tasks.failed() ? Theme.ERROR_TEXT_COLOR : Theme.SECONDARY_TEXT_COLOR);
        Tooltip.attach(status, value);
        status.setText(value == null ? "" : value);
        status.setVisibility(value == null || value.isBlank() ? GONE : VISIBLE);
    }

    private static String text(EditText input) { return input.getText().toString().trim(); }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }

    private static String cloudMetadata(TuneWeaveCloudTrack cloudTrack) {
        StringBuilder result = new StringBuilder();
        if (!cloudTrack.filename().isBlank()) result.append(cloudTrack.filename());
        if (cloudTrack.fileSize() > 0) append(result, formatBytes(cloudTrack.fileSize()));
        if (cloudTrack.bitrate() > 0) append(result, (cloudTrack.bitrate() / 1000) + " kbps");
        if (!cloudTrack.matchedTrackReference().isBlank()) append(result, cloudTrack.matchedTrackReference());
        return result.toString();
    }

    private static void append(StringBuilder builder, String value) {
        if (!builder.isEmpty()) builder.append("  ·  ");
        builder.append(value);
    }

    private static String formatBytes(long value) {
        if (value < 0) return "-";
        if (value < 1024) return value + " B";
        double kb = value / 1024d;
        if (kb < 1024) return String.format(Locale.ROOT, "%.1f KiB", kb);
        double mb = kb / 1024d;
        if (mb < 1024) return String.format(Locale.ROOT, "%.1f MiB", mb);
        return String.format(Locale.ROOT, "%.1f GiB", mb / 1024d);
    }
}
