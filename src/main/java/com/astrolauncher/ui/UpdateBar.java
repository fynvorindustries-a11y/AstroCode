package com.astrolauncher.ui;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.ui.kit.AvButton;
import com.astrolauncher.ui.kit.StepProgress;
import com.astrolauncher.util.IconRegistry;
import com.astrolauncher.update.AppVersion;
import com.astrolauncher.update.UpdateInfo;
import com.astrolauncher.update.incremental.CancelToken;
import com.astrolauncher.update.incremental.HelperLauncher;
import com.astrolauncher.update.incremental.IncrementalUpdater;
import com.astrolauncher.util.PathResolver;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.scene.control.OverrunStyle;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The "update available" notice: one slim bar that floats over the bottom of the page (so it never
 * pushes content around) and slides/fades in. Dismissible; "Skip this version" remembers the tag.
 *
 * <p>The download / install flow is exactly the one MainWindow used to have inline (same
 * {@code UpdateDownloader.download} and {@code UpdateInstaller} calls, same skipped-version
 * handling); only the presentation changed. Progress uses the design system's {@link StepProgress}.
 */
public final class UpdateBar extends HBox {

    private static final String TAG = "UpdateBar";
    private static final double ENTER_OFFSET = 16;

    private final AppContext ctx;
    private final LauncherSettings settings;
    private final SettingsRepository settingsRepository;

    private final StackPane iconTile = new StackPane(IconRegistry.download());
    private final Label title = new Label();
    private final Label summary = new Label();
    private final Label status = new Label();
    private final StepProgress progress = new StepProgress();
    private final AvButton action = new AvButton("Download & install");
    private final AvButton cancel = new AvButton("Cancel");

    // Incremental ("only what changed") update state. Null/false = classic installer flow.
    private boolean incremental;
    private IncrementalUpdater updater;
    private IncrementalUpdater.Prepared prepared;
    private CancelToken activeToken;
    private int incrementalFailures;
    private long prepareGeneration;

    private UpdateInfo info;
    private boolean releaseOnly; // after a failed download the button falls back to "View release"
    private boolean hiding;
    private boolean restartWhenReady;   // true at launch: restart by itself once the files are downloaded
    private java.nio.file.Path stagedPlan; // set when the changed files are downloaded and waiting for a restart

    public UpdateBar(AppContext ctx, LauncherSettings settings, SettingsRepository settingsRepository) {
        this.ctx = ctx;
        this.settings = settings;
        this.settingsRepository = settingsRepository;

        getStyleClass().addAll("av-update-bar", "shadow-2", "gap-16");

        iconTile.getStyleClass().add("av-update-icon");
        iconTile.setMinSize(38, 38);
        iconTile.setPrefSize(38, 38);
        iconTile.setMaxSize(38, 38);
        Motion.breathe(iconTile, 1.0, 1.07, Duration.millis(1400));
        setAlignment(Pos.CENTER_LEFT);
        setMaxHeight(USE_PREF_SIZE);
        setPickOnBounds(false);
        setVisible(false);
        setOpacity(0);

        title.getStyleClass().add("av-update-title");
        summary.getStyleClass().add("av-update-summary");
        summary.setTextOverrun(OverrunStyle.ELLIPSIS);
        summary.managedProperty().bind(summary.visibleProperty());
        VBox text = new VBox(2, title, summary);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMinWidth(0);

        status.getStyleClass().add("av-update-status");
        status.managedProperty().bind(status.visibleProperty());
        status.setVisible(false);

        progress.setMinWidth(220);
        progress.setPrefWidth(220);
        progress.setMaxWidth(220);
        progress.managedProperty().bind(progress.visibleProperty());
        progress.setVisible(false);

        action.setOnAction(e -> onAction());
        cancel.managedProperty().bind(cancel.visibleProperty());
        cancel.setVisible(false);
        cancel.setOnAction(e -> {
            CancelToken t = activeToken;
            if (t != null) t.cancel();
        });

        Hyperlink skip = new Hyperlink("Skip this version");
        skip.getStyleClass().add("av-update-skip");
        skip.setOnAction(e -> {
            if (info != null) {
                settings.skippedUpdateVersion = info.tagName;
                settingsRepository.save(settings);
            }
            hide();
        });

        Button dismiss = new Button("\u2715");
        dismiss.getStyleClass().add("av-icon-btn");
        dismiss.setAccessibleText("Dismiss");
        dismiss.setOnAction(e -> hide());

        getChildren().addAll(iconTile, text, progress, status, cancel, action, skip, dismiss);

        // Fully faded out -> take it out of hit-testing and rendering.
        opacityProperty().addListener((o, was, now) -> {
            if (hiding && now.doubleValue() <= 0.01) setVisible(false);
        });
    }

