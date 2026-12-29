package com.astrolauncher.ui.pages;

import com.astrolauncher.instances.InstanceManager;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.Account;
import com.astrolauncher.model.LaunchProfile;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.model.manifest.VersionManifest;
import com.astrolauncher.repository.InstanceRepository;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.NavPage;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Instance Manager: every game setup (version + own mods/saves/config folder + launch settings)
 * as a first-class, manageable unit. Create, edit, duplicate, import existing modpack folders,
 * open the folder, and launch — each instance runs in its own isolated folder under
 * {@code <minecraft>/instances/<slug>}, so mods and worlds never bleed between setups.
 * Launching reuses the exact same pipeline as the Play page (manifest install for vanilla,
 * local loader versions over the local path), so behaviour (accounts, capes, downloads)
 * is identical; this page only owns the instance list and per-instance settings.
 */
public final class InstancesPage {

    private static final String TAG = "InstancesPage";
    private static final DateTimeFormatter DAY_FMT =
            DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault());

    private final AppContext appContext;
    private final Consumer<NavPage> navigator;
    private final InstanceRepository repository = new InstanceRepository();
    private final List<LauncherInstance> instances = new ArrayList<>();
    private final VBox content = new VBox(14);
    private final Label statusLabel = new Label();

    public InstancesPage(AppContext appContext, Consumer<NavPage> navigator) {
        this.appContext = appContext;
        this.navigator = navigator;
        instances.addAll(repository.load());
    }

    public VBox build() {
        VBox root = new VBox(18);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(28));

        Label title = new Label("Instances");
        title.getStyleClass().add("section-header");
        Label sub = new Label("Each instance is its own isolated setup — version, mods, saves and settings. "
                + "Nothing leaks between them.");
        sub.getStyleClass().add("play-card-hint");
        sub.setWrapText(true);
        VBox titles = new VBox(4, title, sub);

        Button newBtn = new Button("New instance");
        newBtn.getStyleClass().add("button");
        newBtn.setOnAction(e -> showInstanceDialog(null));

        Button importBtn = new Button("Import folders");
        importBtn.getStyleClass().add("secondary-button");
        importBtn.setOnAction(e -> importFolders());

        HBox header = new HBox(12, titles, spring(), importBtn, newBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        statusLabel.getStyleClass().add("play-card-hint");
        statusLabel.setWrapText(true);

        root.getChildren().addAll(header, statusLabel, content);
        render();
        return root;
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        content.getChildren().clear();
        if (mcDir() == null) {
            Label note = new Label("Set a Minecraft directory in Settings first — instances live inside it.");
            note.getStyleClass().add("play-card-hint");
            HBox row = new HBox(10, note, spring());
            if (navigator != null) {
                Button open = new Button("Open Settings");
                open.getStyleClass().add("secondary-button");
                open.setOnAction(e -> navigator.accept(NavPage.SETTINGS));
                row.getChildren().add(open);
            }
            content.getChildren().add(row);
            return;
        }
        if (instances.isEmpty()) {
            Label empty = new Label("No instances yet. Create one, or press \u201cImport folders\u201d "
                    + "to adopt modpack folders already on disk.");
            empty.getStyleClass().add("play-card-hint");
            empty.setWrapText(true);
            content.getChildren().add(empty);
            return;
        }
        List<LauncherInstance> sorted = new ArrayList<>(instances);
        sorted.sort(Comparator.comparingLong((LauncherInstance i) -> i.lastPlayedAtMs).reversed()
                .thenComparing(i -> i.name == null ? "" : i.name.toLowerCase(Locale.ROOT)));
        for (LauncherInstance inst : sorted) {
            content.getChildren().add(instanceCard(inst));
        }
    }

    private HBox instanceCard(LauncherInstance inst) {
        Label name = new Label(inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name);
        name.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");

        StringBuilder meta = new StringBuilder();
        meta.append(inst.versionId == null || inst.versionId.isBlank() ? "no version set" : inst.versionId);
        int mods = 0;
        try {
            mods = InstanceManager.modCount(inst);
        } catch (Throwable ignored) {
            // folder may not exist yet for a hand-edited entry; count is cosmetic
        }
        meta.append("  \u2022  ").append(mods).append(mods == 1 ? " mod" : " mods");
        if (inst.playtimeSeconds > 0) {
            meta.append("  \u2022  ").append(formatPlaytime(inst.playtimeSeconds));
        }
        meta.append("  \u2022  ").append(inst.lastPlayedAtMs > 0
                ? "last played " + DAY_FMT.format(Instant.ofEpochMilli(inst.lastPlayedAtMs))
                : "never played");
        if (inst.imported) {
            meta.append("  \u2022  imported folder");
        }
        Label metaLabel = new Label(meta.toString());
        metaLabel.getStyleClass().add("play-card-hint");

        VBox texts = new VBox(3, name, metaLabel);
        texts.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(texts, Priority.ALWAYS);
        texts.setMinWidth(1);

        Button playBtn = new Button("Play");
        playBtn.getStyleClass().add("button");
        playBtn.setOnAction(e -> play(inst, playBtn));

        Button editBtn = smallButton("Edit");
        editBtn.setOnAction(e -> showInstanceDialog(inst));

        Button dupBtn = smallButton("Duplicate");
        dupBtn.setOnAction(e -> duplicate(inst));

        Button folderBtn = smallButton("Folder");
        folderBtn.setOnAction(e -> openFolder(inst));

        Button delBtn = smallButton("Delete");
        delBtn.setStyle("-fx-padding: 7 12 7 12; -fx-font-size: 12.5px; -fx-text-fill: #e05a50;");
        delBtn.setOnAction(e -> delete(inst));

        HBox actions = new HBox(8, playBtn, editBtn, dupBtn, folderBtn, delBtn);
        actions.setAlignment(Pos.CENTER_RIGHT);

        HBox card = new HBox(14, texts, actions);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().addAll("settings-section", "settings-panel");
        card.setPadding(new Insets(14, 16, 14, 16));
        card.setMinWidth(1);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    // ------------------------------------------------------------------ actions

    private void play(LauncherInstance inst, Button btn) {
        String mcDir = mcDir();
        if (mcDir == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        if (inst.versionId == null || inst.versionId.isBlank()) {
            setStatus("Pick a version for \u201c" + inst.name + "\u201d first (Edit).");
            return;
        }
        Account account = resolveAccount(inst);
        if (account == null) {
            setStatus("Add or sign in to a Minecraft account first (Accounts page).");
            return;
        }
        try {
            InstanceManager.ensureFolder(inst);
        } catch (IOException e) {
            setStatus("Could not prepare the instance folder: " + e.getMessage());
            return;
        }

        LaunchProfile profile = toProfile(inst);
        btn.setDisable(true);
        setStatus("Launching " + inst.name + " (" + inst.versionId + ")\u2026");
        long startedAt = System.currentTimeMillis();

        java.util.concurrent.CompletableFuture<Process> future;
        Path localJson = Path.of(mcDir, "versions", inst.versionId, inst.versionId + ".json");
        if (Files.isRegularFile(localJson)) {
            // Installed loader version (Fabric/Forge/NeoForge/OptiFine) — launch from disk.
            future = appContext.launchService.installAndLaunchLocal(
                    inst.versionId, appContext.settings, profile, account, appContext.microsoftAuthService,
                    task -> {}, line -> {}, this::setStatus);
        } else {
            future = appContext.launchService.getManifestService().fetchManifest(true)
                    .thenCompose(manifest -> {
                        VersionManifest.VersionEntry entry = manifest.versions.stream()
                                .filter(v -> v.id.equals(inst.versionId)).findFirst()
                                .orElseThrow(() -> new RuntimeException(
                                        "Version " + inst.versionId + " not found in the Mojang manifest "
                                                + "and not installed locally."));
                        return appContext.launchService.installAndLaunch(
                                entry, appContext.settings, profile, account, appContext.microsoftAuthService,
                                task -> {}, line -> {}, this::setStatus);
                    });
        }

        future.whenComplete((proc, ex) -> Platform.runLater(() -> {
            btn.setDisable(false);
            if (ex != null || proc == null) {
                setStatus("Launch failed for " + inst.name + ": " + rootMessage(ex));
                AppLogger.get().error(TAG, "Instance launch failed", ex);
                return;
            }
            inst.lastPlayedAtMs = System.currentTimeMillis();
            save();
            setStatus(inst.name + " is running.");
            proc.onExit().thenAccept(p -> {
                long secs = Math.max(0, (System.currentTimeMillis() - startedAt) / 1000);
                inst.playtimeSeconds += secs;
                save();
                Platform.runLater(this::render);
            });
            render();
        }));
    }

    private void duplicate(LauncherInstance inst) {
        setStatus("Duplicating " + inst.name + "\u2026 (big packs take a moment)");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                LauncherInstance copy = InstanceManager.duplicate(appContext.settings, inst, instances);
                Platform.runLater(() -> {
                    instances.add(copy);
                    save();
                    setStatus("Created \u201c" + copy.name + "\u201d.");
                    render();
                });
            } catch (IOException e) {
                Platform.runLater(() -> setStatus("Duplicate failed: " + e.getMessage()));
                AppLogger.get().error(TAG, "Duplicate failed", e);
            }
        });
    }

    private void delete(LauncherInstance inst) {
        CheckBox alsoFolder = new CheckBox("Also delete the instance folder (mods, saves, configs)");
        Label body = new Label("Remove \u201c" + inst.name + "\u201d from the launcher?\n\n"
                + "By default only the entry is removed and the folder is kept on disk, so nothing is lost.");
        body.setWrapText(true);
        VBox box = new VBox(12, body, alsoFolder);

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Delete instance");
        alert.setHeaderText(null);
        alert.getDialogPane().setContent(box);
        alert.getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
        if (alert.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        instances.remove(inst);
        save();
        setStatus("Removed \u201c" + inst.name + "\u201d.");
        if (alsoFolder.isSelected()) {
            Path dir = Path.of(inst.gameDirectory);
            appContext.launchService.getBackgroundExecutor().execute(() -> {
                try {
                    InstanceManager.deleteTree(dir);
                } catch (IOException e) {
                    AppLogger.get().warn(TAG, "Folder delete failed for " + dir + ": " + e.getMessage());
                }
            });
            setStatus("Removed \u201c" + inst.name + "\u201d and deleted its folder.");
        }
        render();
    }

    private void openFolder(LauncherInstance inst) {
        try {
            InstanceManager.ensureFolder(inst);
            File dir = new File(inst.gameDirectory);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir);
            } else {
                setStatus("Folder: " + inst.gameDirectory);
            }
        } catch (Exception e) {
            setStatus("Could not open the folder: " + e.getMessage());
        }
    }

    private void importFolders() {
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                List<LauncherInstance> found = InstanceManager.discoverUnregistered(
                        appContext.settings, instances, appContext.settings.defaultVersionId);
                Platform.runLater(() -> {
                    if (found.isEmpty()) {
                        setStatus("No unregistered instance folders found under instances/.");
                        return;
                    }
                    instances.addAll(found);
                    save();
                    setStatus("Imported " + found.size() + " instance folder(s). "
                            + "Use Edit to set the right version on each.");
                    render();
                });
            } catch (IOException e) {
                Platform.runLater(() -> setStatus("Import failed: " + e.getMessage()));
                AppLogger.get().error(TAG, "Import folders failed", e);
            }
        });
    }

    // ------------------------------------------------------------------ create / edit dialog

    private void showInstanceDialog(LauncherInstance editing) {
        boolean isNew = editing == null;

        // Premium dark styling, inline (the dialog window does not inherit the page's scene CSS
        // reliably, and the old default light fields looked broken against the dark launcher).
        final String fieldStyle = "-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-padding: 8 11 8 11; -fx-font-size: 13px;";
        final String comboStyle = "-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-font-size: 13px;";
        final String labelStyle = "-fx-text-fill: #b3a6e0; -fx-font-size: 12px; -fx-font-weight: bold;";

        Label dialogError = new Label();
        dialogError.setStyle("-fx-text-fill: #ff8a7a; -fx-font-size: 12.5px;");
        dialogError.setWrapText(true);
        dialogError.setVisible(false);
        dialogError.setManaged(false);
        java.util.function.Consumer<String> showError = msg -> {
            dialogError.setText(msg);
            dialogError.setVisible(true);
            dialogError.setManaged(true);
        };

        TextField nameField = new TextField(isNew ? "" : editing.name);
        nameField.setPromptText("e.g. Fabulously Optimized, Survival SMP\u2026");
        nameField.setStyle(fieldStyle);

        ComboBox<String> versionBox = new ComboBox<>();
        versionBox.setEditable(true);
        versionBox.getItems().addAll(versionSuggestions());
        versionBox.setPromptText("1.21.4 or an installed loader version");
        versionBox.setValue(isNew ? appContext.settings.defaultVersionId
                : (editing.versionId != null ? editing.versionId : ""));
        versionBox.setMaxWidth(Double.MAX_VALUE);
        versionBox.setStyle(comboStyle);

        TextField ramField = new TextField();
        ramField.setPromptText("Blank = use Settings");
        ramField.setStyle(fieldStyle);
        if (!isNew && editing.ramMbOverride != null) ramField.setText(String.valueOf(editing.ramMbOverride));

        TextField jvmField = new TextField();
        jvmField.setPromptText("e.g. -XX:+UseG1GC");
        jvmField.setStyle(fieldStyle);
        jvmField.setText(isNew ? "" : (editing.jvmArgsExtra == null ? "" : editing.jvmArgsExtra));

        TextField widthField = new TextField(isNew ? "1280" : String.valueOf(editing.windowWidth));
        TextField heightField = new TextField(isNew ? "720" : String.valueOf(editing.windowHeight));
        widthField.setPrefWidth(86);
        heightField.setPrefWidth(86);
        widthField.setStyle(fieldStyle);
        heightField.setStyle(fieldStyle);
        CheckBox fullscreenBox = new CheckBox("Fullscreen");
        fullscreenBox.setStyle("-fx-text-fill: #cfc6f5; -fx-font-size: 13px;");
        fullscreenBox.setSelected(!isNew && editing.fullscreen);

        TextField serverField = new TextField();
        serverField.setPromptText("Blank = don't auto-join a server");
        serverField.setStyle(fieldStyle);
        serverField.setText(isNew ? "" : (editing.serverAddressAutoJoin == null ? "" : editing.serverAddressAutoJoin));

        // Account picker: null-id sentinel first, then every saved account by username.
        List<Account> accounts = appContext.accountRepository.load();
        ComboBox<String> accountBox = new ComboBox<>();
        accountBox.getItems().add("Active account (Settings)");
        for (Account a : accounts) {
            accountBox.getItems().add(a.username != null ? a.username : "(unnamed account)");
        }
        accountBox.setValue("Active account (Settings)");
        accountBox.setStyle(comboStyle);
        accountBox.setMaxWidth(Double.MAX_VALUE);
        if (!isNew && editing.accountId != null) {
            for (int i = 0; i < accounts.size(); i++) {
                if (editing.accountId.equals(accounts.get(i).id)) {
                    accountBox.setValue(accountBox.getItems().get(i + 1));
                    break;
                }
            }
        }

        Label hint = new Label(isNew
                ? "A fresh folder is created under your Minecraft folder's instances/ with mods, saves and config subfolders."
                : "Changes apply the next time you launch this instance.");
        hint.setStyle("-fx-text-fill: #8f84bd; -fx-font-size: 12px;");
        hint.setWrapText(true);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(11);
        grid.add(styledLabel("Name", labelStyle), 0, 0); grid.add(nameField, 1, 0);
        grid.add(styledLabel("Version", labelStyle), 0, 1); grid.add(versionBox, 1, 1);
        grid.add(styledLabel("RAM (MB)", labelStyle), 0, 2); grid.add(ramField, 1, 2);
        grid.add(styledLabel("Extra JVM args", labelStyle), 0, 3); grid.add(jvmField, 1, 3);
        grid.add(styledLabel("Window", labelStyle), 0, 4);
        Label times = styledLabel("\u00d7", labelStyle);
        HBox winRow = new HBox(8, widthField, times, heightField, fullscreenBox, spring());
        winRow.setAlignment(Pos.CENTER_LEFT);
        grid.add(winRow, 1, 4);
        grid.add(styledLabel("Auto-join server", labelStyle), 0, 5); grid.add(serverField, 1, 5);
        grid.add(styledLabel("Account", labelStyle), 0, 6); grid.add(accountBox, 1, 6);

        Label titleLabel = new Label(isNew ? "New instance" : "Edit instance");
        titleLabel.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label subtitle = new Label(isNew
                ? "Its own version, mods, saves and settings — nothing shared with your other setups."
                : "Changes apply the next time you launch this instance.");
        subtitle.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        subtitle.setWrapText(true);
        VBox titleBox = new VBox(3, titleLabel, subtitle);
        HBox.setHgrow(titleBox, Priority.ALWAYS);
        titleBox.setMinWidth(1);

        Button closeBtn = new Button("\u2715");
        closeBtn.setAccessibleText("Close");
        closeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #9d92cf;"
                + " -fx-font-size: 15px; -fx-padding: 4 9 4 9; -fx-cursor: hand;");
        HBox headerRow = new HBox(10, titleBox, closeBtn);
        headerRow.setAlignment(Pos.TOP_LEFT);

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setStyle("-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 9; -fx-background-radius: 9; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 13px; -fx-padding: 9 18 9 18; -fx-cursor: hand;");
        Button saveBtn = new Button(isNew ? "Create instance" : "Save changes");
        saveBtn.setStyle("-fx-background-color: linear-gradient(to right, #7c5cff, #b44dff);"
                + " -fx-background-radius: 9; -fx-text-fill: white; -fx-font-weight: bold;"
                + " -fx-font-size: 13px; -fx-padding: 9 20 9 20; -fx-cursor: hand;");
        HBox footer = new HBox(10, spring(), cancelBtn, saveBtn);

        VBox contentBox = new VBox(15, headerRow, grid, hint, dialogError, footer);
        contentBox.setPadding(new Insets(20, 22, 20, 22));

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(isNew ? "New instance" : "Edit instance");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(contentBox);
        dialog.getDialogPane().setMinWidth(560);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        // Close reliably three ways: the \u2715 button, Cancel, Esc — plus the window's own X.
        closeBtn.setOnAction(e -> dialog.close());
        cancelBtn.setOnAction(e -> dialog.close());
        dialog.setOnShown(e -> {
            if (dialog.getDialogPane().getScene() != null) {
                dialog.getDialogPane().getScene().addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
                    if (ev.getCode() == KeyCode.ESCAPE) {
                        dialog.close();
                        ev.consume();
                    }
                });
            }
            nameField.requestFocus();
        });

        saveBtn.setOnAction(e -> {
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            String version = versionBox.getValue() == null ? "" : versionBox.getValue().trim();
            if (name.isEmpty()) {
                showError.accept("Give the instance a name first.");
                return;
            }
            if (version.isEmpty()) {
                showError.accept("Pick or type a Minecraft version for this instance.");
                return;
            }
            Integer ram = null;
            String ramText = ramField.getText() == null ? "" : ramField.getText().trim();
            if (!ramText.isEmpty()) {
                try {
                    ram = Integer.parseInt(ramText);
                    if (ram < 128) throw new NumberFormatException();
                } catch (NumberFormatException ex) {
                    showError.accept("RAM must be a number of MB (128 or more), or blank to use Settings.");
                    return;
                }
            }
            String chosenAccountId = null;
            int accIdx = accountBox.getSelectionModel().getSelectedIndex();
            if (accIdx > 0 && accIdx - 1 < accounts.size()) {
                chosenAccountId = accounts.get(accIdx - 1).id;
            }

            if (isNew) {
                if (mcDir() == null) {
                    showError.accept("Set a Minecraft directory in Settings first, then try again.");
                    return;
                }
                try {
                    LauncherInstance created = InstanceManager.create(appContext.settings, name, version, instances);
                    applyDialogFields(created, name, version, ram, jvmField, widthField, heightField,
                            fullscreenBox, serverField, chosenAccountId);
                    instances.add(created);
                    save();
                    setStatus("Created instance \u201c" + created.name + "\u201d.");
                } catch (IOException ex) {
                    showError.accept("Could not create the instance folder: " + ex.getMessage());
                    AppLogger.get().error(TAG, "Create instance failed", ex);
                    return;
                }
            } else {
                editing.name = name;
                applyDialogFields(editing, name, version, ram, jvmField, widthField, heightField,
                        fullscreenBox, serverField, chosenAccountId);
                save();
                setStatus("Saved \u201c" + editing.name + "\u201d.");
            }
            dialog.close();
            render();
        });
        dialog.showAndWait();
    }

    private static Label styledLabel(String text, String style) {
        Label l = new Label(text);
        l.setStyle(style);
        return l;
    }

    private void applyDialogFields(LauncherInstance inst, String name, String version, Integer ram,
                                   TextField jvmField, TextField widthField, TextField heightField,
                                   CheckBox fullscreenBox, TextField serverField, String accountId) {
        inst.name = name;
        inst.versionId = version;
        inst.ramMbOverride = ram;
        inst.jvmArgsExtra = jvmField.getText() == null ? "" : jvmField.getText().trim();
        inst.windowWidth = parsePositive(widthField.getText(), inst.windowWidth);
        inst.windowHeight = parsePositive(heightField.getText(), inst.windowHeight);
        inst.fullscreen = fullscreenBox.isSelected();
        String server = serverField.getText() == null ? "" : serverField.getText().trim();
        inst.serverAddressAutoJoin = server.isEmpty() ? null : server;
        inst.accountId = accountId;
    }

    // ------------------------------------------------------------------ helpers

    private LaunchProfile toProfile(LauncherInstance inst) {
        LaunchProfile p = new LaunchProfile();
        p.id = "instance-" + inst.id;
        p.name = inst.name;
        p.versionId = inst.versionId;
        p.gameDirectoryOverride = inst.gameDirectory;
        p.minRamMbOverride = inst.ramMbOverride;
        p.jvmArgsExtra = inst.jvmArgsExtra == null ? "" : inst.jvmArgsExtra;
        p.windowWidth = inst.windowWidth > 0 ? inst.windowWidth : 1280;
        p.windowHeight = inst.windowHeight > 0 ? inst.windowHeight : 720;
        p.fullscreen = inst.fullscreen;
        p.serverAddressAutoJoin = inst.serverAddressAutoJoin;
        p.accountId = inst.accountId;
        return p;
    }

    private Account resolveAccount(LauncherInstance inst) {
        String wanted = inst.accountId != null ? inst.accountId : appContext.settings.activeAccountId;
        if (wanted == null) return null;
        return appContext.accountRepository.load().stream()
                .filter(a -> wanted.equals(a.id)).findFirst().orElse(null);
    }

    /** Version id suggestions: the current default first, then every locally installed version. */
    private List<String> versionSuggestions() {
        List<String> out = new ArrayList<>();
        if (appContext.settings.defaultVersionId != null && !appContext.settings.defaultVersionId.isBlank()) {
            out.add(appContext.settings.defaultVersionId);
        }
        String mcDir = mcDir();
        if (mcDir != null) {
            Path versionsDir = Path.of(mcDir, "versions");
            if (Files.isDirectory(versionsDir)) {
                try (Stream<Path> dirs = Files.list(versionsDir)) {
                    dirs.filter(Files::isDirectory)
                            .map(d -> d.getFileName().toString())
                            .filter(id -> Files.isRegularFile(versionsDir.resolve(id).resolve(id + ".json")))
                            .sorted()
                            .forEach(id -> {
                                if (!out.contains(id)) out.add(id);
                            });
                } catch (IOException e) {
                    AppLogger.get().warn(TAG, "Could not scan versions folder: " + e.getMessage());
                }
            }
        }
        return out;
    }

    private String mcDir() {
        String dir = appContext.settings.minecraftDirectory;
        return dir == null || dir.isBlank() ? null : dir;
    }

    private void save() {
        repository.save(instances);
    }

    private void setStatus(String text) {
        Platform.runLater(() -> statusLabel.setText(text == null ? "" : text));
    }

    private static Button smallButton(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("secondary-button");
        b.setStyle("-fx-padding: 7 12 7 12; -fx-font-size: 12.5px;");
        return b;
    }

    private static Region spring() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static int parsePositive(String text, int fallback) {
        try {
            int v = Integer.parseInt(text == null ? "" : text.trim());
            return v > 0 ? v : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String formatPlaytime(long seconds) {
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        if (h > 0) return h + "h " + m + "m played";
        if (m > 0) return m + "m played";
        return seconds + "s played";
    }

    private static String rootMessage(Throwable ex) {
        Throwable cause = ex;
        while (cause != null && cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) return cause.getMessage();
        return ex != null ? String.valueOf(ex.getMessage()) : "unknown error";
    }
}
