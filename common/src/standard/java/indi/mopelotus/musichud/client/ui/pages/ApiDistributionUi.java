package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import icyllis.modernui.widget.LinearLayout.LayoutParams;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.client.ui.components.Modal;
import indi.mopelotus.musichud.client.ui.components.SettingsPanel;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.interfaces.ServerConfig;
import indi.mopelotus.musichud.server.api.*;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import static icyllis.modernui.view.ViewGroup.LayoutParams.*;
import static icyllis.modernui.view.View.*;

/** Download controls compiled only into the standard distribution. */
public final class ApiDistributionUi {
    private static final ServerConfig serverConfig = ServerConfig.getInstance();

    private ApiDistributionUi() {}

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kib = bytes / 1024.0;
        if (kib < 1024) return String.format("%.1f KiB", kib);
        double mib = kib / 1024.0;
        if (mib < 100) return String.format("%.1f MiB", mib);
        return String.format("%.0f MiB", mib);
    }

    public static @NotNull View create(Context context, InsetBackgroundFactory backgroundFactory, EditText[] serverApiBinaryPathInput) {
        return controls(context, backgroundFactory, serverApiBinaryPathInput, () -> {}).button();
    }

    /** Opens the existing download interface and starts only its idle download action. */
    public static AutoCloseable openAndStart(View owner, Runnable onDismiss) {
        DownloadControl controls = controls(owner.getContext(), InsetBackgroundFactory.builder().build(), new EditText[1], onDismiss);
        controls.open().accept(true);
        return controls.close()::run;
    }

    private record DownloadControl(View button, java.util.function.Consumer<Boolean> open, Runnable close) {}

    private static DownloadControl controls(Context context, InsetBackgroundFactory backgroundFactory,
                                            EditText[] serverApiBinaryPathInput, Runnable onDismiss) {
        final boolean[] showing = {false};
        final long[] presentation = {0};
        Button downloadApiServerButton = new Button(context);
        downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
        downloadApiServerButton.setTextColor(Theme.PRIMARY_COLOR);
        downloadApiServerButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        downloadApiServerButton.setMinimumHeight(downloadApiServerButton.dp(36));
        backgroundFactory.applyBackgroundTo(downloadApiServerButton);

        final String downloadingText = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.downloading");
        final String button1Text = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.button1");
        final String button2Text = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.button2");
        final String button1CancelText = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.downloading.button1");
        final String button2hideText = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.downloading.button2");
        final String button1YesText = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done.button1");
        final String button2NoText = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done.button2");

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(context);
        title.setTextSize(Theme.TEXT_SIZE_LARGE);

        TextView description = new TextView(context);
        String desc = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.description");
        description.setText(desc);
        description.setTextSize(Theme.TEXT_SIZE_NORMAL);

        description.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        Button manifest = new Button(context);
        manifest.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.manifest"));
        manifest.setTextColor(Theme.PRIMARY_COLOR);
        manifest.setTextSize(Theme.TEXT_SIZE_NORMAL);
        backgroundFactory.applyBackgroundTo(manifest);
        manifest.setOnClickListener(v -> net.minecraft.util.Util.getPlatform().openUri(
                java.net.URI.create(ApiServerFetcher.TUNEWEAVE_MANIFEST_URL)));

        Path path;
        try {
            path = Paths.get(serverConfig.getServerApiBinaryExecutablePath());
        } catch (java.nio.file.InvalidPathException invalid) {
            path = Paths.get("tuneweave-music-client");
        }
        while (!Files.isDirectory(path)) {
            path = path.getParent();
            if (path == null) {
                path = Paths.get("tuneweave-music-client");
                break;
            }
        }
        final Path[] targetDir = {path};
        final ApiServerFetcher.ReleaseSummary[] latestRelease = {null};

        LinearLayout directoryLayout = new LinearLayout(context);
        directoryLayout.setOrientation(LinearLayout.HORIZONTAL);

        TextView existingVersionWarning = new TextView(context);
        existingVersionWarning.setTextSize(Theme.TEXT_SIZE_NORMAL);
        existingVersionWarning.setTextColor(Theme.WARN_TEXT_COLOR);
        existingVersionWarning.setVisibility(GONE);

        TextView directoryText = new TextView(context);
        directoryText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        directoryText.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.dir"));

        EditText directoryTextInput = new EditText(context, null, R.attr.editTextOutlinedStyle);
        directoryTextInput.setHint(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.dir.field.hint"));
        directoryTextInput.setTextSize(Theme.TEXT_SIZE_NORMAL);
        directoryTextInput.setTextColor(Theme.NORMAL_TEXT_COLOR);
        directoryTextInput.setMinimumWidth(0);
        directoryTextInput.setSingleLine(true);
        directoryTextInput.setText(targetDir[0].toString());

        Button selectDirectoryButton = new Button(context);
        selectDirectoryButton.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.dir.button.select"));
        selectDirectoryButton.setTextColor(Theme.PRIMARY_COLOR);
        selectDirectoryButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        backgroundFactory.applyBackgroundTo(selectDirectoryButton);
        selectDirectoryButton.setOnClickListener(v -> {
            Path defaultPath = targetDir[0].toAbsolutePath();
            String folder = TinyFileDialogs.tinyfd_selectFolderDialog(
                    I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.dir.dialog.title"), defaultPath.toString());
            if (folder != null) {
                targetDir[0] = Paths.get(folder);
                directoryTextInput.setText(folder);
                checkExistingVersion(targetDir[0], latestRelease[0] != null ? latestRelease[0].tag() : null, existingVersionWarning);
            }
        });

        directoryLayout.setGravity(Gravity.CENTER_VERTICAL);
        directoryLayout.addView(directoryTextInput, new LayoutParams(0, WRAP_CONTENT, 1));
        directoryLayout.addView(selectDirectoryButton, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        TextView proxyText = new TextView(context);
        proxyText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        proxyText.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.proxy"));

        Spinner proxySpinner = new Spinner(context);
        String[] proxyLabels = Arrays.stream(ApiServerFetcher.DownloadProxy.values())
                .map(dp -> I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.proxy." + dp.name())).toArray(String[]::new);
        ArrayAdapter<String> proxyAdapter = new ArrayAdapter<>(context, proxyLabels) {
            @Override
            @NotNull
            public View getView(int position, View convertView, @NotNull ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextSize(Theme.TEXT_SIZE_NORMAL);
                return tv;
            }
            @Override
            public View getDropDownView(int position, View convertView, @NotNull ViewGroup parent) {
                View dropDownView = super.getDropDownView(position, convertView, parent);
                if (dropDownView instanceof TextView tv) {
                    tv.setTextSize(Theme.TEXT_SIZE_NORMAL);
                    return tv;
                } else {
                    return dropDownView;
                }
            }
        };
        proxySpinner.setAdapter(proxyAdapter);
        proxySpinner.setSelection(0);

        LinearLayout releaseInfoLayout = new LinearLayout(context);
        releaseInfoLayout.setOrientation(LinearLayout.HORIZONTAL);
        releaseInfoLayout.setGravity(Gravity.CENTER_VERTICAL);

        TextView releaseNameLabel = new TextView(context);
        releaseNameLabel.setTextSize(Theme.TEXT_SIZE_LARGE);
        releaseNameLabel.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        releaseNameLabel.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.fetching"));

        Button refreshReleaseButton = new Button(context);
        refreshReleaseButton.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.refresh"));
        refreshReleaseButton.setTextColor(Theme.PRIMARY_COLOR);
        refreshReleaseButton.setTextSize(Theme.TEXT_SIZE_NORMAL);
        backgroundFactory.applyBackgroundTo(refreshReleaseButton);
        refreshReleaseButton.setOnClickListener(v -> {
            refreshReleaseInfo(releaseNameLabel, latestRelease, targetDir, existingVersionWarning, presentation, showing);
        });

        releaseInfoLayout.addView(releaseNameLabel, new LayoutParams(0, WRAP_CONTENT, 1));
        releaseInfoLayout.addView(refreshReleaseButton, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        var progressBar = SettingsPanel.progress(context);
        TextView progressText = new TextView(context);
        progressText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        progressText.setTextColor(Theme.NORMAL_TEXT_COLOR);
        progressText.setGravity(Gravity.END);

        LinearLayout idlePage = new LinearLayout(context);
        idlePage.setOrientation(LinearLayout.VERTICAL);
        idlePage.addView(releaseInfoLayout, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        idlePage.addView(description);
        idlePage.addView(manifest, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        directoryText.setPadding(0, content.dp(12), 0, content.dp(4));
        idlePage.addView(directoryText);
        idlePage.addView(directoryLayout, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        idlePage.addView(existingVersionWarning);
        proxyText.setPadding(0, content.dp(12), 0, content.dp(4));
        idlePage.addView(proxyText);
        idlePage.addView(proxySpinner, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        TextView dlDesc = new TextView(context);
        dlDesc.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.downloading.description"));
        dlDesc.setTextSize(Theme.TEXT_SIZE_NORMAL);

        LinearLayout progressPage = new LinearLayout(context);
        progressPage.setOrientation(LinearLayout.VERTICAL);
        progressPage.setVisibility(GONE);
        progressPage.addView(dlDesc);
        var barParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        barParams.setMargins(0, content.dp(12), 0, content.dp(4));
        progressPage.addView(progressBar, barParams);
        progressPage.addView(progressText, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout donePage = new LinearLayout(context);
        donePage.setOrientation(LinearLayout.VERTICAL);
        donePage.setVisibility(GONE);

        String doneTitle = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done.title");

        TextView doneDesc = new TextView(context);
        doneDesc.setTextSize(Theme.TEXT_SIZE_NORMAL);
        doneDesc.setTextColor(Theme.NORMAL_TEXT_COLOR);

        donePage.addView(doneDesc);

        content.addView(idlePage);
        content.addView(progressPage);
        content.addView(donePage);

        ApiDownloadSession downloadSession = ApiDownloadSession.getInstance();

        String baseTitle = I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.title");
        java.util.function.Consumer<ApiDownloadSession.Page> setPage = page -> {
            if (page != ApiDownloadSession.Page.DOWNLOADING) progressBar.setIndeterminate(false);
            switch (page) {
                case IDLE -> {
                    title.setText(baseTitle);
                    idlePage.setVisibility(VISIBLE);
                    progressPage.setVisibility(GONE);
                    donePage.setVisibility(GONE);
                }
                case DOWNLOADING -> {
                    title.setText(baseTitle);
                    idlePage.setVisibility(GONE);
                    progressPage.setVisibility(VISIBLE);
                    donePage.setVisibility(GONE);
                }
                case DONE -> {
                    title.setText(doneTitle);
                    idlePage.setVisibility(GONE);
                    progressPage.setVisibility(GONE);
                    donePage.setVisibility(VISIBLE);
                }
            }
        };

        Modal.ActionButton cancelBtn = new Modal.ActionButton(button2Text, (btn, dialog) -> {
            if (ApiDownloadSession.Page.DONE.equals(downloadSession.snapshot().page())) {
                downloadSession.reset();
                setPage.accept(ApiDownloadSession.Page.IDLE);
                downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
            }
            dialog.dismiss();
        });

        Modal.ActionButton confirmButton = new Modal.ActionButton(button1Text, (btn, dialog) -> {
            ApiDownloadSession.Page page = downloadSession.snapshot().page();
            if (ApiDownloadSession.Page.IDLE.equals(page)) {
                String destination = directoryTextInput.getText().toString().trim();
                try {
                    if (destination.isEmpty()) throw new IllegalArgumentException();
                    Path selected = Paths.get(destination);
                    if (Files.exists(selected) && !Files.isDirectory(selected)) throw new IllegalArgumentException();
                    targetDir[0] = selected;
                } catch (IllegalArgumentException error) {
                    existingVersionWarning.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.invalidDirectory"));
                    existingVersionWarning.setVisibility(VISIBLE);
                    return;
                }
                if (!downloadSession.tryStart(targetDir[0])) return;
                btn.setText(button1CancelText);
                cancelBtn.setText(button2hideText);
                setPage.accept(ApiDownloadSession.Page.DOWNLOADING);
                progressBar.setProgressFraction(0);
                progressBar.setIndeterminate(true);
                progressText.setText("");
                downloadApiServerButton.setText(downloadingText);

                try {
                    Files.createDirectories(targetDir[0]);
                } catch (IOException ignored) {}

                ApiBinaryUpdateService updateService = ApiBinaryUpdateService.getInstance();

                // Onboarding may start before the spinner receives its first layout.
                int selectedIndex = Math.max(0, proxySpinner.getSelectedItemPosition());
                ApiServerFetcher.DownloadProxy selectedProxy = ApiServerFetcher.DownloadProxy.values()[selectedIndex];
                long sessionGeneration = downloadSession.generation();

                CompletableFuture<ApiBinaryUpdateService.DownloadedRelease> future = updateService.downloadToTemp(targetDir[0], selectedProxy,
                        (downloaded, total) -> downloadSession.reportProgress(downloaded, total, sessionGeneration),
                        downloadSession.cancelFlag());
                downloadSession.setFuture(future);
                future.thenAccept(downloaded -> {
                    if (!downloadSession.complete(sessionGeneration, downloaded)) return;
                    downloaded.tempFile().toFile().deleteOnExit();
                    MuiModApi.postToUiThread(() -> {
                        if (!showing[0] || downloadSession.generation() != sessionGeneration) return;
                        ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done"));
                        doneDesc.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done.description")
                                .replace("{path}", downloaded.tempFile().toString()));
                        setPage.accept(ApiDownloadSession.Page.DONE);
                        btn.setText(button1YesText);
                        btn.setEnabled(true);
                        cancelBtn.setText(button2NoText);
                        cancelBtn.getButton().setVisibility(VISIBLE);
                        cancelBtn.getButton().setScaleX(1f);
                        cancelBtn.getButton().setAlpha(1f);
                        downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServerDone"));
                    });
                }).exceptionally(ex -> {
                    if (!downloadSession.fail(sessionGeneration)) return null;
                    MuiModApi.postToUiThread(() -> {
                        if (!showing[0] || downloadSession.generation() != sessionGeneration) return;
                        if (ex instanceof CancellationException || ex.getCause() instanceof CancellationException) {
                            ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.cancelled"));
                        } else if (TuneWeaveCompatibility.causedByUnconfirmedCompatibility(ex)) {
                            ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.compatibilityUnknown"));
                        } else {
                            ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.error") + ": " + ex.getMessage());
                        }
                        setPage.accept(ApiDownloadSession.Page.IDLE);
                        btn.setText(button1Text);
                        btn.setEnabled(true);
                        cancelBtn.setText(button2Text);
                        cancelBtn.getButton().setVisibility(VISIBLE);
                        cancelBtn.getButton().setScaleX(1f);
                        cancelBtn.getButton().setAlpha(1f);
                        downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
                    });
                    return null;
                });
            } else if (ApiDownloadSession.Page.DOWNLOADING.equals(page)) {
                downloadSession.cancel();
                setPage.accept(ApiDownloadSession.Page.IDLE);
                btn.setText(button1Text);
                btn.setEnabled(true);
                cancelBtn.setText(button2Text);
                downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
            } else if (ApiDownloadSession.Page.DONE.equals(page)) {
                ApiBinaryUpdateService updateService = ApiBinaryUpdateService.getInstance();
                ApiBinaryUpdateService.DownloadedRelease downloaded = downloadSession.snapshot().release();
                Path finalPath = downloaded == null ? null
                        : updateService.resolveFinalPath(downloaded);
                if (finalPath == null) {
                    ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.renameFailed"));
                    return;
                }
                Path installDir = downloadSession.snapshot().targetDir();
                if (installDir == null || !updateService.recordManagedInstallation(installDir, downloaded, finalPath.getFileName().toString())) {
                    ToastUtil.show(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.renameFailed"));
                    return;
                }
                String configPath = updateService.relativizePath(finalPath);
                serverConfig.setServerApiBinaryExecutablePath(configPath);
                serverConfig.save();
                if (serverApiBinaryPathInput[0] != null) {
                    serverApiBinaryPathInput[0].setText(configPath);
                }
                ApiServerManager apiServer = ApiServerManager.getInstance();
                if (apiServer != null) {
                    apiServer.restartApiServer();
                }
                downloadSession.reset();
                downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
                btn.setText(button1Text);
                cancelBtn.setText(button2Text);
                dialog.dismiss();
            }
        });

        Runnable sessionListener = () -> MuiModApi.postToUiThread(() -> {
            if (!showing[0]) return;
            ApiDownloadSession.Snapshot snapshot = downloadSession.snapshot();
            setPage.accept(snapshot.page());
            if (snapshot.targetDir() != null) {
                targetDir[0] = snapshot.targetDir();
                directoryTextInput.setText(snapshot.targetDir().toString());
            }
            if (snapshot.page() == ApiDownloadSession.Page.DOWNLOADING) {
                confirmButton.setText(button1CancelText);
                cancelBtn.setText(button2hideText);
                progressBar.setIndeterminate(snapshot.total() <= 0);
                if (snapshot.total() > 0) progressBar.setProgressFraction((float) snapshot.downloaded() / snapshot.total());
                progressText.setText(snapshot.total() > 0
                        ? formatBytes(snapshot.downloaded()) + " / " + formatBytes(snapshot.total())
                        : formatBytes(snapshot.downloaded()));
                downloadApiServerButton.setText(downloadingText);
            } else if (snapshot.page() == ApiDownloadSession.Page.DONE && snapshot.release() != null) {
                confirmButton.setText(button1YesText);
                cancelBtn.setText(button2NoText);
                doneDesc.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.done.description")
                        .replace("{path}", snapshot.release().tempFile().toString()));
                downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServerDone"));
            } else if (snapshot.page() == ApiDownloadSession.Page.IDLE) {
                confirmButton.setText(button1Text);
                cancelBtn.setText(button2Text);
                downloadApiServerButton.setText(I18n.get(MusicHud.MOD_ID + ".button.downloadApiServer"));
            }
        });
        Modal dialog = new Modal(context, title, content, confirmButton, cancelBtn);

        dialog.setOnDismissListener(() -> {
            showing[0] = false;
            presentation[0]++;
            downloadSession.removeListener(sessionListener);
            onDismiss.run();
        });

        java.util.function.Consumer<Boolean> open = autoStart -> {
            if (showing[0]) return;
            showing[0] = true;
            presentation[0]++;
            ApiDownloadSession.Snapshot snapshot = downloadSession.snapshot();
            if (snapshot.targetDir() != null) {
                targetDir[0] = snapshot.targetDir();
                directoryTextInput.setText(snapshot.targetDir().toString());
            }
            setPage.accept(snapshot.page());
            downloadSession.addListener(sessionListener);
            dialog.show();
            sessionListener.run();
            refreshReleaseInfo(releaseNameLabel, latestRelease, targetDir, existingVersionWarning, presentation, showing);
            // DONE has an installation/start action. Never invoke that from onboarding.
            if (autoStart && downloadSession.snapshot().page() == ApiDownloadSession.Page.IDLE)
                confirmButton.getOnClickListener().accept(confirmButton, dialog);
        };
        downloadApiServerButton.setOnClickListener(v -> open.accept(false));
        return new DownloadControl(downloadApiServerButton, open, () -> {
            showing[0] = false;
            presentation[0]++;
            downloadSession.removeListener(sessionListener);
            dialog.dismiss();
        });
    }

    private static void refreshReleaseInfo(TextView releaseLabel, ApiServerFetcher.ReleaseSummary[] latest, Path[] targetDir, TextView warning, long[] presentation, boolean[] showing) {
        long expectedPresentation = ++presentation[0];
        java.util.function.BooleanSupplier current = () -> showing[0] && presentation[0] == expectedPresentation;
        releaseLabel.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.fetching"));
        ApiBinaryUpdateService.getInstance().fetchLatestRelease().thenAccept(r -> {
            if (r != null) {
                MuiModApi.postToUiThread(() -> {
                    if (!current.getAsBoolean()) return;
                    latest[0] = r;
                    releaseLabel.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.label")
                            .replace("{tag}", r.tag()));
                    String oldVersion = ApiBinaryUpdateService.getInstance().findInstalledVersion(targetDir[0], r.tag());
                    if (oldVersion != null) {
                        warning.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.existingVersion")
                                .replace("{version}", oldVersion).replace("{tag}", r.tag()));
                        warning.setVisibility(VISIBLE);
                    } else {
                        warning.setVisibility(GONE);
                    }
                });
            } else {
                MuiModApi.postToUiThread(() -> { if (current.getAsBoolean()) releaseLabel.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.failed")); });
            }
        }).exceptionally(ex -> {
            MuiModApi.postToUiThread(() -> { if (current.getAsBoolean()) releaseLabel.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.release.failed")); });
            return null;
        });
    }

    private static void checkExistingVersion(Path targetDir, String tag, TextView warning) {
        if (tag == null) {
            warning.setVisibility(GONE);
            return;
        }
        String oldVersion = ApiBinaryUpdateService.getInstance().findInstalledVersion(targetDir, tag);
        if (oldVersion != null) {
            warning.setText(I18n.get(MusicHud.MOD_ID + ".modal.downloadApiServer.existingVersion")
                    .replace("{version}", oldVersion).replace("{tag}", tag));
            warning.setVisibility(VISIBLE);
        } else {
            warning.setVisibility(GONE);
        }
    }
}