    /** Safe to call repeatedly; ignores a version the player already chose to skip. */
    public void show(UpdateInfo i) { show(i, false); }

    /**
     * @param restartWhenReady true when called at launch: after the changed files are downloaded the
     *                         launcher restarts into the new version by itself.
     */
    public void show(UpdateInfo i, boolean restartWhenReady) {
        if (i == null) return;
        if (i.tagName != null && i.tagName.equals(settings.skippedUpdateVersion)) return;
        // The launcher re-checks every few minutes: the release we are already handling (downloading, ready, or
        // dismissed) must not be reset by the next check.
        if (info != null && i.tagName != null && i.tagName.equals(info.tagName)) return;
        this.restartWhenReady = restartWhenReady;
        stagedPlan = null;
        info = i;
        // SECURITY: the only thing this launcher will download-and-run on its own is a release whose manifest
        // signature verifies (the incremental path below). Everything else, including a release that has an
        // installer but no signed manifest, is "View release": the player opens it in the browser. An
        // unsigned installer must never be executed automatically.
        releaseOnly = true;
        hiding = false;

        title.setText(i.displayName + " is out");
        iconTile.getChildren().setAll(IconRegistry.download());
        String s = i.shortSummary();
        summary.setText("You're on v" + AppVersion.CURRENT + (s == null || s.isBlank() ? "" : "  \u2022  " + s));
        summary.setVisible(true);
        status.setVisible(false);
        progress.setVisible(false);
        action.setText(releaseOnly ? "View release" : "Download & install");
        action.setDisable(false);
        cancel.setVisible(false);
        incremental = false;
        prepared = null;
        incrementalFailures = 0;
        if (i.hasIncrementalManifest() && IncrementalUpdater.isAvailableHere()) {
            beginIncrementalCheck(i);
        }

        setVisible(true);
        setOpacity(0);
        setTranslateY(ENTER_OFFSET);
        Motion.animate(opacityProperty(), 1.0, Motion.PANEL);
        Motion.animate(translateYProperty(), 0.0, Motion.PANEL);
    }

    public void hide() {
        hiding = true;
        Motion.animate(translateYProperty(), ENTER_OFFSET, Motion.PANEL);
        Motion.animate(opacityProperty(), 0.0, Motion.PANEL);
    }

    // ───────────────────────────────────────────────────────────── download / install

    private void onAction() {
        if (info == null) return;
        final UpdateInfo i = info;
        if (releaseOnly) {
            openInBrowser(i.htmlUrl);
            return;
        }
        if (stagedPlan != null) {
            applyStaged();
            return;
        }
        if (incremental && prepared != null) {
            startIncrementalInstall(i, true);
            return;
        }
        // Not signed-and-verified: never download or run anything on the player's behalf.
        openInBrowser(i.htmlUrl);
    }

    // ───────────────────────────────────────────────────────── incremental (changed files only)

