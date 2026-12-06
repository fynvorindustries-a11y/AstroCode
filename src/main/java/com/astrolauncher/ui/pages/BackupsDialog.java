package com.astrolauncher.ui.pages;

import com.astrolauncher.backup.BackupService;
import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.ui.DialogStyler;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lists world backups and lets the player back up now, verify, restore or delete. Nothing is ever overwritten without asking. */
final class BackupsDialog {

    private static final String TAG = "BackupsDialog";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm");

    private final LauncherSettings settings;
    private final BackupService svc;
    private final ExecutorService bg = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "backups-dialog");
        t.setDaemon(true);
        return t;
    });

    private final TableView<BackupService.Info> table = new TableView<>();
    private final Label status = new Label("");
    private final ProgressBar bar = new ProgressBar(0);
    private final Button backupNow = new Button("Back up all worlds now");
    private final Button verify = new Button("Verify");
    private final Button restore = new Button("Restore\u2026");
    private final Button delete = new Button("Delete");
    private final Button openFolder = new Button("Open folder");

    private BackupsDialog(LauncherSettings settings) {
        this.settings = settings;
        this.svc = new BackupService(DiagnosticsSupport.backupRoot(settings));
    }

    static void show(LauncherSettings settings) {
        new BackupsDialog(settings).open();
    }

    private void open() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("World backups");
        dialog.setHeaderText(null);

        TableColumn<BackupService.Info, String> world = new TableColumn<>("World");
        world.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().world()));
        world.setPrefWidth(220);
        TableColumn<BackupService.Info, String> when = new TableColumn<>("Backed up");
        when.setCellValueFactory(c -> new SimpleStringProperty(WHEN.format(LocalDateTime.ofInstant(c.getValue().created(), ZoneId.systemDefault()))));
        when.setPrefWidth(180);
        TableColumn<BackupService.Info, String> size = new TableColumn<>("Size");
        size.setCellValueFactory(c -> new SimpleStringProperty(human(c.getValue().sizeBytes())));
        size.setPrefWidth(90);
        table.getColumns().addAll(List.of(world, when, size));
        table.setPlaceholder(new Label("No backups yet."));
        table.setPrefHeight(280);
        table.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> refreshButtons());

        Label where = new Label("Stored in: " + svc.root());
        where.setStyle("-fx-text-fill: -av-text-dim; -fx-font-size: 11px;");
        where.setWrapText(true);
        status.setWrapText(true);
        status.setStyle("-fx-text-fill: -av-text;");
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(false);
        bar.setManaged(false);

        backupNow.setOnAction(e -> backupAll());
        verify.setOnAction(e -> verifySelected());
        restore.setOnAction(e -> restoreSelected());
        delete.setOnAction(e -> deleteSelected());
        openFolder.setOnAction(e -> openBackupFolder());

        HBox buttons = new HBox(8, backupNow, verify, restore, delete, openFolder);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox root = new VBox(10, table, buttons, bar, status, where);
        VBox.setVgrow(table, Priority.ALWAYS);
        root.setPadding(new Insets(4));
        root.setPrefWidth(620);
        dialog.getDialogPane().setContent(root);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(dialog);

        reload();
        dialog.showAndWait();
        bg.shutdown();
    }

    // ── actions ─────────────────────────────────────────────────────────────────

    private void backupAll() {
        Path saves = DiagnosticsSupport.savesDir(settings);
        if (saves == null || !Files.isDirectory(saves)) { say("There is no saves folder yet. Play a world first."); return; }
        busy(true, "Backing up\u2026");
        bg.execute(() -> {
            BackupService.BatchResult r = svc.backupAll(saves, Math.max(1, settings.backupKeepCount), false, 0,
                    (done, total, file) -> Platform.runLater(() -> bar.setProgress(total <= 0 ? -1 : (double) done / total)));
            Platform.runLater(() -> {
                busy(false, null);
                StringBuilder sb = new StringBuilder();
                sb.append(r.backedUp().size()).append(r.backedUp().size() == 1 ? " world backed up." : " worlds backed up.");
                if (!r.failed().isEmpty()) sb.append(" Failed: ").append(String.join(", ", r.failed().keySet())).append(" (").append(r.failed().values().iterator().next()).append(")");
                say(sb.toString());
                reload();
            });
        });
    }

    private void verifySelected() {
        BackupService.Info sel = table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        busy(true, "Checking " + sel.world() + "\u2026");
        bg.execute(() -> {
            BackupService.VerifyResult v = svc.verify(sel.file());
            Platform.runLater(() -> {
                busy(false, null);
                say(v.ok() ? "\u2713 This backup is intact." : "\u2717 This backup is damaged: " + String.join("; ", v.problems()));
            });
        });
    }

    private void restoreSelected() {
        BackupService.Info sel = table.getSelectionModel().getSelectedItem();
        Path saves = DiagnosticsSupport.savesDir(settings);
        if (sel == null || saves == null) return;

        String stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd").format(LocalDateTime.ofInstant(sel.created(), ZoneId.systemDefault()));
        TextInputDialog nameDlg = new TextInputDialog(sel.world() + " (restored " + stamp + ")");
        nameDlg.setTitle("Restore backup");
        nameDlg.setHeaderText("Restore \"" + sel.world() + "\" as a new world");
        nameDlg.setContentText("World name:");
        DialogStyler.style(nameDlg);
        Optional<String> name = nameDlg.showAndWait();
        if (name.isEmpty() || name.get().isBlank()) return;
        String target = name.get().strip();

        boolean exists = Files.exists(saves.resolve(target));
        boolean replace = false;
        if (exists) {
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION);
            ask.setTitle("World already exists");
            ask.setHeaderText("A world named \"" + target + "\" already exists.");
            ask.setContentText("Replace it with the backup? The current world is not deleted: it is renamed to \""
                    + target + "-before-restore-\u2026\" so you can still open it.");
            ButtonType yes = new ButtonType("Replace (keep the old one renamed)");
            ask.getButtonTypes().setAll(yes, ButtonType.CANCEL);
            DialogStyler.style(ask);
            if (ask.showAndWait().orElse(ButtonType.CANCEL) != yes) return;
            replace = true;
        }
        final boolean doReplace = replace;
        busy(true, "Restoring\u2026");
        bg.execute(() -> {
            try {
                Path restored = svc.restore(sel.file(), saves, target, doReplace);
                Platform.runLater(() -> { busy(false, null); say("Restored as \"" + restored.getFileName() + "\"."); });
            } catch (IOException ex) {
                AppLogger.get().warn(TAG, "Restore failed: " + ex.getMessage());
                Platform.runLater(() -> { busy(false, null); say("Restore failed, nothing was changed: " + ex.getMessage()); });
            }
        });
    }

    private void deleteSelected() {
        BackupService.Info sel = table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Delete this backup of \"" + sel.world() + "\"? This cannot be undone.", ButtonType.OK, ButtonType.CANCEL);
        ask.setHeaderText(null);
        DialogStyler.style(ask);
        if (ask.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        say(svc.delete(sel) ? "Backup deleted." : "Could not delete that backup.");
        reload();
    }

    private void openBackupFolder() {
        Path root = svc.root();
        bg.execute(() -> {
            try {
                Files.createDirectories(root);
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(root.toFile());
            } catch (IOException | RuntimeException ex) {
                AppLogger.get().warn(TAG, "Could not open " + root + ": " + ex.getMessage());
            }
        });
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    private void reload() {
        List<BackupService.Info> all = svc.listAll();
        table.setItems(FXCollections.observableArrayList(all));
        refreshButtons();
    }

    private void refreshButtons() {
        boolean sel = table.getSelectionModel().getSelectedItem() != null;
        verify.setDisable(!sel);
        restore.setDisable(!sel);
        delete.setDisable(!sel);
    }

    private void busy(boolean on, String message) {
        backupNow.setDisable(on);
        table.setDisable(on);
        verify.setDisable(on);
        restore.setDisable(on);
        delete.setDisable(on);
        bar.setVisible(on);
        bar.setManaged(on);
        bar.setProgress(-1);
        if (message != null) say(message);
        if (!on) refreshButtons();
        if (!on) table.setDisable(false);
    }

    private void say(String m) { status.setText(m); }

    private static String human(long b) {
        if (b < 1024 * 1024) return Math.max(1, b / 1024) + " KB";
        if (b < 1024L * 1024 * 1024) return (b / (1024 * 1024)) + " MB";
        return String.format(java.util.Locale.ROOT, "%.1f GB", b / 1024.0 / 1024 / 1024);
    }
}
