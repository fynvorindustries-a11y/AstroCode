package com.astrolauncher.ui.pages;

import com.astrolauncher.instances.InstanceManager;
import com.astrolauncher.diagnostics.CrashAnalyzer;
import com.astrolauncher.diagnostics.CrashReportLocator;
import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.loaders.LoaderService;
import com.astrolauncher.modpack.ModpackSupport;
import com.astrolauncher.util.PathResolver;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.Account;
import com.astrolauncher.model.LaunchProfile;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionManifest;
import com.astrolauncher.repository.InstanceRepository;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.DialogStyler;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.ShareCards;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;
import javafx.stage.Modality;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.StandardCopyOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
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
    private static final String NATIVE_OK_STYLE = "-fx-background-color: linear-gradient(to right, #7c5cff, #b44dff);"
            + " -fx-background-radius: 9; -fx-text-fill: white; -fx-font-weight: bold;"
            + " -fx-font-size: 13px; -fx-padding: 9 20 9 20; -fx-cursor: hand;";
    private static final String NATIVE_CANCEL_STYLE = "-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
            + " -fx-border-radius: 9; -fx-background-radius: 9; -fx-text-fill: #cfc6f5;"
            + " -fx-font-size: 13px; -fx-padding: 9 18 9 18; -fx-cursor: hand;";
    private static final DateTimeFormatter DAY_FMT =
            DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault());

    private final AppContext appContext;
    private final Consumer<NavPage> navigator;
    private final InstanceRepository repository = new InstanceRepository();
    private final List<LauncherInstance> instances = new ArrayList<>();
    private final VBox content = new VBox(14);
    private final Label statusLabel = new Label();
    private boolean dialogOpen;
    private TextField searchField;
    private ComboBox<String> sortBox;
    private final Map<String, Long> sizeCache = new ConcurrentHashMap<>();
    private final Set<String> sizeRequested = new HashSet<>();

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

        Button packBtn = new Button("Install modpack");
        packBtn.getStyleClass().add("secondary-button");
        packBtn.setOnAction(e -> showInstallModpackDialog());

        Button fuseBtn = new Button("Fuse instances");
        fuseBtn.getStyleClass().add("secondary-button");
        fuseBtn.setOnAction(e -> showFusionDialog());

        HBox header = new HBox(12, titles, spring(), importBtn, packBtn, fuseBtn, newBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        searchField = new TextField();
        searchField.setPromptText("Search instances by name or version\u2026");
        searchField.setPrefWidth(260);
        searchField.textProperty().addListener((o, a, b) -> render());

        sortBox = new ComboBox<>();
        sortBox.getItems().addAll("Last played", "Name A\u2013Z", "Newest first", "Most played");
        sortBox.setValue("Last played");
        sortBox.valueProperty().addListener((o, a, b) -> render());

        Button importCodeBtn = smallButton("Import code");
        importCodeBtn.setOnAction(e -> showImportCodeDialog());

        Button importZipBtn = smallButton("Import .zip");
        importZipBtn.setOnAction(e -> importInstanceZip());

        Button dailyBtn = smallButton("Daily Challenge");
        dailyBtn.setOnAction(e -> showDailyChallengeDialog());

        HBox controls = new HBox(10, searchField, sortBox, importCodeBtn, importZipBtn, dailyBtn, spring());
        controls.setAlignment(Pos.CENTER_LEFT);

        statusLabel.getStyleClass().add("play-card-hint");
        statusLabel.setWrapText(true);

        root.getChildren().addAll(header, controls, statusLabel, content);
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
            Label empty = new Label("No instances yet. Create one, press \u201cImport folders\u201d "
                    + "to adopt modpack folders already on disk, \u201cImport code\u201d or \u201cImport .zip\u201d "
                    + "to use a friend's setup, or \u201cInstall modpack\u201d to build one from a link.");
            empty.getStyleClass().add("play-card-hint");
            empty.setWrapText(true);
            content.getChildren().add(empty);
            return;
        }
        List<LauncherInstance> visible = visibleInstances();
        if (visible.isEmpty()) {
            Label empty = new Label("No instances match your search.");
            empty.getStyleClass().add("play-card-hint");
            content.getChildren().add(empty);
            return;
        }
        for (LauncherInstance inst : visible) {
            content.getChildren().add(instanceCard(inst));
        }
        computeSizesAsync();
    }

    private VBox instanceCard(LauncherInstance inst) {
        String displayName = inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name;
        Label name = new Label((inst.pinned ? "\u2605 " : "") + displayName);
        name.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");

        int mods = 0;
        int saves = 0;
        int shots = 0;
        try {
            mods = InstanceManager.modCount(inst);
            Path root = Path.of(inst.gameDirectory);
            saves = countDirs(root.resolve("saves"));
            shots = countFiles(root.resolve("screenshots"));
        } catch (Throwable ignored) {
            // folder may not exist yet for a hand-edited entry; counts are cosmetic
        }
        Long size = sizeCache.get(inst.id);
        StringBuilder meta = new StringBuilder();
        meta.append(inst.versionId == null || inst.versionId.isBlank() ? "no version set" : inst.versionId);
        meta.append("  \u2022  ").append(mods).append(mods == 1 ? " mod" : " mods");
        meta.append("  \u2022  ").append(saves).append(saves == 1 ? " save" : " saves");
        if (shots > 0) meta.append("  \u2022  ").append(shots).append(shots == 1 ? " screenshot" : " screenshots");
        meta.append("  \u2022  ").append(size == null ? "measuring size\u2026" : formatSize(size));
        if (inst.imported) meta.append("  \u2022  imported folder");
        if (inst.tags != null && !inst.tags.isEmpty()) {
            meta.append("  \u2022  ").append(String.join(", ", inst.tags));
        }
        Label metaLabel = new Label(meta.toString());
        metaLabel.getStyleClass().add("play-card-hint");

        StringBuilder line2 = new StringBuilder();
        line2.append(inst.lastPlayedAtMs > 0
                ? "last played " + DAY_FMT.format(Instant.ofEpochMilli(inst.lastPlayedAtMs))
                : "never played");
        if (inst.playtimeSeconds > 0) line2.append("  \u2022  ").append(formatPlaytime(inst.playtimeSeconds));
        line2.append("  \u2022  RAM: ").append(inst.ramMbOverride != null ? formatRam(inst.ramMbOverride) : "Settings");
        line2.append("  \u2022  ").append(inst.windowWidth).append("\u00d7").append(inst.windowHeight);
        if (inst.fullscreen) line2.append(" fullscreen");
        String acct = accountDisplay(inst);
        if (acct != null) line2.append("  \u2022  ").append(acct);
        if (inst.serverAddressAutoJoin != null && !inst.serverAddressAutoJoin.isBlank()) {
            line2.append("  \u2022  auto-join ").append(inst.serverAddressAutoJoin);
        }
        if (inst.createdAtMs > 0) {
            line2.append("  \u2022  created ").append(DAY_FMT.format(Instant.ofEpochMilli(inst.createdAtMs)));
        }
        Label detailLabel = new Label(line2.toString());
        detailLabel.getStyleClass().add("play-card-hint");
        detailLabel.setWrapText(true);

        Label pathLabel = new Label(inst.gameDirectory == null ? "" : inst.gameDirectory);
        pathLabel.setStyle("-fx-text-fill: #6f6699; -fx-font-size: 11px;");
        pathLabel.setMaxWidth(Double.MAX_VALUE);

        VBox texts = new VBox(3, name, metaLabel, detailLabel, pathLabel);
        texts.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(texts, Priority.ALWAYS);
        texts.setMinWidth(1);

        Button playBtn = new Button("Play");
        playBtn.getStyleClass().add("button");
        playBtn.setOnAction(e -> play(inst, playBtn));

        HBox topRow = new HBox(14, instanceTileNode(inst), texts, playBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Button detailsBtn = smallButton("Details");
        detailsBtn.setOnAction(e -> showDetailsDialog(inst));

        Button pinBtn = smallButton(inst.pinned ? "Pinned" : "Pin");
        if (inst.pinned) {
            pinBtn.setStyle("-fx-background-color: linear-gradient(to right, #7c5cff, #b44dff);"
                    + " -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 8;"
                    + " -fx-border-radius: 8; -fx-padding: 7 12 7 12; -fx-font-size: 12.5px; -fx-cursor: hand;");
        }
        pinBtn.setOnAction(e -> {
            inst.pinned = !inst.pinned;
            save();
            render();
            setStatus(inst.pinned ? "\u201c" + inst.name + "\u201d pinned to the top."
                    : "Unpinned \u201c" + inst.name + "\u201d.");
        });

        Button exportBtn = smallButton("Export");
        exportBtn.setOnAction(e -> exportInstanceZip(inst));

        Button editBtn = smallButton("Edit");
        editBtn.setOnAction(e -> showInstanceDialog(inst));
        Button dupBtn = smallButton("Duplicate");
        dupBtn.setOnAction(e -> duplicate(inst));
        Button shareBtn = smallButton("Share code");
        shareBtn.setOnAction(e -> shareInstanceCode(inst));
        Button folderBtn = smallButton("Folder");
        folderBtn.setOnAction(e -> openFolder(inst));
        Button modsBtn = smallButton("Mods");
        modsBtn.setOnAction(e -> openSubfolder(inst, "mods"));
        Button savesBtn = smallButton("Saves");
        savesBtn.setOnAction(e -> openSubfolder(inst, "saves"));
        Button delBtn = smallButton("Delete");
        delBtn.setStyle("-fx-padding: 7 12 7 12; -fx-font-size: 12.5px; -fx-text-fill: #e05a50;");
        delBtn.setOnAction(e -> delete(inst));

        HBox actions = new HBox(8, detailsBtn, pinBtn, editBtn, dupBtn, shareBtn, exportBtn, folderBtn, modsBtn, savesBtn, delBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, topRow, actions);
        card.getStyleClass().addAll("settings-section", "settings-panel");
        card.setPadding(new Insets(14, 16, 14, 16));
        card.setMinWidth(1);
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    /** Coloured initial tile — the instance's "icon", tinted by its name. */
    /** The instance's tile: the custom icon image when one is set, otherwise the coloured initial. */
    private static StackPane instanceTileNode(LauncherInstance inst) {
        String name = inst == null ? null : inst.name;
        if (inst != null && inst.iconPath != null && !inst.iconPath.isBlank()) {
            try {
                Path icon = Path.of(inst.iconPath);
                if (Files.isRegularFile(icon)) {
                    ImageView iv = new ImageView(new Image(icon.toUri().toString(), 92, 92, true, true));
                    iv.setFitWidth(46);
                    iv.setFitHeight(46);
                    iv.setPreserveRatio(true);
                    Rectangle clip = new Rectangle(46, 46);
                    clip.setArcWidth(22);
                    clip.setArcHeight(22);
                    iv.setClip(clip);
                    StackPane tile = new StackPane(iv);
                    tile.setMinSize(46, 46);
                    tile.setPrefSize(46, 46);
                    tile.setStyle("-fx-background-color: #241b4d; -fx-background-radius: 11;");
                    return tile;
                }
            } catch (Throwable ignored) {
                // unreadable icon: fall through to the automatic tile
            }
        }
        String[] palette = {"#7c5cff,#b44dff", "#2f9e6e,#57d9a3", "#e0731d,#f5b04c",
                "#3d7be0,#62c3f7", "#d84f7a,#f78fb0", "#14b8a6,#5eead4"};
        String colors = palette[Math.floorMod(name == null ? 0 : name.hashCode(), palette.length)];
        StackPane tile = new StackPane();
        tile.setStyle("-fx-background-color: linear-gradient(to bottom right, " + colors + ");"
                + " -fx-background-radius: 11;");
        tile.setMinSize(46, 46);
        tile.setPrefSize(46, 46);
        String initial = name == null || name.isBlank() ? "?" : name.trim().substring(0, 1).toUpperCase(Locale.ROOT);
        Label letter = new Label(initial);
        letter.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: white;");
        tile.getChildren().add(letter);
        return tile;
    }

    /** Instances matching the search text, ordered by the sort picker. */
    private List<LauncherInstance> visibleInstances() {
        String q = searchField == null || searchField.getText() == null
                ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<LauncherInstance> out = new ArrayList<>();
        for (LauncherInstance inst : instances) {
            if (q.isEmpty()
                    || (inst.name != null && inst.name.toLowerCase(Locale.ROOT).contains(q))
                    || (inst.versionId != null && inst.versionId.toLowerCase(Locale.ROOT).contains(q))
                    || hasTag(inst, q)) {
                out.add(inst);
            }
        }
        String sort = sortBox == null ? "Last played" : sortBox.getValue();
        Comparator<LauncherInstance> byName = Comparator.comparing(
                (LauncherInstance i) -> i.name == null ? "" : i.name.toLowerCase(Locale.ROOT));
        if ("Name A\u2013Z".equals(sort)) {
            out.sort(byName);
        } else if ("Newest first".equals(sort)) {
            out.sort(Comparator.comparingLong((LauncherInstance i) -> i.createdAtMs).reversed().thenComparing(byName));
        } else if ("Most played".equals(sort)) {
            out.sort(Comparator.comparingLong((LauncherInstance i) -> i.playtimeSeconds).reversed().thenComparing(byName));
        } else {
            out.sort(Comparator.comparingLong((LauncherInstance i) -> i.lastPlayedAtMs).reversed().thenComparing(byName));
        }
        // Pinned instances always float to the top (stable sort keeps the chosen order within each group).
        out.sort(Comparator.comparing((LauncherInstance i) -> !i.pinned));
        return out;
    }

    /** Folder sizes in the background (one pass), then one re-render to show them. */
    private void computeSizesAsync() {
        List<LauncherInstance> missing = new ArrayList<>();
        for (LauncherInstance inst : instances) {
            if (!sizeRequested.contains(inst.id)) missing.add(inst);
        }
        if (missing.isEmpty()) return;
        for (LauncherInstance inst : missing) sizeRequested.add(inst.id);
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            for (LauncherInstance inst : missing) {
                long bytes = 0;
                try {
                    Path root = Path.of(inst.gameDirectory);
                    if (Files.isDirectory(root)) {
                        try (Stream<Path> walk = Files.walk(root)) {
                            bytes = walk.filter(Files::isRegularFile).mapToLong(p -> {
                                try { return Files.size(p); } catch (IOException e) { return 0L; }
                            }).sum();
                        }
                    }
                } catch (IOException e) {
                    bytes = 0;
                }
                sizeCache.put(inst.id, bytes);
            }
            Platform.runLater(this::render);
        });
    }

    private void openSubfolder(LauncherInstance inst, String sub) {
        try {
            InstanceManager.ensureFolder(inst);
            File dir = new File(inst.gameDirectory, sub);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir);
            } else {
                setStatus(sub + " folder: " + dir.getPath());
            }
        } catch (Exception e) {
            setStatus("Could not open the " + sub + " folder: " + e.getMessage());
        }
    }

    private String accountDisplay(LauncherInstance inst) {
        try {
            String wanted = inst.accountId != null ? inst.accountId : appContext.settings.activeAccountId;
            if (wanted == null) return null;
            for (Account a : appContext.accountRepository.load()) {
                if (wanted.equals(a.id)) {
                    return a.username != null && !a.username.isBlank() ? a.username : "account";
                }
            }
        } catch (Throwable ignored) {
            // cosmetic only
        }
        return null;
    }

    private static int countFiles(Path dir) {
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> entries = Files.list(dir)) {
            return (int) entries.filter(Files::isRegularFile).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static int countDirs(Path dir) {
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> entries = Files.list(dir)) {
            return (int) entries.filter(Files::isDirectory).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static String formatRam(int mb) {
        return mb >= 1024 ? String.format(Locale.US, "%.1f GB", mb / 1024.0) : mb + " MB";
    }

    // ------------------------------------------------------------------ share codes

    /** Encodes the portable parts of an instance (no ids/paths/account) as a paste-anywhere code. */
    private void shareInstanceCode(LauncherInstance inst) {
        JsonObject o = new JsonObject();
        o.addProperty("v", 1);
        o.addProperty("name", inst.name == null ? "Instance" : inst.name);
        o.addProperty("versionId", inst.versionId == null ? "" : inst.versionId);
        if (inst.ramMbOverride != null) o.addProperty("ramMb", inst.ramMbOverride);
        o.addProperty("jvmArgs", inst.jvmArgsExtra == null ? "" : inst.jvmArgsExtra);
        o.addProperty("width", inst.windowWidth);
        o.addProperty("height", inst.windowHeight);
        o.addProperty("fullscreen", inst.fullscreen);
        if (inst.serverAddressAutoJoin != null && !inst.serverAddressAutoJoin.isBlank()) {
            o.addProperty("server", inst.serverAddressAutoJoin);
        }
        if (inst.notes != null && !inst.notes.isBlank()) {
            o.addProperty("notes", inst.notes);
        }
        if (inst.tags != null && !inst.tags.isEmpty()) {
            o.addProperty("tags", String.join(",", inst.tags));
        }
        if (inst.partyId != null && !inst.partyId.isBlank()) {
            o.addProperty("partyId", inst.partyId);
            o.addProperty("partyVersion", inst.partyVersion);
        }
        String code = "ASTROINST1." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(o.toString().getBytes(StandardCharsets.UTF_8));
        showShareCodeDialog(inst, code);
    }

    /** Paste-a-friend's-code dialog: creates a fresh instance folder with the shared settings. */
    private void showImportCodeDialog() {
        if (dialogOpen) {
            return; // a dialog is already up; never stack a second identical one
        }
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        Label titleLabel = new Label("Import an instance");
        titleLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label subtitle = new Label("Paste a share code a friend sent you. A fresh instance is created with their "
                + "version and settings — mods still need installing for modded versions.");
        subtitle.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        subtitle.setWrapText(true);

        TextArea codeArea = new TextArea();
        codeArea.setPromptText("Paste code here (starts with ASTROINST1.)");
        codeArea.setPrefRowCount(4);
        codeArea.setStyle("-fx-control-inner-background: #1d1740; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-font-size: 12px;");

        Label error = new Label();
        error.setStyle("-fx-text-fill: #ff8a7a; -fx-font-size: 12.5px;");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        ButtonType okType = new ButtonType("Import instance", ButtonBar.ButtonData.OK_DONE);

        VBox box = new VBox(14, titleLabel, subtitle, codeArea, error);
        box.setPadding(new Insets(20, 22, 20, 22));

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Import instance");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setMinWidth(540);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        // Native DialogPane buttons: hand-made footer buttons calling dialog.close()
        // did not close on Windows (same bug as the New instance dialog).
        dialog.setResultConverter(bt -> bt);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);
        DialogStyler.style(dialog);
        dialog.setOnShown(e -> {
            styleNativeButtons(dialog, okType);
            codeArea.requestFocus();
        });
        dialog.setOnCloseRequest(e -> {
            if (dialog.getResult() != okType) {
                return; // Cancel / Esc / window X: close without importing
            }
            String text = codeArea.getText() == null ? "" : codeArea.getText().trim();
            try {
                String b64 = text.startsWith("ASTROINST1.") ? text.substring("ASTROINST1.".length()) : text;
                byte[] raw = Base64.getUrlDecoder().decode(b64);
                JsonObject o = JsonParser.parseString(new String(raw, StandardCharsets.UTF_8)).getAsJsonObject();
                String name = o.has("name") && !o.get("name").isJsonNull() ? o.get("name").getAsString().trim() : "";
                String version = o.has("versionId") && !o.get("versionId").isJsonNull()
                        ? o.get("versionId").getAsString().trim() : "";
                if (name.isEmpty() || version.isEmpty()) {
                    error.setText("That code doesn't look like an instance share code (missing name or version).");
                    error.setVisible(true);
                    error.setManaged(true);
                    dialog.setResult(null);
                    e.consume();
                    return;
                }
                // Party Sync: a newer code for a party we already have updates that instance instead of duplicating it.
                String partyId = o.has("partyId") && !o.get("partyId").isJsonNull()
                        ? o.get("partyId").getAsString().trim() : "";
                int partyVersion = o.has("partyVersion") && !o.get("partyVersion").isJsonNull()
                        ? o.get("partyVersion").getAsInt() : 0;
                if (!partyId.isBlank()) {
                    for (LauncherInstance existing : instances) {
                        if (partyId.equals(existing.partyId)) {
                            if (partyVersion > existing.partyVersion) {
                                existing.versionId = version;
                                if (o.has("ramMb") && !o.get("ramMb").isJsonNull()) existing.ramMbOverride = o.get("ramMb").getAsInt();
                                if (o.has("jvmArgs")) existing.jvmArgsExtra = o.get("jvmArgs").getAsString();
                                if (o.has("width")) existing.windowWidth = o.get("width").getAsInt();
                                if (o.has("height")) existing.windowHeight = o.get("height").getAsInt();
                                if (o.has("fullscreen")) existing.fullscreen = o.get("fullscreen").getAsBoolean();
                                if (o.has("server") && !o.get("server").isJsonNull()) existing.serverAddressAutoJoin = o.get("server").getAsString();
                                if (o.has("notes") && !o.get("notes").isJsonNull()) existing.notes = o.get("notes").getAsString();
                                if (o.has("tags") && !o.get("tags").isJsonNull()) {
                                    java.util.List<String> parsedTags = new ArrayList<>();
                                    for (String t : o.get("tags").getAsString().split(",")) {
                                        String trimmed = t.trim();
                                        if (!trimmed.isEmpty() && !parsedTags.contains(trimmed)) parsedTags.add(trimmed);
                                    }
                                    existing.tags = parsedTags.isEmpty() ? null : parsedTags;
                                }
                                existing.partyVersion = partyVersion;
                                save();
                                setStatus("Party updated to v" + partyVersion + " \u2014 \u201c" + existing.name + "\u201d refreshed with the host's latest settings.");
                                render();
                            } else {
                                setStatus("You are already on party v" + existing.partyVersion + " \u2014 this code is v" + partyVersion + ", nothing to update.");
                            }
                            return; // allow the dialog to close
                        }
                    }
                }
                LauncherInstance created = InstanceManager.create(appContext.settings, name, version, instances);
                if (o.has("ramMb") && !o.get("ramMb").isJsonNull()) created.ramMbOverride = o.get("ramMb").getAsInt();
                if (o.has("jvmArgs")) created.jvmArgsExtra = o.get("jvmArgs").getAsString();
                if (o.has("width")) created.windowWidth = o.get("width").getAsInt();
                if (o.has("height")) created.windowHeight = o.get("height").getAsInt();
                if (o.has("fullscreen")) created.fullscreen = o.get("fullscreen").getAsBoolean();
                if (o.has("server") && !o.get("server").isJsonNull()) created.serverAddressAutoJoin = o.get("server").getAsString();
                if (o.has("notes") && !o.get("notes").isJsonNull()) created.notes = o.get("notes").getAsString();
                if (o.has("tags") && !o.get("tags").isJsonNull()) {
                    java.util.List<String> parsedTags = new ArrayList<>();
                    for (String t : o.get("tags").getAsString().split(",")) {
                        String trimmed = t.trim();
                        if (!trimmed.isEmpty() && !parsedTags.contains(trimmed)) parsedTags.add(trimmed);
                    }
                    created.tags = parsedTags.isEmpty() ? null : parsedTags;
                }
                if (!partyId.isBlank()) {
                    created.partyId = partyId;
                    created.partyVersion = partyVersion;
                }
                instances.add(created);
                save();
                sizeRequested.remove(created.id);
                setStatus("Imported instance \u201c" + created.name + "\u201d.");
            } catch (Exception ex) {
                error.setText("Couldn't read that code \u2014 paste the whole thing again (it starts with ASTROINST1.).");
                error.setVisible(true);
                error.setManaged(true);
                dialog.setResult(null);
                e.consume();
            }
        });
        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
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

    // ------------------------------------------------------------------ share QR + zip export/import

    /** Share dialog: scannable QR code plus the copyable text code. */
    private void showShareCodeDialog(LauncherInstance inst, String code) {
        if (dialogOpen) {
            return;
        }
        String displayName = inst.name == null || inst.name.isBlank() ? "instance" : inst.name;
        Label titleLabel = new Label("Share \u201c" + displayName + "\u201d");
        titleLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label subtitle = new Label("A friend scans this QR code, or pastes the code into "
                + "Instances \u2192 Import code. Version and settings travel with it; mods for modded "
                + "versions still need installing.");
        subtitle.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        subtitle.setWrapText(true);

        ImageView qr = qrImageView(code);
        HBox qrRow = new HBox();
        qrRow.setAlignment(Pos.CENTER);
        if (qr != null) {
            Rectangle clip = new Rectangle(264, 264);
            clip.setArcWidth(18);
            clip.setArcHeight(18);
            qr.setClip(clip);
            qrRow.getChildren().add(qr);
        } else {
            Label noQr = new Label("QR unavailable here \u2014 use the code below.");
            noQr.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
            qrRow.getChildren().add(noQr);
        }

        TextArea codeArea = new TextArea(code);
        codeArea.setEditable(false);
        codeArea.setPrefRowCount(3);
        codeArea.setWrapText(true);
        codeArea.setStyle("-fx-background-color: #1d1740; -fx-control-inner-background: #1d1740;"
                + " -fx-border-color: #372b66; -fx-border-radius: 8; -fx-background-radius: 8;"
                + " -fx-text-fill: #efeaff; -fx-font-size: 11px;");

        VBox box = new VBox(14, titleLabel, subtitle, qrRow, codeArea);
        box.setPadding(new Insets(20, 22, 20, 22));

        ButtonType copyType = new ButtonType("Copy code", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Share instance");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setMinWidth(460);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.setResultConverter(bt -> bt);
        dialog.getDialogPane().getButtonTypes().addAll(copyType, ButtonType.CLOSE);
        DialogStyler.style(dialog);
        dialog.setOnShown(e -> {
            Node ok = dialog.getDialogPane().lookupButton(copyType);
            if (ok != null) ok.setStyle(NATIVE_OK_STYLE);
            Node close = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
            if (close != null) close.setStyle(NATIVE_CANCEL_STYLE);
        });
        dialog.setOnCloseRequest(e -> {
            if (dialog.getResult() == copyType) {
                if (ShareCards.copyText(code)) {
                    setStatus("Share code for \u201c" + displayName + "\u201d copied to the clipboard.");
                } else {
                    setStatus("Clipboard unavailable here \u2014 select the code text and copy it manually.");
                }
            }
        });

        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
    }

    /** Renders a share code as a QR image (ZXing matrix -> JavaFX pixels). Null if encoding fails. */
    private static ImageView qrImageView(String text) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            var matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 264, 264, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            WritableImage img = new WritableImage(w, h);
            PixelWriter pw = img.getPixelWriter();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    pw.setArgb(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            ImageView iv = new ImageView(img);
            iv.setFitWidth(264);
            iv.setFitHeight(264);
            return iv;
        } catch (Exception e) {
            return null;
        }
    }

    /** Exports the whole instance folder (mods, saves, settings) as one .zip with a settings manifest. */
    private void exportInstanceZip(LauncherInstance inst) {
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export instance as .zip");
        chooser.setInitialFileName(InstanceManager.slugify(inst.name == null ? "instance" : inst.name) + ".zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP archive", "*.zip"));
        File dest = chooser.showSaveDialog(content.getScene() == null ? null : content.getScene().getWindow());
        if (dest == null) {
            return;
        }
        Path zipPath = dest.toPath();
        setStatus("Exporting \u201c" + inst.name + "\u201d\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            Path manifest = null;
            try {
                JsonObject o = new JsonObject();
                o.addProperty("app", "AstroLauncher");
                o.addProperty("format", 1);
                o.addProperty("name", inst.name == null ? "Instance" : inst.name);
                o.addProperty("versionId", inst.versionId == null ? "" : inst.versionId);
                if (inst.ramMbOverride != null) o.addProperty("ramMb", inst.ramMbOverride);
                o.addProperty("jvmArgs", inst.jvmArgsExtra == null ? "" : inst.jvmArgsExtra);
                o.addProperty("width", inst.windowWidth);
                o.addProperty("height", inst.windowHeight);
                o.addProperty("fullscreen", inst.fullscreen);
                if (inst.serverAddressAutoJoin != null && !inst.serverAddressAutoJoin.isBlank()) {
                    o.addProperty("server", inst.serverAddressAutoJoin);
                }
                if (inst.notes != null && !inst.notes.isBlank()) o.addProperty("notes", inst.notes);
                if (inst.tags != null && !inst.tags.isEmpty()) o.addProperty("tags", String.join(",", inst.tags));
                if (inst.partyId != null && !inst.partyId.isBlank()) {
                    o.addProperty("partyId", inst.partyId);
                    o.addProperty("partyVersion", inst.partyVersion);
                }
                Path astroDir = Path.of(inst.gameDirectory).resolve(".astro");
                Files.createDirectories(astroDir);
                manifest = astroDir.resolve("export-manifest.json");
                Files.writeString(manifest, o.toString());
                InstanceManager.zipFolder(Path.of(inst.gameDirectory), zipPath);
                setStatus("Exported \u201c" + inst.name + "\u201d to " + zipPath.getFileName() + ".");
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Export instance failed", e);
                setStatus("Export failed: " + e.getMessage());
            } finally {
                if (manifest != null) {
                    try {
                        Files.deleteIfExists(manifest);
                    } catch (IOException ignored) {
                        // cosmetic temp file
                    }
                }
            }
        });
    }

    /** Imports a whole-instance .zip exported from another Astro Launcher. */
    private void importInstanceZip() {
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import instance .zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP archive", "*.zip"));
        File picked = chooser.showOpenDialog(content.getScene() == null ? null : content.getScene().getWindow());
        if (picked == null) {
            return;
        }
        Path zipPath = picked.toPath();
        setStatus("Importing instance from " + picked.getName() + "\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            LauncherInstance created = null;
            try {
                JsonObject manifest = readZipEntryJson(zipPath, ".astro/export-manifest.json");
                String name = manifest != null && manifest.has("name") && !manifest.get("name").isJsonNull()
                        ? manifest.get("name").getAsString().trim() : "";
                if (name.isBlank()) {
                    String fn = picked.getName();
                    name = fn.toLowerCase(Locale.ROOT).endsWith(".zip") ? fn.substring(0, fn.length() - 4) : fn;
                }
                String version = manifest != null && manifest.has("versionId") && !manifest.get("versionId").isJsonNull()
                        ? manifest.get("versionId").getAsString().trim() : "";
                if (version.isBlank()) version = appContext.settings.defaultVersionId;

                created = InstanceManager.create(appContext.settings, name, version, instances);
                InstanceManager.unzipFolder(zipPath, Path.of(created.gameDirectory));
                if (manifest != null) {
                    if (manifest.has("ramMb") && !manifest.get("ramMb").isJsonNull()) created.ramMbOverride = manifest.get("ramMb").getAsInt();
                    if (manifest.has("jvmArgs")) created.jvmArgsExtra = manifest.get("jvmArgs").getAsString();
                    if (manifest.has("width")) created.windowWidth = manifest.get("width").getAsInt();
                    if (manifest.has("height")) created.windowHeight = manifest.get("height").getAsInt();
                    if (manifest.has("fullscreen")) created.fullscreen = manifest.get("fullscreen").getAsBoolean();
                    if (manifest.has("server") && !manifest.get("server").isJsonNull()) created.serverAddressAutoJoin = manifest.get("server").getAsString();
                    if (manifest.has("notes") && !manifest.get("notes").isJsonNull()) created.notes = manifest.get("notes").getAsString();
                    if (manifest.has("tags") && !manifest.get("tags").isJsonNull()) {
                        List<String> parsedTags = new ArrayList<>();
                        for (String t : manifest.get("tags").getAsString().split(",")) {
                            String trimmed = t.trim();
                            if (!trimmed.isEmpty() && !parsedTags.contains(trimmed)) parsedTags.add(trimmed);
                        }
                        created.tags = parsedTags.isEmpty() ? null : parsedTags;
                    }
                    if (manifest.has("partyId") && !manifest.get("partyId").isJsonNull()) created.partyId = manifest.get("partyId").getAsString();
                    if (manifest.has("partyVersion") && !manifest.get("partyVersion").isJsonNull()) created.partyVersion = manifest.get("partyVersion").getAsInt();
                }
                InstanceManager.ensureFolder(created);
                final LauncherInstance toAdd = created;
                Platform.runLater(() -> {
                    instances.add(toAdd);
                    save();
                    sizeRequested.remove(toAdd.id);
                    setStatus("Imported instance \u201c" + toAdd.name + "\u201d.");
                    render();
                });
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Import instance zip failed", e);
                if (created != null) {
                    try {
                        InstanceManager.deleteTree(Path.of(created.gameDirectory));
                    } catch (Exception ignored) {
                        // best-effort cleanup of the half-imported folder
                    }
                }
                setStatus("Import failed: " + e.getMessage());
            }
        });
    }

    /** Reads one JSON entry from a zip, or null when absent/unreadable. */
    private static JsonObject readZipEntryJson(Path zip, String entryName) {
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            ZipEntry entry = zf.getEntry(entryName);
            if (entry == null) return null;
            try (java.io.InputStream in = zf.getInputStream(entry)) {
                return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasTag(LauncherInstance inst, String queryLower) {
        if (inst.tags == null) return false;
        for (String tag : inst.tags) {
            if (tag != null && tag.toLowerCase(Locale.ROOT).contains(queryLower)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ install modpack (link or file)

    /** Dialog: paste a Modrinth modpack link (or direct .mrpack URL), or pick a .mrpack/.zip file. */
    private void showInstallModpackDialog() {
        if (dialogOpen) {
            return;
        }
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        Label titleLabel = new Label("Install a modpack");
        titleLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label subtitle = new Label("Paste a Modrinth modpack link \u2014 or choose a .mrpack / .zip file "
                + "instead. The right Minecraft version, loader and mods are set up automatically "
                + "and it lands here as a ready-to-play instance.");
        subtitle.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        subtitle.setWrapText(true);

        TextField linkField = new TextField();
        linkField.setPromptText("https://modrinth.com/modpack/<name>");
        linkField.setStyle("-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-padding: 8 11 8 11; -fx-font-size: 13px;");

        final File[] chosenFile = {null};
        Label fileLabel = new Label("No file chosen");
        fileLabel.setStyle("-fx-text-fill: #8f84bd; -fx-font-size: 12px;");
        Button chooseBtn = new Button("Choose .mrpack / .zip file\u2026");
        chooseBtn.setStyle("-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 12.5px; -fx-padding: 8 14 8 14; -fx-cursor: hand;");
        HBox fileRow = new HBox(10, chooseBtn, fileLabel);
        fileRow.setAlignment(Pos.CENTER_LEFT);

        Label error = new Label();
        error.setStyle("-fx-text-fill: #ff8a7a; -fx-font-size: 12.5px;");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        VBox box = new VBox(12, titleLabel, subtitle, linkField, fileRow, error);
        box.setPadding(new Insets(20, 22, 20, 22));

        ButtonType okType = new ButtonType("Install modpack", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Install modpack");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setMinWidth(560);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.setResultConverter(bt -> bt);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);
        DialogStyler.style(dialog);

        chooseBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose a modpack file");
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("Modpack files", "*.mrpack", "*.zip"),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
            File picked = chooser.showOpenDialog(dialog.getDialogPane().getScene() == null
                    ? null : dialog.getDialogPane().getScene().getWindow());
            if (picked != null) {
                chosenFile[0] = picked;
                fileLabel.setText(picked.getName());
            }
        });

        dialog.setOnShown(e -> styleNativeButtons(dialog, okType));
        dialog.setOnCloseRequest(e -> {
            if (dialog.getResult() != okType) {
                return; // Cancel / Esc / window X
            }
            if (chosenFile[0] != null) {
                installModpackAsync(chosenFile[0].toPath(), null);
                return;
            }
            String link = linkField.getText() == null ? "" : linkField.getText().trim();
            if (link.isEmpty()) {
                error.setText("Paste a Modrinth link, or choose a .mrpack / .zip file first.");
                error.setVisible(true);
                error.setManaged(true);
                dialog.setResult(null);
                e.consume();
                return;
            }
            installModpackFromLink(link);
        });

        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
    }

    /** Builds the pack (overrides + mod downloads + loader install) then registers it as an instance. */
    private void installModpackAsync(Path packFile, String displayName) {
        setStatus("Installing modpack from " + packFile.getFileName() + "\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                ModpackSupport.PackInfo info = ModpackSupport.read(packFile, "file");
                if (info == null) {
                    setStatus("That file doesn't look like a modpack (no modrinth.index.json or manifest.json inside).");
                    return;
                }
                String name = displayName != null && !displayName.isBlank()
                        ? displayName.trim() : packDisplayName(packFile);
                if (name.isBlank()) name = "Modpack";

                LoaderService loaders = new LoaderService(appContext.launchService);
                ModpackSupport.Prepared prep = ModpackSupport.prepare(packFile, "file", name, info,
                        appContext.settings, loaders, appContext.launchService,
                        msg -> setStatus(msg),
                        msg -> AppLogger.get().info(TAG, msg),
                        task -> { });

                String versionId = prep.versionId() != null ? prep.versionId() : info.mcVersion();
                String dir = prep.gameDir().toAbsolutePath().normalize().toString();
                String warning = prep.warning();
                final String packName = name;
                final String packVersionId = versionId;
                final String packDir = dir;
                Platform.runLater(() -> {
                    boolean exists = instances.stream().anyMatch(i -> i.gameDirectory != null
                            && Path.of(i.gameDirectory).toAbsolutePath().normalize().toString()
                                    .equalsIgnoreCase(dir));
                    if (exists) {
                        setStatus("\u201c" + packName + "\u201d is already installed as an instance.");
                        render();
                        return;
                    }
                    LauncherInstance inst = new LauncherInstance(
                            UUID.randomUUID().toString(), packName, packVersionId, packDir);
                    inst.createdAtMs = System.currentTimeMillis();
                    instances.add(inst);
                    save();
                    sizeRequested.remove(inst.id);
                    setStatus("Installed modpack \u201c" + packName + "\u201d (" + packVersionId + ")."
                            + (warning != null && !warning.isBlank() ? " " + warning : ""));
                    render();
                });
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Install modpack failed", e);
                setStatus("Modpack install failed: " + e.getMessage());
            }
        });
    }

    /** Resolves a Modrinth/direct link, downloads the .mrpack, then installs it. Background thread. */
    private void installModpackFromLink(String link) {
        setStatus("Looking up that modpack\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                ModrinthPack found = resolveModrinth(link);
                Path destDir = PathResolver.launcherDataDir().resolve("modpack-downloads");
                Files.createDirectories(destDir);
                Path packFile = destDir.resolve(found.fileName());
                setStatus("Downloading " + found.title() + "\u2026");
                downloadTo(found.url(), packFile);
                installModpackAsync(packFile, found.title());
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Modpack link install failed", e);
                setStatus("Couldn't install from that link: " + e.getMessage());
            }
        });
    }

    private record ModrinthPack(String title, String url, String fileName) { }

    /** Turns a Modrinth project link or a direct .mrpack URL into a download. */
    private ModrinthPack resolveModrinth(String link) throws IOException, InterruptedException {
        String s = link == null ? "" : link.trim();
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        String slug = null;
        Matcher m = Pattern.compile("modrinth\\.com/(?:modpack|mod|plugin|datapack|resourcepack|shader|project)/([^/?#\\s]+)").matcher(s);
        if (m.find()) {
            slug = m.group(1);
        }
        if (slug != null) {
            String projectBody = httpGet(client,
                    "https://api.modrinth.com/v2/project/" + URLEncoder.encode(slug, StandardCharsets.UTF_8));
            JsonObject project = JsonParser.parseString(projectBody).getAsJsonObject();
            String id = project.has("id") && !project.get("id").isJsonNull()
                    ? project.get("id").getAsString() : slug;
            String title = project.has("title") && !project.get("title").isJsonNull()
                    ? project.get("title").getAsString().trim() : slug;
            if (title.isBlank()) title = slug;
            String versionsBody = httpGet(client,
                    "https://api.modrinth.com/v2/project/" + URLEncoder.encode(id, StandardCharsets.UTF_8)
                            + "/version?version_type=release");
            JsonArray versions = JsonParser.parseString(versionsBody).getAsJsonArray();
            for (JsonElement vEl : versions) {
                JsonObject v = vEl.getAsJsonObject();
                if (!v.has("files") || !v.get("files").isJsonArray()) continue;
                JsonObject chosen = null;
                for (JsonElement fEl : v.getAsJsonArray("files")) {
                    JsonObject f = fEl.getAsJsonObject();
                    String fn = f.has("filename") && !f.get("filename").isJsonNull()
                            ? f.get("filename").getAsString() : "";
                    boolean primary = f.has("primary") && f.get("primary").getAsBoolean();
                    if (primary || fn.toLowerCase(Locale.ROOT).endsWith(".mrpack")) {
                        chosen = f;
                        if (primary) break;
                    }
                }
                if (chosen != null && chosen.has("url") && !chosen.get("url").isJsonNull()) {
                    String fn = chosen.has("filename") && !chosen.get("filename").isJsonNull()
                            ? chosen.get("filename").getAsString() : "pack.mrpack";
                    return new ModrinthPack(title, chosen.get("url").getAsString(), fn);
                }
            }
            throw new IOException("No downloadable modpack file found for that project.");
        }
        if (s.startsWith("http://") || s.startsWith("https://")) {
            String pathPart = s.split("[?#]")[0];
            String fn = pathPart.substring(pathPart.lastIndexOf('/') + 1);
            if (fn.isBlank()) fn = "pack.mrpack";
            String title = fn.toLowerCase(Locale.ROOT).endsWith(".mrpack")
                    ? fn.substring(0, fn.length() - ".mrpack".length()) : fn;
            return new ModrinthPack(title, s, fn);
        }
        throw new IOException("Paste a Modrinth modpack link or a direct .mrpack URL.");
    }

    private String httpGet(HttpClient client, String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "AstroLauncher (modpack installer)")
                .timeout(Duration.ofSeconds(30))
                .GET().build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new IOException("Modrinth returned HTTP " + resp.statusCode() + ".");
        }
        return resp.body();
    }

    private void downloadTo(String url, Path dest) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "AstroLauncher (modpack installer)")
                .timeout(Duration.ofMinutes(15))
                .GET().build();
        HttpResponse<Path> resp = client.send(req, HttpResponse.BodyHandlers.ofFile(dest));
        if (resp.statusCode() != 200) {
            throw new IOException("Download failed (HTTP " + resp.statusCode() + ").");
        }
    }

    /** Pack display name from its index/manifest "name", else the file name without extension. */
    private static String packDisplayName(Path packFile) {
        JsonObject mr = readZipEntryJson(packFile, "modrinth.index.json");
        if (mr != null && mr.has("name") && !mr.get("name").isJsonNull()) {
            String n = mr.get("name").getAsString().trim();
            if (!n.isBlank()) return n;
        }
        JsonObject cf = readZipEntryJson(packFile, "manifest.json");
        if (cf != null && cf.has("name") && !cf.get("name").isJsonNull()) {
            String n = cf.get("name").getAsString().trim();
            if (!n.isBlank()) return n;
        }
        String fn = packFile.getFileName().toString();
        int dot = fn.lastIndexOf('.');
        return dot > 0 ? fn.substring(0, dot) : fn;
    }

    // ------------------------------------------------------------------ per-instance backups

    private void backupInstanceNow(LauncherInstance inst, Runnable whenDone) {
        setStatus("Backing up \u201c" + inst.name + "\u201d\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                Path dir = Path.of(inst.gameDirectory).resolve(".astro").resolve("backups");
                Files.createDirectories(dir);
                String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(java.time.LocalDateTime.now());
                Path dest = dir.resolve("instance-" + stamp + ".zip");
                InstanceManager.zipFolder(Path.of(inst.gameDirectory), dest);
                setStatus("Backup saved: " + dest.getFileName() + ".");
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Instance backup failed", e);
                setStatus("Backup failed: " + e.getMessage());
            }
            if (whenDone != null) Platform.runLater(whenDone);
        });
    }

    private void restoreBackup(LauncherInstance inst, Path backup) {
        setStatus("Restoring \u201c" + inst.name + "\u201d from " + backup.getFileName() + "\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                Path root = Path.of(inst.gameDirectory);
                Path backupsDir = root.resolve(".astro").resolve("backups");
                // Safety snapshot of the current state before anything is replaced.
                Files.createDirectories(backupsDir);
                String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(java.time.LocalDateTime.now());
                InstanceManager.zipFolder(root, backupsDir.resolve("pre-restore-" + stamp + ".zip"));
                // Clear the instance folder, keeping only the backups folder itself.
                try (Stream<Path> entries = Files.list(root)) {
                    for (Path child : entries.toList()) {
                        if (child.equals(root.resolve(".astro"))) {
                            try (Stream<Path> inner = Files.list(child)) {
                                for (Path inChild : inner.toList()) {
                                    if (!inChild.equals(backupsDir)) InstanceManager.deleteTree(inChild);
                                }
                            }
                        } else {
                            InstanceManager.deleteTree(child);
                        }
                    }
                }
                InstanceManager.unzipFolder(backup, root);
                sizeRequested.remove(inst.id);
                sizeCache.remove(inst.id);
                Platform.runLater(() -> {
                    setStatus("Restored \u201c" + inst.name + "\u201d. A pre-restore backup was kept just in case.");
                    render();
                });
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Restore instance backup failed", e);
                setStatus("Restore failed: " + e.getMessage());
            }
        });
    }

    private static List<Path> listBackups(LauncherInstance inst) {
        List<Path> out = new ArrayList<>();
        try {
            Path dir = Path.of(inst.gameDirectory).resolve(".astro").resolve("backups");
            if (!Files.isDirectory(dir)) return out;
            try (Stream<Path> entries = Files.list(dir)) {
                entries.filter(p -> Files.isRegularFile(p)
                                && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(out::add);
            }
        } catch (IOException ignored) {
            // cosmetic listing only
        }
        return out;
    }

    /** (Re)builds the backup rows inside the details dialog. */
    private void refreshBackupRows(LauncherInstance inst, VBox box, String ghostStyle) {
        box.getChildren().clear();
        final String hintStyle = "-fx-text-fill: #8f84bd; -fx-font-size: 12px;";
        List<Path> backups = listBackups(inst);
        if (backups.isEmpty()) {
            Label none = new Label("No backups yet \u2014 \u201cBack up now\u201d snapshots the whole instance folder.");
            none.setStyle(hintStyle);
            box.getChildren().add(none);
            return;
        }
        for (Path backup : backups) {
            Label name = new Label(backup.getFileName().toString());
            name.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 12.5px;");
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMinWidth(1);
            Label size = new Label(formatSize(safeFileSize(backup)));
            size.setStyle(hintStyle);
            Button restoreBtn = smallButton("Restore");
            restoreBtn.setStyle(ghostStyle);
            restoreBtn.setOnAction(e -> restoreBackup(inst, backup));
            Button deleteBtn = smallButton("Delete");
            deleteBtn.setStyle(ghostStyle);
            deleteBtn.setOnAction(e -> {
                try {
                    Files.deleteIfExists(backup);
                    setStatus("Backup deleted.");
                } catch (IOException ex) {
                    setStatus("Could not delete that backup: " + ex.getMessage());
                }
                refreshBackupRows(inst, box, ghostStyle);
            });
            HBox row = new HBox(8, name, size, restoreBtn, deleteBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(row);
        }
    }

    // ------------------------------------------------------------------ instance fusion

    /** Merge two instances into a new remix: base copy + selected donor folders, with a conflict count. */
    private void showFusionDialog() {
        if (dialogOpen) {
            return;
        }
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        if (instances.size() < 2) {
            setStatus("You need at least two instances to fuse.");
            return;
        }
        final String fieldStyle = "-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-padding: 8 11 8 11; -fx-font-size: 13px;";
        final String comboStyle = "-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-font-size: 13px;";
        final String ghostStyle = "-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 12px; -fx-padding: 6 12 6 12; -fx-cursor: hand;";

        List<LauncherInstance> pool = new ArrayList<>(instances);
        ComboBox<String> baseBox = new ComboBox<>();
        ComboBox<String> donorBox = new ComboBox<>();
        for (LauncherInstance inst : pool) {
            baseBox.getItems().add(instanceChoiceLabel(inst));
            donorBox.getItems().add(instanceChoiceLabel(inst));
        }
        baseBox.setValue(baseBox.getItems().get(0));
        donorBox.setValue(baseBox.getItems().size() > 1 ? donorBox.getItems().get(1) : donorBox.getItems().get(0));
        baseBox.setMaxWidth(Double.MAX_VALUE);
        donorBox.setMaxWidth(Double.MAX_VALUE);
        baseBox.setStyle(comboStyle);
        donorBox.setStyle(comboStyle);

        TextField nameField = new TextField();
        nameField.setStyle(fieldStyle);
        nameField.setMaxWidth(Double.MAX_VALUE);
        final String[] autoName = {""};
        Runnable refreshName = () -> {
            int b = baseBox.getSelectionModel().getSelectedIndex();
            int d = donorBox.getSelectionModel().getSelectedIndex();
            if (b < 0 || d < 0) return;
            String suggested = displayNameOf(pool.get(b)) + " + " + displayNameOf(pool.get(d)) + " Remix";
            String current = nameField.getText() == null ? "" : nameField.getText();
            if (current.isBlank() || current.equals(autoName[0])) {
                nameField.setText(suggested);
            }
            autoName[0] = suggested;
        };
        baseBox.valueProperty().addListener((o, a, b) -> refreshName.run());
        donorBox.valueProperty().addListener((o, a, b) -> refreshName.run());
        refreshName.run();

        CheckBox modsOpt = new CheckBox("Mods only in the donor");
        CheckBox configOpt = new CheckBox("Configs");
        CheckBox packsOpt = new CheckBox("Resource packs & shader packs");
        CheckBox savesOpt = new CheckBox("Worlds (saves)");
        CheckBox settingsOpt = new CheckBox("Use donor version + settings");
        CheckBox donorWinsOpt = new CheckBox("Donor wins file conflicts (otherwise base files are kept)");
        modsOpt.setSelected(true);
        configOpt.setSelected(true);
        packsOpt.setSelected(true);
        for (CheckBox c : new CheckBox[]{modsOpt, configOpt, packsOpt, savesOpt, settingsOpt, donorWinsOpt}) {
            c.setStyle("-fx-text-fill: #cfc6f5; -fx-font-size: 13px;");
        }

        Label conflictLabel = new Label("Press Analyze to count files that exist in both instances with different contents.");
        conflictLabel.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        conflictLabel.setWrapText(true);
        Button analyzeBtn = new Button("Analyze conflicts");
        analyzeBtn.setStyle(ghostStyle);
        analyzeBtn.setOnAction(e -> {
            int b = baseBox.getSelectionModel().getSelectedIndex();
            int d = donorBox.getSelectionModel().getSelectedIndex();
            if (b < 0 || d < 0 || b == d) {
                conflictLabel.setText("Pick two different instances first.");
                return;
            }
            List<String> subs = fusionSubfolders(modsOpt.isSelected(), configOpt.isSelected(),
                    packsOpt.isSelected(), savesOpt.isSelected());
            LauncherInstance baseInst = pool.get(b);
            LauncherInstance donorInst = pool.get(d);
            conflictLabel.setText("Analyzing\u2026");
            appContext.launchService.getBackgroundExecutor().execute(() -> {
                int conflicts = countConflictsAll(Path.of(baseInst.gameDirectory),
                        Path.of(donorInst.gameDirectory), subs);
                Platform.runLater(() -> conflictLabel.setText(
                        "Conflicts: " + conflicts + " file(s) exist in both with different contents. "
                                + (donorWinsOpt.isSelected()
                                        ? "Donor versions will win."
                                        : "Base versions will be kept; donor-only files are still copied.")));
            });
        });

        Label error = new Label();
        error.setStyle("-fx-text-fill: #ff8a7a; -fx-font-size: 12.5px;");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        Label titleLabel = new Label("Fuse instances");
        titleLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label subtitle = new Label("Start from the Base instance, then overlay selected folders from the Donor. "
                + "Both originals stay untouched; the result is a new instance you can edit or delete freely.");
        subtitle.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        subtitle.setWrapText(true);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(11);
        grid.add(styledLabel("Base", "-fx-text-fill: #b3a6e0; -fx-font-size: 12px; -fx-font-weight: bold;"), 0, 0);
        grid.add(baseBox, 1, 0);
        grid.add(styledLabel("Donor", "-fx-text-fill: #b3a6e0; -fx-font-size: 12px; -fx-font-weight: bold;"), 0, 1);
        grid.add(donorBox, 1, 1);
        grid.add(styledLabel("New name", "-fx-text-fill: #b3a6e0; -fx-font-size: 12px; -fx-font-weight: bold;"), 0, 2);
        grid.add(nameField, 1, 2);

        VBox options = new VBox(7, modsOpt, configOpt, packsOpt, savesOpt, settingsOpt, donorWinsOpt);
        HBox conflictRow = new HBox(10, analyzeBtn, conflictLabel);
        conflictRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(conflictLabel, Priority.ALWAYS);
        conflictLabel.setMinWidth(1);

        VBox box = new VBox(13, titleLabel, subtitle, grid, options, conflictRow, error);
        box.setPadding(new Insets(20, 22, 20, 22));

        ButtonType okType = new ButtonType("Fuse instances", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Fuse instances");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setMinWidth(600);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.setResultConverter(bt -> bt);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);
        DialogStyler.style(dialog);
        dialog.setOnShown(e -> styleNativeButtons(dialog, okType));
        dialog.setOnCloseRequest(e -> {
            if (dialog.getResult() != okType) {
                return;
            }
            int b = baseBox.getSelectionModel().getSelectedIndex();
            int d = donorBox.getSelectionModel().getSelectedIndex();
            String fusedName = nameField.getText() == null ? "" : nameField.getText().trim();
            if (b < 0 || d < 0 || b == d) {
                error.setText("Pick two different instances: one Base and one Donor.");
                error.setVisible(true);
                error.setManaged(true);
                dialog.setResult(null);
                e.consume();
                return;
            }
            if (fusedName.isEmpty()) {
                error.setText("Give the fused instance a name.");
                error.setVisible(true);
                error.setManaged(true);
                dialog.setResult(null);
                e.consume();
                return;
            }
            List<String> subs = fusionSubfolders(modsOpt.isSelected(), configOpt.isSelected(),
                    packsOpt.isSelected(), savesOpt.isSelected());
            fuseInstancesAsync(pool.get(b), pool.get(d), fusedName, subs,
                    settingsOpt.isSelected(), donorWinsOpt.isSelected());
        });

        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
    }

    private static List<String> fusionSubfolders(boolean mods, boolean config, boolean packs, boolean saves) {
        List<String> subs = new ArrayList<>();
        if (mods) subs.add("mods");
        if (config) subs.add("config");
        if (packs) {
            subs.add("resourcepacks");
            subs.add("shaderpacks");
        }
        if (saves) subs.add("saves");
        return subs;
    }

    private void fuseInstancesAsync(LauncherInstance base, LauncherInstance donor, String fusedName,
                                    List<String> subs, boolean donorSettings, boolean donorWins) {
        setStatus("Fusing \u201c" + displayNameOf(base) + "\u201d + \u201c" + displayNameOf(donor) + "\u201d\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            LauncherInstance created = null;
            try {
                String versionId = donorSettings && donor.versionId != null && !donor.versionId.isBlank()
                        ? donor.versionId
                        : (base.versionId != null && !base.versionId.isBlank()
                                ? base.versionId : appContext.settings.defaultVersionId);
                int conflicts = countConflictsAll(Path.of(base.gameDirectory), Path.of(donor.gameDirectory), subs);
                created = InstanceManager.create(appContext.settings, fusedName, versionId, instances);
                Path target = Path.of(created.gameDirectory);
                InstanceManager.copyTree(Path.of(base.gameDirectory), target);
                int copied = 0;
                for (String sub : subs) {
                    copied += overlayFolder(Path.of(donor.gameDirectory).resolve(sub), target.resolve(sub), donorWins);
                }
                if (donorSettings) {
                    created.ramMbOverride = donor.ramMbOverride;
                    created.jvmArgsExtra = donor.jvmArgsExtra;
                    created.windowWidth = donor.windowWidth;
                    created.windowHeight = donor.windowHeight;
                    created.fullscreen = donor.fullscreen;
                    created.serverAddressAutoJoin = donor.serverAddressAutoJoin;
                    created.accountId = donor.accountId;
                } else {
                    created.ramMbOverride = base.ramMbOverride;
                    created.jvmArgsExtra = base.jvmArgsExtra;
                    created.windowWidth = base.windowWidth;
                    created.windowHeight = base.windowHeight;
                    created.fullscreen = base.fullscreen;
                    created.serverAddressAutoJoin = base.serverAddressAutoJoin;
                    created.accountId = base.accountId;
                }
                created.tags = base.tags == null ? null : new ArrayList<>(base.tags);
                created.notes = "Fused from \u201c" + displayNameOf(base) + "\u201d (base) + \u201c"
                        + displayNameOf(donor) + "\u201d (donor) on " + LocalDate.now()
                        + ". Conflicts: " + conflicts + " file(s) in both ("
                        + (donorWins ? "donor" : "base") + " won); " + copied + " donor file(s) copied.";
                InstanceManager.ensureFolder(created);
                final LauncherInstance toAdd = created;
                final int copiedFinal = copied;
                Platform.runLater(() -> {
                    instances.add(toAdd);
                    save();
                    sizeRequested.remove(toAdd.id);
                    setStatus("Fused instance \u201c" + toAdd.name + "\u201d created (" + copiedFinal + " donor files copied).");
                    render();
                });
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Fuse instances failed", e);
                if (created != null) {
                    try {
                        InstanceManager.deleteTree(Path.of(created.gameDirectory));
                    } catch (Exception ignored) {
                        // best-effort cleanup
                    }
                }
                setStatus("Fusion failed: " + e.getMessage());
            }
        });
    }

    /** Copies one donor subfolder over the target; existing files are kept unless donorWins. */
    private static int overlayFolder(Path srcDir, Path dstDir, boolean donorWins) throws IOException {
        if (!Files.isDirectory(srcDir)) return 0;
        int copied = 0;
        try (Stream<Path> walk = Files.walk(srcDir)) {
            for (Path p : walk.toList()) {
                if (Files.isDirectory(p)) continue;
                Path dst = dstDir.resolve(srcDir.relativize(p));
                if (Files.exists(dst) && !donorWins) continue;
                if (dst.getParent() != null) Files.createDirectories(dst.getParent());
                Files.copy(p, dst, StandardCopyOption.REPLACE_EXISTING);
                copied++;
            }
        }
        return copied;
    }

    /** Files present under the same relative path in both roots (across subs) with different sizes. */
    private static int countConflictsAll(Path baseDir, Path donorDir, List<String> subs) {
        int conflicts = 0;
        for (String sub : subs) {
            Map<String, Long> baseFiles = relativeSizes(baseDir.resolve(sub));
            Map<String, Long> donorFiles = relativeSizes(donorDir.resolve(sub));
            for (Map.Entry<String, Long> e : donorFiles.entrySet()) {
                Long baseSize = baseFiles.get(e.getKey());
                if (baseSize != null && baseSize.longValue() != e.getValue().longValue()) conflicts++;
            }
        }
        return conflicts;
    }

    private static Map<String, Long> relativeSizes(Path dir) {
        Map<String, Long> out = new HashMap<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.toList()) {
                if (Files.isRegularFile(p)) {
                    out.put(dir.relativize(p).toString().replace('\\', '/'), safeFileSize(p));
                }
            }
        } catch (IOException ignored) {
            // cosmetic count only
        }
        return out;
    }

    private static String instanceChoiceLabel(LauncherInstance inst) {
        String version = inst.versionId == null || inst.versionId.isBlank() ? "no version" : inst.versionId;
        return displayNameOf(inst) + "  (" + version + ")";
    }

    private static String displayNameOf(LauncherInstance inst) {
        return inst == null || inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name;
    }

    // ------------------------------------------------------------------ daily seed challenge

    /** Today's deterministic seed: same for everyone, changes at midnight local time. */
    private static long dailySeed(LocalDate date) {
        long x = date.toEpochDay() * 0x9E3779B97F4A7C15L;
        x ^= x >>> 33;
        x *= 0xFF51AFD7ED558CCDL;
        x ^= x >>> 33;
        return x;
    }

    private LauncherInstance findInstanceById(String id) {
        if (id == null) return null;
        for (LauncherInstance inst : instances) {
            if (id.equals(inst.id)) return inst;
        }
        return null;
    }

    private LauncherInstance createDailyChallengeInstance() throws IOException {
        LauncherSettings settings = appContext.settings;
        String todayStr = LocalDate.now().toString();
        long seed = dailySeed(LocalDate.now());
        LauncherInstance created = InstanceManager.create(settings, "Daily Challenge",
                settings.defaultVersionId, instances);
        created.tags = new ArrayList<>(List.of("Daily Challenge"));
        created.notes = "Daily Seed Challenge " + todayStr + "\nSeed: " + seed
                + "\nCreate a new world with this seed, play at least 10 minutes and take a "
                + "screenshot (F2), then claim it from Instances \u2192 Daily Challenge.";
        instances.add(created);
        save();
        settings.dailyChallengeDate = todayStr;
        settings.dailyChallengeInstanceId = created.id;
        settings.dailyChallengeBaselineSeconds = created.playtimeSeconds;
        settings.dailyChallengeBaselineShots = 0;
        settings.dailyChallengeClaimed = false;
        appContext.settingsRepository.save(settings);
        sizeRequested.remove(created.id);
        return created;
    }

    private void showDailyChallengeDialog() {
        if (dialogOpen) {
            return;
        }
        if (mcDir() == null) {
            setStatus("Set a Minecraft directory in Settings first.");
            return;
        }
        LauncherSettings settings = appContext.settings;
        LocalDate today = LocalDate.now();
        String todayStr = today.toString();
        boolean isTodays = todayStr.equals(settings.dailyChallengeDate);
        LauncherInstance challengeInst = isTodays ? findInstanceById(settings.dailyChallengeInstanceId) : null;
        boolean claimed = isTodays && settings.dailyChallengeClaimed;
        long seed = dailySeed(today);

        final String ghostStyle = "-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 12.5px; -fx-padding: 8 14 8 14; -fx-cursor: hand;";

        Label titleLabel = new Label("Daily Seed Challenge");
        titleLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Label dateLabel = new Label(todayStr + "  \u00b7  today's seed (same for everyone today):");
        dateLabel.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        TextField seedField = new TextField(String.valueOf(seed));
        seedField.setEditable(false);
        seedField.setStyle("-fx-background-color: #1d1740; -fx-control-inner-background: #1d1740;"
                + " -fx-border-color: #372b66; -fx-border-radius: 8; -fx-background-radius: 8;"
                + " -fx-text-fill: #efeaff; -fx-font-size: 15px; -fx-font-weight: bold; -fx-padding: 9 12 9 12;");
        Label howto = new Label("Create today's instance, press Play, start a new world with the seed "
                + "above, play at least 10 minutes and take a screenshot (F2). Come back here and claim it.");
        howto.setStyle("-fx-text-fill: #9d92cf; -fx-font-size: 12.5px;");
        howto.setWrapText(true);

        boolean created = challengeInst != null;
        boolean played = created
                && (challengeInst.playtimeSeconds - settings.dailyChallengeBaselineSeconds) >= 600;
        boolean shot = false;
        if (created) {
            try {
                shot = countFiles(Path.of(challengeInst.gameDirectory).resolve("screenshots"))
                        > settings.dailyChallengeBaselineShots;
            } catch (Exception ignored) {
                shot = false;
            }
        }
        Label checklist = new Label(
                (created ? "\u2713" : "\u2610") + " Challenge instance created"
                + "\n" + (played ? "\u2713" : "\u2610") + " Played at least 10 minutes"
                + "\n" + (shot ? "\u2713" : "\u2610") + " Screenshot taken (F2)"
                + "\n" + (claimed ? "\u2713" : "\u2610") + " Claimed");
        checklist.setStyle("-fx-text-fill: #cfc6f5; -fx-font-size: 13px;");

        Button createBtn = new Button("Create today's instance");
        createBtn.setStyle("-fx-background-color: linear-gradient(to right, #7c5cff, #b44dff);"
                + " -fx-background-radius: 9; -fx-text-fill: white; -fx-font-weight: bold;"
                + " -fx-font-size: 13px; -fx-padding: 9 18 9 18; -fx-cursor: hand;");
        Button claimBtn = new Button(claimed ? "Completed!" : "Claim complete");
        claimBtn.setStyle(ghostStyle);
        claimBtn.setDisable(claimed || !(created && played && shot));
        HBox buttonsRow = new HBox(10, createBtn, claimBtn);
        if (created) {
            createBtn.setVisible(false);
            createBtn.setManaged(false);
        }

        VBox box = new VBox(13, titleLabel, dateLabel, seedField, howto, checklist, buttonsRow);
        box.setPadding(new Insets(20, 22, 20, 22));

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Daily Challenge");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setMinWidth(520);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(dialog);
        dialog.setOnShown(e -> {
            Node closeNode = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
            if (closeNode != null) closeNode.setStyle(NATIVE_OK_STYLE);
        });

        createBtn.setOnAction(e -> {
            try {
                createDailyChallengeInstance();
                setStatus("Daily Challenge instance created with today's seed in its notes. Press Play on it!");
                render();
                dialog.setResult(null);
                dialog.close();
                Platform.runLater(this::showDailyChallengeDialog);
            } catch (IOException ex) {
                setStatus("Could not create the challenge instance: " + ex.getMessage());
            }
        });
        claimBtn.setOnAction(e -> {
            settings.dailyChallengeClaimed = true;
            appContext.settingsRepository.save(settings);
            claimBtn.setText("Completed!");
            claimBtn.setDisable(true);
            setStatus("Daily Challenge complete \u2014 nice run! A new seed lands tomorrow.");
        });

        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
    }

    // ------------------------------------------------------------------ crash doctor

    private void analyzeCrash(LauncherInstance inst) {
        setStatus("Crash Doctor is reading the logs\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                Path gameDir = Path.of(inst.gameDirectory);
                var found = CrashReportLocator.find(gameDir, 0L);
                LauncherSettings settings = appContext.settings;
                Path mcRoot = settings.minecraftDirectory == null || settings.minecraftDirectory.isBlank()
                        ? gameDir : Path.of(settings.minecraftDirectory);
                Integer required = null;
                String loader = null;
                try {
                    required = DiagnosticsSupport.requiredJava(mcRoot, inst.versionId);
                } catch (Exception ignored) { }
                try {
                    loader = DiagnosticsSupport.loaderOf(inst.versionId);
                } catch (Exception ignored) { }
                int ramMb = inst.ramMbOverride != null ? inst.ramMbOverride : settings.maxRamMb;
                List<String> modNames = new ArrayList<>();
                for (Path p : InstanceManager.modFiles(inst)) {
                    modNames.add(p.getFileName().toString());
                }
                var input = new CrashAnalyzer.Input(-1, inst.versionId, loader, null, required, ramMb,
                        com.astrolauncher.util.MemoryAdvisor.totalSystemMb(), List.of(),
                        found.crashReport(), found.latestLog(), modNames);
                CrashAnalyzer.Report report = CrashAnalyzer.analyze(input);
                String combined = (found.crashReport() == null ? "" : found.crashReport())
                        + "\n" + (found.latestLog() == null ? "" : found.latestLog());
                List<JarSuspect> jarSuspects = jarScanSuspects(inst, combined);
                Path crashFile = found.crashReportFile();
                Platform.runLater(() -> showDoctorDialog(inst, report, jarSuspects, crashFile));
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Crash Doctor analysis failed", e);
                setStatus("Crash Doctor failed: " + e.getMessage());
            }
        });
    }

    private record JarSuspect(String fileName, String reason) { }

    /** If the log names a missing class, find which enabled mod jar actually provides it. */
    private static List<JarSuspect> jarScanSuspects(LauncherInstance inst, String combinedText) {
        List<JarSuspect> out = new ArrayList<>();
        if (combinedText == null || combinedText.isBlank()) return out;
        Set<String> classes = new LinkedHashSet<>();
        Matcher m = Pattern.compile("(?:NoClassDefFoundError|ClassNotFoundException)[:\\s]+([\\w.$]+)")
                .matcher(combinedText);
        while (m.find()) {
            classes.add(m.group(1));
        }
        if (classes.isEmpty()) return out;
        for (Path mod : InstanceManager.modFiles(inst)) {
            String fileName = mod.getFileName().toString();
            if (!fileName.toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
            try (ZipFile zf = new ZipFile(mod.toFile())) {
                for (String cls : classes) {
                    String entry = cls.replace('.', '/') + ".class";
                    if (zf.getEntry(entry) != null) {
                        out.add(new JarSuspect(fileName, "provides the missing class " + cls));
                    }
                }
            } catch (Exception ignored) {
                // unreadable jar: skip it
            }
        }
        return out;
    }

    private static Path findModFile(LauncherInstance inst, String suspect) {
        if (suspect == null || suspect.isBlank()) return null;
        String needle = suspect.trim().toLowerCase(Locale.ROOT);
        for (Path mod : InstanceManager.modFiles(inst)) {
            String fileName = mod.getFileName().toString();
            String lower = fileName.toLowerCase(Locale.ROOT);
            String base = lower.endsWith(".disabled")
                    ? lower.substring(0, lower.length() - ".disabled".length()) : lower;
            if (lower.equals(needle) || base.equals(needle) || base.contains(needle) || needle.contains(base)) {
                return mod;
            }
        }
        return null;
    }

    /**
     * Doctor results over the Details dialog (stacked modal; deliberately does not touch
     * dialogOpen, which the Details dialog owns). Suspects get one-click disable buttons.
     */
    private void showDoctorDialog(LauncherInstance inst, CrashAnalyzer.Report report,
                                  List<JarSuspect> jarSuspects, Path crashFile) {
        final String ghostStyle = "-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 12px; -fx-padding: 7 13 7 13; -fx-cursor: hand;";
        final String hintStyle = "-fx-text-fill: #8f84bd; -fx-font-size: 12px;";

        Label titleLabel = new Label("Crash Doctor \u2014 " + displayNameOf(inst));
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Button copyBtn = new Button("Copy full report");
        copyBtn.setStyle(ghostStyle);
        copyBtn.setOnAction(e -> {
            StringBuilder sb = new StringBuilder(report.toText());
            if (!jarSuspects.isEmpty()) {
                sb.append("\nMissing-class jar scan\n");
                for (JarSuspect js : jarSuspects) {
                    sb.append("- ").append(js.fileName()).append(": ").append(js.reason()).append('\n');
                }
            }
            setStatus(ShareCards.copyText(sb.toString())
                    ? "Crash report copied \u2014 paste it to Discord support or a friend."
                    : "Clipboard unavailable here.");
        });
        HBox headerRow = new HBox(10, titleLabel, spring(), copyBtn);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(titleLabel, Priority.ALWAYS);
        titleLabel.setMinWidth(1);

        VBox findingsBox = new VBox(10);
        if (report.findings().isEmpty()) {
            Label none = new Label("No known cause was recognised in the latest log/crash report. "
                    + "The suspected mods below (if any) are still worth checking, and the full "
                    + "report can be copied for support.");
            none.setStyle(hintStyle);
            none.setWrapText(true);
            findingsBox.getChildren().add(none);
        }
        for (CrashAnalyzer.Finding f : report.findings()) {
            Label heading = new Label(f.title()
                    + (f.confidence() == CrashAnalyzer.Confidence.LIKELY ? "  [likely]" : "  [possible]"));
            heading.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
            Label explanation = new Label(f.explanation());
            explanation.setStyle("-fx-text-fill: #cfc6f5; -fx-font-size: 12.5px;");
            explanation.setWrapText(true);
            VBox findingBox = new VBox(4, heading, explanation);
            for (String action : f.actions()) {
                Label a = new Label("\u2022  " + action);
                a.setStyle(hintStyle);
                a.setWrapText(true);
                findingBox.getChildren().add(a);
            }
            findingsBox.getChildren().add(findingBox);
        }

        // Suspect mods: from the analyzer findings + the missing-class jar scan.
        LinkedHashSet<String> suspectNames = new LinkedHashSet<>();
        for (CrashAnalyzer.Finding f : report.findings()) {
            suspectNames.addAll(f.suspectedMods());
        }
        Label suspectsTitle = new Label("Suspected mods");
        suspectsTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #efe6ff;");
        VBox suspectsBox = new VBox(7);
        if (suspectNames.isEmpty() && jarSuspects.isEmpty()) {
            Label none = new Label("Nothing specific was blamed. Try updating your mods, or disable "
                    + "half of them and re-launch (binary search) to isolate the culprit.");
            none.setStyle(hintStyle);
            none.setWrapText(true);
            suspectsBox.getChildren().add(none);
        }
        for (String suspect : suspectNames) {
            suspectsBox.getChildren().add(doctorSuspectRow(inst, suspect, null, ghostStyle, hintStyle));
        }
        for (JarSuspect js : jarSuspects) {
            suspectsBox.getChildren().add(doctorSuspectRow(inst, js.fileName(), js.reason(), ghostStyle, hintStyle));
        }

        VBox inner = new VBox(13, headerRow, findingsBox, suspectsTitle, suspectsBox);
        if (crashFile != null) {
            Label crashLabel = new Label("Crash report: " + crashFile.getFileName());
            crashLabel.setStyle("-fx-text-fill: #6f6699; -fx-font-size: 11px;");
            inner.getChildren().add(crashLabel);
        }
        inner.setPadding(new Insets(18));
        ScrollPane scroll = new ScrollPane(inner);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(520);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Crash Doctor");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().setMinWidth(620);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(dialog);
        dialog.setOnShown(e -> {
            Node closeNode = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
            if (closeNode != null) closeNode.setStyle(NATIVE_OK_STYLE);
        });
        dialog.showAndWait();
    }

    private HBox doctorSuspectRow(LauncherInstance inst, String suspect, String reason,
                                  String ghostStyle, String hintStyle) {
        Path modFile = findModFile(inst, suspect);
        String labelText = modFile != null ? modFile.getFileName().toString() : suspect;
        if (reason != null && !reason.isBlank()) {
            labelText += "  \u2014  " + reason;
        }
        Label name = new Label(labelText);
        name.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 12.5px;");
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setMinWidth(1);
        name.setWrapText(true);

        Button disableBtn = new Button("Disable");
        disableBtn.setStyle(ghostStyle);
        boolean enabled = modFile != null && InstanceManager.isModEnabled(modFile);
        if (modFile == null) {
            disableBtn.setText("Not a file");
            disableBtn.setDisable(true);
        } else if (!enabled) {
            disableBtn.setText("Disabled");
            disableBtn.setDisable(true);
        }
        final Path target = modFile;
        disableBtn.setOnAction(e -> {
            if (target == null) return;
            try {
                InstanceManager.setModEnabled(target, false);
                disableBtn.setText("Disabled");
                disableBtn.setDisable(true);
                setStatus("Disabled " + target.getFileName() + ". Re-launch the instance to test.");
            } catch (IOException ex) {
                setStatus("Could not disable " + target.getFileName() + ": " + ex.getMessage());
            }
        });
        HBox row = new HBox(8, name, disableBtn);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    // ------------------------------------------------------------------ party sync + time machine helpers

    private static String partyStatusText(LauncherInstance inst) {
        if (inst.partyId == null || inst.partyId.isBlank()) {
            return "Not in a party. Start one, then Share code sends friends this exact setup \u2014 "
                    + "a newer code from you updates their copy in place.";
        }
        String shortId = inst.partyId.length() > 8 ? inst.partyId.substring(0, 8) : inst.partyId;
        return "Party " + shortId + " \u00b7 v" + inst.partyVersion
                + " \u2014 friends importing your code join this setup and get future updates in place.";
    }

    /** Manual Time Machine snapshot (mods/saves/config only) into .astro/timeline. */
    private void snapshotInstanceNow(LauncherInstance inst, Runnable whenDone) {
        setStatus("Taking a Time Machine snapshot of \u201c" + inst.name + "\u201d\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                Path root = Path.of(inst.gameDirectory);
                Path timelineDir = root.resolve(".astro").resolve("timeline");
                Files.createDirectories(timelineDir);
                String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
                String manifestJson = "{\"app\":\"AstroLauncher\",\"type\":\"timeline\",\"time\":"
                        + System.currentTimeMillis() + ",\"versionId\":\""
                        + (inst.versionId == null ? "" : inst.versionId.replace("\"", "")) + "\"}";
                InstanceManager.zipSubfolders(root, timelineDir.resolve("timeline-" + stamp + ".zip"),
                        manifestJson, "mods", "saves", "config");
                setStatus("Snapshot saved to the Time Machine.");
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Time Machine snapshot failed", e);
                setStatus("Snapshot failed: " + e.getMessage());
            }
            if (whenDone != null) Platform.runLater(whenDone);
        });
    }

    /** Restores a timeline snapshot over the current folders, keeping a full safety backup first. */
    private void restoreTimeline(LauncherInstance inst, Path zip, Runnable whenDone) {
        setStatus("Restoring Time Machine snapshot " + zip.getFileName() + "\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                Path root = Path.of(inst.gameDirectory);
                Path backupsDir = root.resolve(".astro").resolve("backups");
                Files.createDirectories(backupsDir);
                String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
                InstanceManager.zipFolder(root, backupsDir.resolve("pre-restore-" + stamp + ".zip"));
                InstanceManager.unzipFolder(zip, root);
                try {
                    Files.deleteIfExists(root.resolve("astro-timeline.json"));
                } catch (IOException ignored) {
                    // cosmetic manifest file
                }
                sizeRequested.remove(inst.id);
                sizeCache.remove(inst.id);
                Platform.runLater(() -> {
                    setStatus("Time Machine snapshot restored. A full safety backup was kept in Instance backups.");
                    render();
                    if (whenDone != null) whenDone.run();
                });
            } catch (Exception e) {
                AppLogger.get().error(TAG, "Time Machine restore failed", e);
                setStatus("Snapshot restore failed: " + e.getMessage());
            }
        });
    }

    private static List<Path> listTimeline(LauncherInstance inst) {
        List<Path> out = new ArrayList<>();
        try {
            Path dir = Path.of(inst.gameDirectory).resolve(".astro").resolve("timeline");
            if (!Files.isDirectory(dir)) return out;
            try (Stream<Path> entries = Files.list(dir)) {
                entries.filter(p -> Files.isRegularFile(p)
                                && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                        .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                        .forEach(out::add);
            }
        } catch (IOException ignored) {
            // cosmetic listing only
        }
        return out;
    }

    /** (Re)builds the Time Machine rows inside the details dialog. */
    private void refreshTimelineRows(LauncherInstance inst, VBox box, String ghostStyle) {
        box.getChildren().clear();
        final String hintStyle = "-fx-text-fill: #8f84bd; -fx-font-size: 12px;";
        List<Path> snaps = listTimeline(inst);
        if (snaps.isEmpty()) {
            Label none = new Label("No snapshots yet \u2014 one is taken automatically before every launch "
                    + "from this manager, or take one now.");
            none.setStyle(hintStyle);
            none.setWrapText(true);
            box.getChildren().add(none);
            return;
        }
        for (Path snap : snaps) {
            Label name = new Label(snap.getFileName().toString());
            name.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 12.5px;");
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMinWidth(1);
            Label size = new Label(formatSize(safeFileSize(snap)));
            size.setStyle(hintStyle);
            Button restoreBtn = smallButton("Restore");
            restoreBtn.setStyle(ghostStyle);
            restoreBtn.setOnAction(e -> restoreTimeline(inst, snap,
                    () -> refreshTimelineRows(inst, box, ghostStyle)));
            HBox row = new HBox(8, name, size, restoreBtn);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(row);
        }
    }

    // ------------------------------------------------------------------ details panel

    /** Full details for one instance: stats, mods with enable/disable toggles, worlds with
     *  sizes, the latest screenshot, a custom icon, and player notes. Native DialogPane
     *  Close button (the reliable close path), like the other instance dialogs. */
    private void showDetailsDialog(LauncherInstance inst) {
        if (dialogOpen) {
            return;
        }
        final String sectionStyle = "-fx-text-fill: #efe6ff; -fx-font-size: 14px; -fx-font-weight: bold;";
        final String hintStyle = "-fx-text-fill: #8f84bd; -fx-font-size: 12px;";
        final String ghostStyle = "-fx-background-color: #241b4d; -fx-border-color: #3d2f73;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #cfc6f5;"
                + " -fx-font-size: 12px; -fx-padding: 6 12 6 12; -fx-cursor: hand;";
        final String modStyleOn = "-fx-text-fill: #efeaff; -fx-font-size: 12.5px;";
        final String modStyleOff = "-fx-text-fill: #776da3; -fx-font-size: 12.5px; -fx-strikethrough: true;";
        final String fieldStyle = "-fx-background-color: #1d1740; -fx-control-inner-background: #1d1740;"
                + " -fx-border-color: #372b66; -fx-border-radius: 8; -fx-background-radius: 8;"
                + " -fx-text-fill: #efeaff; -fx-prompt-text-fill: #776da3; -fx-font-size: 13px;";

        String displayName = inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name;
        Label nameLabel = new Label(displayName);
        nameLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        Long size = sizeCache.get(inst.id);
        StringBuilder metaSb = new StringBuilder();
        metaSb.append(inst.versionId == null || inst.versionId.isBlank() ? "no version set" : inst.versionId);
        metaSb.append("  \u2022  ").append(size == null ? "measuring size\u2026" : formatSize(size));
        if (inst.playtimeSeconds > 0) metaSb.append("  \u2022  ").append(formatPlaytime(inst.playtimeSeconds));
        metaSb.append("  \u2022  ").append(inst.lastPlayedAtMs > 0
                ? "last played " + DAY_FMT.format(Instant.ofEpochMilli(inst.lastPlayedAtMs)) : "never played");
        Label metaLabel = new Label(metaSb.toString());
        metaLabel.getStyleClass().add("play-card-hint");
        VBox nameBox = new VBox(3, nameLabel, metaLabel);
        HBox.setHgrow(nameBox, Priority.ALWAYS);
        nameBox.setMinWidth(1);
        StackPane tileHolder = new StackPane(instanceTileNode(inst));
        HBox header = new HBox(14, tileHolder, nameBox);
        header.setAlignment(Pos.CENTER_LEFT);

        StringBuilder facts = new StringBuilder();
        facts.append("RAM: ").append(inst.ramMbOverride != null ? formatRam(inst.ramMbOverride) : "Settings");
        facts.append("    Window: ").append(inst.windowWidth).append("\u00d7").append(inst.windowHeight);
        if (inst.fullscreen) facts.append(" fullscreen");
        String acct = accountDisplay(inst);
        if (acct != null) facts.append("    Account: ").append(acct);
        if (inst.serverAddressAutoJoin != null && !inst.serverAddressAutoJoin.isBlank()) {
            facts.append("    Auto-join: ").append(inst.serverAddressAutoJoin);
        }
        if (inst.createdAtMs > 0) {
            facts.append("    Created: ").append(DAY_FMT.format(Instant.ofEpochMilli(inst.createdAtMs)));
        }
        Label factsLabel = new Label(facts.toString());
        factsLabel.setStyle(hintStyle);
        factsLabel.setWrapText(true);
        Label pathLabel = new Label(inst.gameDirectory == null ? "" : inst.gameDirectory);
        pathLabel.setStyle("-fx-text-fill: #6f6699; -fx-font-size: 11px;");
        pathLabel.setWrapText(true);

        // ---- mods with enable/disable toggles (.jar <-> .jar.disabled) ----
        List<Path> mods = InstanceManager.modFiles(inst);
        Label modsTitle = new Label("Mods");
        modsTitle.setStyle(sectionStyle);
        Label modsCount = new Label(mods.isEmpty() ? "none yet" : "(" + mods.size() + ")");
        modsCount.setStyle(hintStyle);
        HBox modsHeader = new HBox(6, modsTitle, modsCount);
        modsHeader.setAlignment(Pos.CENTER_LEFT);
        VBox modsBox = new VBox(6);
        modsBox.setPadding(new Insets(4));
        if (mods.isEmpty()) {
            Label none = new Label("No mods yet \u2014 drop .jar files into the instance's mods folder.");
            none.setStyle(hintStyle);
            modsBox.getChildren().add(none);
        } else {
            for (Path mod : mods) {
                boolean enabled = InstanceManager.isModEnabled(mod);
                CheckBox toggle = new CheckBox();
                toggle.setSelected(enabled);
                Label modName = new Label(mod.getFileName().toString());
                modName.setStyle(enabled ? modStyleOn : modStyleOff);
                HBox.setHgrow(modName, Priority.ALWAYS);
                modName.setMinWidth(1);
                Label modSize = new Label(formatSize(safeFileSize(mod)));
                modSize.setStyle(hintStyle);
                HBox row = new HBox(8, toggle, modName, modSize);
                row.setAlignment(Pos.CENTER_LEFT);
                final Path[] current = {mod};
                toggle.setOnAction(e -> {
                    boolean enable = toggle.isSelected();
                    try {
                        InstanceManager.setModEnabled(current[0], enable);
                        String fn = current[0].getFileName().toString();
                        String lower = fn.toLowerCase(Locale.ROOT);
                        String newName = enable
                                ? (lower.endsWith(".disabled")
                                        ? fn.substring(0, fn.length() - ".disabled".length()) : fn)
                                : fn + ".disabled";
                        current[0] = current[0].resolveSibling(newName);
                        modName.setStyle(enable ? modStyleOn : modStyleOff);
                        setStatus((enable ? "Enabled " : "Disabled ") + newName + ".");
                    } catch (IOException ex) {
                        toggle.setSelected(!enable);
                        setStatus("Could not toggle " + current[0].getFileName() + ": " + ex.getMessage());
                    }
                });
                modsBox.getChildren().add(row);
            }
        }
        ScrollPane modsScroll = new ScrollPane(modsBox);
        modsScroll.setFitToWidth(true);
        modsScroll.setMaxHeight(176);
        modsScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        // ---- worlds with sizes (measured in the background once shown) ----
        List<Path> worlds = new ArrayList<>();
        try {
            Path saves = Path.of(inst.gameDirectory).resolve("saves");
            if (Files.isDirectory(saves)) {
                try (Stream<Path> entries = Files.list(saves)) {
                    entries.filter(Files::isDirectory)
                            .sorted(Comparator.comparing(w -> w.getFileName().toString().toLowerCase(Locale.ROOT)))
                            .forEach(worlds::add);
                }
            }
        } catch (IOException ignored) {
            // cosmetic listing only
        }
        Label worldsTitle = new Label("Worlds");
        worldsTitle.setStyle(sectionStyle);
        Label worldsCount = new Label(worlds.isEmpty() ? "none yet" : "(" + worlds.size() + ")");
        worldsCount.setStyle(hintStyle);
        HBox worldsHeader = new HBox(6, worldsTitle, worldsCount);
        worldsHeader.setAlignment(Pos.CENTER_LEFT);
        VBox worldsBox = new VBox(6);
        worldsBox.setPadding(new Insets(4));
        Map<Path, Label> worldSizeLabels = new HashMap<>();
        if (worlds.isEmpty()) {
            Label none = new Label("No worlds yet \u2014 play once and your saves will appear here.");
            none.setStyle(hintStyle);
            worldsBox.getChildren().add(none);
        } else {
            for (Path world : worlds) {
                Label worldName = new Label(world.getFileName().toString());
                worldName.setStyle(modStyleOn);
                HBox.setHgrow(worldName, Priority.ALWAYS);
                worldName.setMinWidth(1);
                Label worldSize = new Label("measuring\u2026");
                worldSize.setStyle(hintStyle);
                worldSizeLabels.put(world, worldSize);
                HBox row = new HBox(8, worldName, worldSize);
                row.setAlignment(Pos.CENTER_LEFT);
                worldsBox.getChildren().add(row);
            }
        }
        ScrollPane worldsScroll = new ScrollPane(worldsBox);
        worldsScroll.setFitToWidth(true);
        worldsScroll.setMaxHeight(150);
        worldsScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        // ---- latest screenshot ----
        Label shotTitle = new Label("Latest screenshot");
        shotTitle.setStyle(sectionStyle);
        Button shotsBtn = smallButton("Open screenshots folder");
        shotsBtn.setStyle(ghostStyle);
        shotsBtn.setOnAction(e -> openSubfolder(inst, "screenshots"));
        HBox shotHeader = new HBox(10, shotTitle, spring(), shotsBtn);
        shotHeader.setAlignment(Pos.CENTER_LEFT);
        Path shot = latestScreenshot(inst);
        Node shotNode;
        if (shot == null) {
            Label none = new Label("No screenshots yet \u2014 press F2 in game and it will show up here.");
            none.setStyle(hintStyle);
            shotNode = none;
        } else {
            ImageView iv = new ImageView(new Image(shot.toUri().toString(), 640, 360, true, true));
            iv.setFitWidth(360);
            iv.setFitHeight(203);
            iv.setPreserveRatio(true);
            Rectangle clip = new Rectangle(360, 203);
            clip.setArcWidth(20);
            clip.setArcHeight(20);
            iv.setClip(clip);
            shotNode = iv;
        }

        // ---- custom icon ----
        Label iconTitle = new Label("Instance icon");
        iconTitle.setStyle(sectionStyle);
        Button chooseIconBtn = smallButton("Choose image\u2026");
        chooseIconBtn.setStyle(ghostStyle);
        Button removeIconBtn = smallButton("Remove");
        removeIconBtn.setStyle(ghostStyle);
        boolean hasIcon = inst.iconPath != null && !inst.iconPath.isBlank();
        removeIconBtn.setVisible(hasIcon);
        removeIconBtn.setManaged(hasIcon);
        HBox iconHeader = new HBox(10, iconTitle, spring(), chooseIconBtn, removeIconBtn);
        iconHeader.setAlignment(Pos.CENTER_LEFT);

        // ---- notes ----
        Label notesTitle = new Label("Notes");
        notesTitle.setStyle(sectionStyle);
        Button saveNotesBtn = smallButton("Save notes");
        saveNotesBtn.setStyle(ghostStyle);
        HBox notesHeader = new HBox(10, notesTitle, spring(), saveNotesBtn);
        notesHeader.setAlignment(Pos.CENTER_LEFT);
        TextArea notesArea = new TextArea(inst.notes == null ? "" : inst.notes);
        notesArea.setPromptText("Your own notes for this instance (kept in the launcher)\u2026");
        notesArea.setPrefRowCount(3);
        notesArea.setStyle(fieldStyle);

        // ---- tags ----
        Label tagsTitle = new Label("Tags");
        tagsTitle.setStyle(sectionStyle);
        Button saveTagsBtn = smallButton("Save tags");
        saveTagsBtn.setStyle(ghostStyle);
        HBox tagsHeader = new HBox(10, tagsTitle, spring(), saveTagsBtn);
        tagsHeader.setAlignment(Pos.CENTER_LEFT);
        TextField tagsField = new TextField(inst.tags == null ? "" : String.join(", ", inst.tags));
        tagsField.setPromptText("e.g. SMP, Modded, Hardcore (comma separated)");
        tagsField.setStyle("-fx-background-color: #1d1740; -fx-border-color: #372b66;"
                + " -fx-border-radius: 8; -fx-background-radius: 8; -fx-text-fill: #efeaff;"
                + " -fx-prompt-text-fill: #776da3; -fx-padding: 8 11 8 11; -fx-font-size: 13px;");

        // ---- per-instance backups ----
        Label backupsTitle = new Label("Instance backups");
        backupsTitle.setStyle(sectionStyle);
        Button backupNowBtn = smallButton("Back up now");
        backupNowBtn.setStyle(ghostStyle);
        HBox backupsHeader = new HBox(10, backupsTitle, spring(), backupNowBtn);
        backupsHeader.setAlignment(Pos.CENTER_LEFT);
        VBox backupsBox = new VBox(6);
        backupsBox.setPadding(new Insets(4));
        refreshBackupRows(inst, backupsBox, ghostStyle);

        // ---- party sync ----
        Label partyTitle = new Label("Party Sync");
        partyTitle.setStyle(sectionStyle);
        Button startPartyBtn = smallButton("Start party");
        startPartyBtn.setStyle(ghostStyle);
        Button bumpPartyBtn = smallButton("Publish update (v+1)");
        bumpPartyBtn.setStyle(ghostStyle);
        boolean inParty = inst.partyId != null && !inst.partyId.isBlank();
        startPartyBtn.setVisible(!inParty);
        startPartyBtn.setManaged(!inParty);
        bumpPartyBtn.setVisible(inParty);
        bumpPartyBtn.setManaged(inParty);
        HBox partyHeader = new HBox(10, partyTitle, spring(), startPartyBtn, bumpPartyBtn);
        partyHeader.setAlignment(Pos.CENTER_LEFT);
        Label partyLabel = new Label(partyStatusText(inst));
        partyLabel.setStyle(hintStyle);
        partyLabel.setWrapText(true);

        // ---- crash doctor ----
        Label doctorTitle = new Label("Crash Doctor");
        doctorTitle.setStyle(sectionStyle);
        Button doctorBtn = smallButton("Analyze latest crash");
        doctorBtn.setStyle(ghostStyle);
        doctorBtn.setOnAction(e -> analyzeCrash(inst));
        HBox doctorHeader = new HBox(10, doctorTitle, spring(), doctorBtn);
        doctorHeader.setAlignment(Pos.CENTER_LEFT);

        // ---- time machine ----
        Label timelineTitle = new Label("Time Machine");
        timelineTitle.setStyle(sectionStyle);
        Button snapshotNowBtn = smallButton("Snapshot now");
        snapshotNowBtn.setStyle(ghostStyle);
        HBox timelineHeader = new HBox(10, timelineTitle, spring(), snapshotNowBtn);
        timelineHeader.setAlignment(Pos.CENTER_LEFT);
        VBox timelineBox = new VBox(6);
        timelineBox.setPadding(new Insets(4));
        refreshTimelineRows(inst, timelineBox, ghostStyle);

        VBox body = new VBox(14, header, factsLabel, pathLabel, modsHeader, modsScroll,
                worldsHeader, worldsScroll, shotHeader, shotNode, iconHeader, notesHeader, notesArea,
                tagsHeader, tagsField, backupsHeader, backupsBox,
                partyHeader, partyLabel, doctorHeader, timelineHeader, timelineBox);
        body.setPadding(new Insets(18));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(560);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Instance details");
        if (content.getScene() != null) {
            dialog.initOwner(content.getScene().getWindow());
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(false);
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().setMinWidth(640);
        dialog.getDialogPane().setStyle("-fx-background-color: linear-gradient(to bottom right, #181233, #0d0a1f);"
                + " -fx-background-radius: 16; -fx-border-color: rgba(150,120,255,0.35); -fx-border-radius: 16;");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(dialog);

        saveTagsBtn.setOnAction(e -> {
            String raw = tagsField.getText() == null ? "" : tagsField.getText();
            LinkedHashSet<String> unique = new LinkedHashSet<>();
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) unique.add(t);
            }
            inst.tags = unique.isEmpty() ? null : new ArrayList<>(unique);
            save();
            render();
            setStatus(unique.isEmpty() ? "Tags cleared."
                    : "Tags saved: " + String.join(", ", unique) + ".");
        });
        backupNowBtn.setOnAction(e -> backupInstanceNow(inst,
                () -> refreshBackupRows(inst, backupsBox, ghostStyle)));

        startPartyBtn.setOnAction(e -> {
            inst.partyId = UUID.randomUUID().toString();
            inst.partyVersion = 1;
            save();
            partyLabel.setText(partyStatusText(inst));
            startPartyBtn.setVisible(false);
            startPartyBtn.setManaged(false);
            bumpPartyBtn.setVisible(true);
            bumpPartyBtn.setManaged(true);
            setStatus("Party started (v1). Use Share code to send it to your friends.");
        });
        bumpPartyBtn.setOnAction(e -> {
            inst.partyVersion++;
            save();
            partyLabel.setText(partyStatusText(inst));
            setStatus("Party updated to v" + inst.partyVersion
                    + ". Send the new share code so friends update in place.");
        });
        snapshotNowBtn.setOnAction(e -> snapshotInstanceNow(inst,
                () -> refreshTimelineRows(inst, timelineBox, ghostStyle)));

        chooseIconBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose an icon image");
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
            File picked = chooser.showOpenDialog(content.getScene() == null ? null : content.getScene().getWindow());
            if (picked == null) {
                return;
            }
            try {
                Path dir = Path.of(inst.gameDirectory).resolve(".astro");
                Files.createDirectories(dir);
                String pickedName = picked.getName().toLowerCase(Locale.ROOT);
                String ext = pickedName.contains(".") ? pickedName.substring(pickedName.lastIndexOf('.')) : ".png";
                Path dest = dir.resolve("icon" + ext);
                Files.copy(picked.toPath(), dest, StandardCopyOption.REPLACE_EXISTING);
                inst.iconPath = dest.toAbsolutePath().toString();
                save();
                tileHolder.getChildren().setAll(instanceTileNode(inst));
                removeIconBtn.setVisible(true);
                removeIconBtn.setManaged(true);
                render();
                setStatus("Icon updated for \u201c" + inst.name + "\u201d.");
            } catch (IOException ex) {
                setStatus("Could not use that icon: " + ex.getMessage());
            }
        });
        removeIconBtn.setOnAction(e -> {
            if (inst.iconPath == null || inst.iconPath.isBlank()) {
                return;
            }
            try {
                Files.deleteIfExists(Path.of(inst.iconPath));
            } catch (IOException ignored) {
                // best effort; the reference is cleared either way
            }
            inst.iconPath = null;
            save();
            tileHolder.getChildren().setAll(instanceTileNode(inst));
            removeIconBtn.setVisible(false);
            removeIconBtn.setManaged(false);
            render();
            setStatus("Icon removed.");
        });
        saveNotesBtn.setOnAction(e -> {
            String v = notesArea.getText() == null ? "" : notesArea.getText().trim();
            inst.notes = v.isEmpty() ? null : v;
            save();
            setStatus("Notes saved for \u201c" + inst.name + "\u201d.");
        });

        dialog.setOnShown(e -> {
            Node closeNode = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
            if (closeNode != null) closeNode.setStyle(NATIVE_OK_STYLE);
            computeWorldSizesAsync(worlds, worldSizeLabels);
        });

        AppLogger.get().info(TAG, "Opening instance details dialog");
        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
    }

    /** Measures each world folder in the background, then fills in size + last-touched labels. */
    private void computeWorldSizesAsync(List<Path> worlds, Map<Path, Label> labels) {
        if (worlds.isEmpty()) return;
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            Map<Path, String> results = new HashMap<>();
            for (Path world : worlds) {
                long bytes = 0;
                long modified = 0;
                try {
                    modified = Files.getLastModifiedTime(world).toMillis();
                    if (Files.isDirectory(world)) {
                        try (Stream<Path> walk = Files.walk(world)) {
                            bytes = walk.filter(Files::isRegularFile).mapToLong(InstancesPage::safeFileSize).sum();
                        }
                    }
                } catch (IOException ignored) {
                    // cosmetic measurement only
                }
                String text = formatSize(bytes);
                if (modified > 0) {
                    text += "  \u2022  touched " + DAY_FMT.format(Instant.ofEpochMilli(modified));
                }
                results.put(world, text);
            }
            Platform.runLater(() -> results.forEach((world, text) -> {
                Label label = labels.get(world);
                if (label != null) label.setText(text);
            }));
        });
    }

    /** Most recently modified screenshot image in the instance's screenshots folder, or null. */
    private static Path latestScreenshot(LauncherInstance inst) {
        try {
            Path dir = Path.of(inst.gameDirectory).resolve("screenshots");
            if (!Files.isDirectory(dir)) return null;
            Path best = null;
            long bestMs = -1;
            try (Stream<Path> entries = Files.list(dir)) {
                for (Path f : entries.filter(Files::isRegularFile).toList()) {
                    String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!(n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                            || n.endsWith(".gif") || n.endsWith(".bmp"))) {
                        continue;
                    }
                    long ms = Files.getLastModifiedTime(f).toMillis();
                    if (ms > bestMs) {
                        bestMs = ms;
                        best = f;
                    }
                }
            }
            return best;
        } catch (IOException e) {
            return null;
        }
    }

    private static long safeFileSize(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0L;
        }
    }

    // ------------------------------------------------------------------ create / edit dialog

    private void showInstanceDialog(LauncherInstance editing) {
        boolean isNew = editing == null;
        if (dialogOpen) {
            return; // a dialog is already up; never stack a second identical one
        }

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

        ButtonType okType = new ButtonType(isNew ? "Create instance" : "Save changes",
                ButtonBar.ButtonData.OK_DONE);

        VBox contentBox = new VBox(15, headerRow, grid, hint, dialogError);
        contentBox.setPadding(new Insets(20, 22, 20, 22));

        Dialog<ButtonType> dialog = new Dialog<>();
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
        // Native DialogPane buttons, like every other dialog in the app. The previous
        // hand-made footer buttons called dialog.close() directly and never closed on
        // Windows \u2014 Cancel, the \u2715 and Esc all appeared dead. Validation now happens in
        // the close-request handler, which can veto the close and keep the dialog open.
        dialog.setResultConverter(bt -> bt);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);
        DialogStyler.style(dialog);
        closeBtn.setOnAction(e -> fireCancel(dialog));
        dialog.setOnShown(e -> {
            styleNativeButtons(dialog, okType);
            nameField.requestFocus();
        });
        dialog.setOnCloseRequest(e -> {
            if (dialog.getResult() != okType) {
                return; // Cancel / Esc / window X: close without saving
            }
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            String version = versionBox.getValue() == null ? "" : versionBox.getValue().trim();
            if (name.isEmpty()) {
                showError.accept("Give the instance a name first.");
                dialog.setResult(null);
                e.consume();
                return;
            }
            if (version.isEmpty()) {
                showError.accept("Pick or type a Minecraft version for this instance.");
                dialog.setResult(null);
                e.consume();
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
                    dialog.setResult(null);
                    e.consume();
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
                    dialog.setResult(null);
                    e.consume();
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
                    dialog.setResult(null);
                    e.consume();
                    return;
                }
            } else {
                editing.name = name;
                applyDialogFields(editing, name, version, ram, jvmField, widthField, heightField,
                        fullscreenBox, serverField, chosenAccountId);
                save();
                setStatus("Saved \u201c" + editing.name + "\u201d.");
            }
            render();
        });
        AppLogger.get().info(TAG, "Opening instance dialog");
        dialogOpen = true;
        try {
            dialog.showAndWait();
        } finally {
            dialogOpen = false;
        }
        AppLogger.get().info(TAG, "Instance dialog closed");
    }

    /** Fires the native Cancel button so the dialog closes through DialogPane's own path. */
    private static void fireCancel(Dialog<?> dialog) {
        Node b = dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        if (b instanceof Button btn) {
            btn.fire();
        } else {
            dialog.close();
        }
    }

    /** Premium inline styling for the native DialogPane OK/Cancel buttons. */
    private static void styleNativeButtons(Dialog<ButtonType> dialog, ButtonType okType) {
        Node ok = dialog.getDialogPane().lookupButton(okType);
        if (ok != null) ok.setStyle(NATIVE_OK_STYLE);
        Node cancel = dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        if (cancel != null) cancel.setStyle(NATIVE_CANCEL_STYLE);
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