    /** Background: fetch + verify the signed manifest and work out how little needs downloading. */
    private void beginIncrementalCheck(UpdateInfo i) {
        final long generation = ++prepareGeneration;
        action.setText("Checking\u2026");
        action.setDisable(true);
        new Thread(() -> {
            try (CancelToken token = new CancelToken()) {
                IncrementalUpdater u = new IncrementalUpdater(IncrementalUpdater.detectInstallDir(), URI.create(i.manifestUrl));
                IncrementalUpdater.Prepared p = u.prepare(URI.create(i.manifestUrl), URI.create(i.manifestSigUrl),
                        i.tagName, token, null);
                Platform.runLater(() -> {
                    if (generation != prepareGeneration || info != i) return;
                    if (p.upToDate) { fallToInstaller("Nothing to download"); return; }
                    updater = u;
                    prepared = p;
                    incremental = true;
                    releaseOnly = false; // signature + hashes verified: the in-app install is now allowed
                    String size = IncrementalUpdater.formatBytes(p.downloadBytes);
                    String base = i.shortSummary();
                    summary.setText("You're on v" + AppVersion.CURRENT
                            + (base == null || base.isBlank() ? "" : "  \u2022  " + base)
                            + "  \u2022  Update size: about " + size);
                    summary.setVisible(true);
                    action.setText("Update now (" + size + ")");
                    action.setDisable(false);
                    if (settings.autoInstallUpdates) {
                        // Already tried to restart into this exact release and we are still on the old one
                        // (it failed its health check and rolled back): never loop, wait for the player.
                        boolean alreadyTried = i.tagName != null && i.tagName.equals(settings.autoUpdateAttemptTag);
                        startIncrementalInstall(i, restartWhenReady && !alreadyTried);
                    }
                });
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Signed update unavailable, offering the release page only: " + e.getMessage());
                Platform.runLater(() -> { if (generation == prepareGeneration && info == i) fallToInstaller(null); });
            }
        }, "update-prepare").start();
    }

    /**
     * Signed update unavailable (including: signature verification FAILED). Never fall back to running an
     * unauthenticated installer: a tampered release would otherwise defeat the signature check just by
     * failing it. The player is sent to the release page instead.
     */
    private void fallToInstaller(String note) {
        incremental = false;
        prepared = null;
        releaseOnly = true;
        action.setText("View release");
        action.setDisable(false);
        if (note != null) say(note);
    }

    private void startIncrementalInstall(UpdateInfo i, boolean restartAfterDownload) {
        final IncrementalUpdater u = updater;
        final IncrementalUpdater.Prepared p = prepared;
        final CancelToken token = new CancelToken();
        activeToken = token;
        action.setDisable(true);
        status.setVisible(false);
        cancel.setVisible(true);
        progress.setStep("Downloading\u2026").setProgress(0);
        progress.setVisible(true);

        new Thread(() -> {
            try {
                java.nio.file.Path plan = u.stage(p, token, new IncrementalUpdater.Listener() {
                    @Override public void onState(IncrementalUpdater.State s, String message) {
                        Platform.runLater(() -> {
                            progress.setStep(stateLabel(s, message));
                            // Past this point the files are being swapped in by the helper: no more cancelling.
                            if (s == IncrementalUpdater.State.INSTALLING) cancel.setVisible(false);
                            if (s == IncrementalUpdater.State.VERIFYING) progress.setIndeterminate(true);
                        });
                    }
                    @Override public void onProgress(long done, long total) {
                        Platform.runLater(() -> {
                            double p = Math.min(1.0, done / (double) Math.max(1, total));
                            progress.setProgress(p);
                            status.setText(Math.round(p * 100) + "%");
                            status.setVisible(true);
                        });
                    }
                });
                if (!restartAfterDownload) {
                    // Downloaded and verified. Don't pull the launcher out from under a running game:
                    // wait for the player to press "Restart now".
                    Platform.runLater(() -> {
                        cancel.setVisible(false);
                        progress.setVisible(false);
                        status.setVisible(false);
                        stagedPlan = plan;
                        iconTile.getChildren().setAll(IconRegistry.restart());
                        summary.setText("Downloaded and verified \u2014 restart to update to " + i.displayName + lastUpdateFailureNote());
                        summary.setVisible(true);
                        action.setText("Restart now");
                        action.setDisable(false);
                    });
                    return;
                }
                Platform.runLater(() -> {
                    cancel.setVisible(false);
                    status.setVisible(false);
                    progress.setStep("Restarting\u2026").setIndeterminate(true);
                });
                if (i.tagName != null) {
                    settings.autoUpdateAttemptTag = i.tagName;
                    try { settingsRepository.save(settings); } catch (Exception ignored) { }
                }
                HelperLauncher.start(plan, PathResolver.launcherDataDir());
                Platform.runLater(com.astrolauncher.update.UpdateInstaller::exitForUpdate);
            } catch (CancelToken.CancelledException ce) {
                Platform.runLater(() -> {
                    progress.setVisible(false);
                    cancel.setVisible(false);
                    say("Update cancelled \u2014 nothing was changed");
                    action.setDisable(false);
                });
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Incremental update failed: " + e.getMessage());
                Platform.runLater(() -> {
                    progress.setVisible(false);
                    cancel.setVisible(false);
                    incrementalFailures++;
                    say(e.getMessage() != null ? e.getMessage() : "Update failed");
                    if (incrementalFailures >= 2) {
                        fallToInstaller(null);           // keep working: offer the classic installer download
                        action.setText("View release");
                    } else {
                        action.setText("Retry");          // resumable: already-downloaded files are kept
                        action.setDisable(false);
                    }
                });
            } finally {
                token.close();
                activeToken = null;
            }
        }, "update-incremental").start();
    }

    /** "Restart now": the changed files are already downloaded and verified; hand over to the helper. */
    /** Why the previous helper attempt failed (from updater/last-update.json), or "" when it succeeded/never ran. */
    private String lastUpdateFailureNote() {
        try {
            java.nio.file.Path f = PathResolver.launcherDataDir().resolve("updater").resolve("last-update.json");
            if (!java.nio.file.Files.isRegularFile(f)) return "";
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(f)).getAsJsonObject();
            String status = o.has("status") && !o.get("status").isJsonNull() ? o.get("status").getAsString() : "";
            if (status.isEmpty() || status.equals("updated")) return "";
            String err = o.has("error") && !o.get("error").isJsonNull() ? o.get("error").getAsString() : "";
            if (err.length() > 110) err = err.substring(0, 110) + "\u2026";
            return "  \u2022  Last attempt failed (" + status + (err.isBlank() ? "" : ": " + err) + ") \u2014 Restart now tries again.";
        } catch (Exception e) {
            return "";
        }
    }

    private void applyStaged() {
        final java.nio.file.Path plan = stagedPlan;
        if (plan == null) return;
        AppLogger.get().info(TAG, "Restart now clicked for the staged update (plan: " + plan + ")");
        if (!Files.isRegularFile(plan)) {
            say("The staged update is missing \u2014 please run the update again.");
            action.setDisable(false);
            return;
        }
        action.setDisable(true);
        progress.setStep("Restarting\u2026").setIndeterminate(true);
        progress.setVisible(true);
        new Thread(() -> {
            try {
                HelperLauncher.start(plan, PathResolver.launcherDataDir());
                Platform.runLater(com.astrolauncher.update.UpdateInstaller::exitForUpdate);
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Could not start the update helper: " + e.getMessage());
                Platform.runLater(() -> {
                    progress.setVisible(false);
                    say("Could not restart for the update: " + (e.getMessage() == null ? "unknown error" : e.getMessage()));
                    action.setDisable(false);
                });
            }
        }, "update-apply").start();
    }

    private static String stateLabel(IncrementalUpdater.State s, String message) {
        return switch (s) {
            case CHECKING -> "Checking\u2026";
            case UPDATE_AVAILABLE -> "Update available";
            case DOWNLOADING -> "Downloading\u2026";
            case VERIFYING -> "Verifying\u2026";
            case INSTALLING -> "Preparing install\u2026";
            case RESTARTING -> "Restarting\u2026";
            case COMPLETE -> "Done";
        };
    }

    private void say(String message) {
        status.setText(message);
        status.setVisible(true);
    }

    private void openInBrowser(String url) {
        if (url == null || url.isBlank()) return;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not open browser for " + url + ": " + e.getMessage());
        }
    }

    private void openInFileManager(Path path) {
        try {
            java.io.File target = (Files.isDirectory(path) ? path : path.getParent()).toFile();
            if (target != null && target.exists() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(target);
            }
        } catch (Exception ignored) {
        }
    }
}
