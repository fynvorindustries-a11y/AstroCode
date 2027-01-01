package com.astrolauncher.ui.pages;

import com.astrolauncher.javamgmt.JavaDetectionService;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.JavaInstallation;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.util.PathResolver;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class SettingsPage {

    private static final String TAG = "SettingsPage";
    private final LauncherSettings settings;
    private final SettingsRepository repository;
    private final com.astrolauncher.ui.AppContext appContext; // for rebuilding MicrosoftAuthService
    // Memory controls, shared so Low-End Mode (Advanced card) can adjust them live.
    private Slider maxRamSlider;
    private Label maxRamLabelRef;
    private Runnable ramHintRefresh;
    private final Executor bg = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "settings-bg"); t.setDaemon(true); return t;
    });

    public SettingsPage(LauncherSettings settings, SettingsRepository repository,
                        com.astrolauncher.ui.AppContext appContext) {
        this.settings = settings;
        this.repository = repository;
        this.appContext = appContext;
    }

    public VBox build() {
        VBox root = new VBox(24);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(32));

        // Three short groups instead of one long scroll.
        VBox game     = new VBox(16, buildMinecraftSection(), buildJavaSection());
        VBox launcher = new VBox(16, buildAppearanceSection(), buildDownloadsSection(), buildUpdatesSection());
        VBox advanced = new VBox(16, buildAdvancedSection(), buildHealthSection());

        VBox shown = new VBox(game);
        ToggleGroup group = new ToggleGroup();
        HBox tabs = new HBox();
        tabs.getStyleClass().add("av-tabs");
        tabs.setMaxWidth(Region.USE_PREF_SIZE);
        tabs.getChildren().addAll(tab("Game", game, shown, group), tab("Launcher", launcher, shown, group),
                tab("Advanced", advanced, shown, group));
        group.selectToggle(group.getToggles().get(0));
        group.selectedToggleProperty().addListener((o, was, now) -> {
            if (now == null && was != null) was.setSelected(true);   // keep one tab selected
        });

        // First-run banner if directory is not set
        root.getChildren().addAll(new com.astrolauncher.ui.kit.PageHeader("Settings", "Changes are saved automatically unless a button says otherwise."),
                buildFirstRunBanner(), tabs, shown);
        return root;
    }

    private static ToggleButton tab(String text, VBox pane, VBox shown, ToggleGroup group) {
        ToggleButton b = new ToggleButton(text);
        b.getStyleClass().add("av-tab");
        b.setToggleGroup(group);
        b.setOnAction(e -> shown.getChildren().setAll(pane));
        return b;
    }

    // ─── Updates section ────────────────────────────────────────────────────

    private VBox buildUpdatesSection() {
        VBox section = sectionBox("Updates");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);

        CheckBox autoCheck = new CheckBox("Check for updates on startup");
        autoCheck.setSelected(settings.checkForUpdatesOnStartup);
        autoCheck.selectedProperty().addListener((obs, ov, nv) -> { settings.checkForUpdatesOnStartup = nv; persist(); });

        Label version = new Label("Current version: v" + com.astrolauncher.update.AppVersion.CURRENT);
        version.getStyleClass().add("av-version-label");

        Label statusLabel = new Label();
        statusLabel.getStyleClass().add("about-mirror-note");
        statusLabel.setWrapText(true);

        Button checkNow = new Button("Check for updates now");
        checkNow.getStyleClass().add("secondary-button");
        checkNow.setOnAction(e -> {
            checkNow.setDisable(true);
            statusLabel.setText("Checking\u2026");
            appContext.updateChecker.checkForUpdate().whenComplete((maybeUpdate, err) ->
                    Platform.runLater(() -> {
                        checkNow.setDisable(false);
                        if (err != null) {
                            statusLabel.setText("Couldn't check for updates: " + err.getMessage());
                        } else if (maybeUpdate.isEmpty()) {
                            statusLabel.setText("You're up to date.");
                        } else {
                            statusLabel.setText(maybeUpdate.get().displayName
                                    + " is available \u2014 use the update bar at the bottom of the screen to install it.");
                        }
                    }));
        });

        if (settings.skippedUpdateVersion != null && !settings.skippedUpdateVersion.isBlank()) {
            Button forgetSkip = new Button("Clear skipped version (" + settings.skippedUpdateVersion + ")");
            forgetSkip.getStyleClass().add("secondary-button");
            forgetSkip.setOnAction(e -> {
                settings.skippedUpdateVersion = null;
                persist();
                forgetSkip.setDisable(true);
                forgetSkip.setText("Cleared");
            });
            grid.add(forgetSkip, 0, 3, 2, 1);
        }

        grid.add(autoCheck, 0, 0, 2, 1);
        grid.add(version, 0, 1, 2, 1);
        grid.add(new HBox(10, checkNow, statusLabel), 0, 2, 2, 1);
        section.getChildren().add(grid);
        return section;
    }

    // ─── First-run banner ───────────────────────────────────────────────────

    private VBox buildFirstRunBanner() {
        boolean needsSetup = settings.minecraftDirectory == null || settings.minecraftDirectory.isBlank();
        VBox banner = new VBox(10);
        banner.setPadding(new Insets(16));
        banner.setStyle("-fx-background-color: rgba(91,95,240,0.15); -fx-background-radius: 0;");

        if (!needsSetup) {
            banner.setVisible(false);
            banner.setManaged(false);
            return banner;
        }

        Label heading = new Label("Welcome to Astro — let's get set up");
        heading.getStyleClass().add("section-header");

        Label info = new Label(
                "1. Set your Minecraft directory below (or click 'Use default' to use .astrolauncher in your AppData).\n" +
                "2. Sign in on the Accounts page with Microsoft or your Astro ID.\n" +
                "3. Go to Play, pick a Minecraft version, and hit Play.");
        info.setWrapText(true);
        info.getStyleClass().add("page-subtitle");

        Button useDefault = new Button("Use default (.astrolauncher)");
        useDefault.getStyleClass().add("play-button");
        useDefault.setStyle("-fx-padding: 8 20 8 20;");
        useDefault.setOnAction(e -> {
            String defaultDir = PathResolver.defaultMinecraftDir().toString();
            settings.minecraftDirectory = defaultDir;
            persist();
            try { Files.createDirectories(Path.of(defaultDir)); } catch (IOException ignored) {}
            banner.setVisible(false);
            banner.setManaged(false);
        });

        banner.getChildren().addAll(heading, info, useDefault);
        return banner;
    }

    // ─── Minecraft section ──────────────────────────────────────────────────

    private VBox buildMinecraftSection() {
        VBox section = sectionBox("Minecraft");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);

        TextField mcDirField = new TextField(settings.minecraftDirectory != null ? settings.minecraftDirectory : "");
        mcDirField.setPrefWidth(380);
        mcDirField.setPromptText("e.g. C:\\Users\\You\\AppData\\Roaming\\.astrolauncher");
        mcDirField.focusedProperty().addListener((obs, was, isNow) -> {
            if (!isNow && !mcDirField.getText().equals(settings.minecraftDirectory)) {
                settings.minecraftDirectory = mcDirField.getText().trim();
                persist();
            }
        });

        Button browseMc = new Button("Browse…");
        browseMc.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Select Minecraft / Astro Directory");
            String cur = mcDirField.getText();
            File curFile = cur.isBlank() ? null : new File(cur);
            if (curFile != null && curFile.isDirectory()) chooser.setInitialDirectory(curFile);
            File chosen = chooser.showDialog(mcDirField.getScene().getWindow());
            if (chosen != null) {
                mcDirField.setText(chosen.getAbsolutePath());
                settings.minecraftDirectory = chosen.getAbsolutePath();
                persist();
            }
        });

        Button useDefault = new Button("Use default");
        useDefault.setOnAction(e -> {
            String def = PathResolver.defaultMinecraftDir().toString();
            mcDirField.setText(def);
            settings.minecraftDirectory = def;
            persist();
            try { Files.createDirectories(Path.of(def)); } catch (IOException ex) {
                AppLogger.get().warn(TAG, "Could not create default MC dir: " + ex.getMessage());
            }
        });

        // ── Memory: one slider, sized to this PC. The starting heap is derived automatically. ──
        final int sysMb = com.astrolauncher.util.MemoryAdvisor.totalSystemMb();
        final int sliderMax = com.astrolauncher.util.MemoryAdvisor.sliderMaxMb();
        final int recommended = com.astrolauncher.util.MemoryAdvisor.recommendedMaxMb();
        final int highMb = com.astrolauncher.util.MemoryAdvisor.highThresholdMb();

        Slider maxRam = new Slider(1024, sliderMax, Math.max(1024, Math.min(settings.maxRamMb, sliderMax)));
        maxRam.setMajorTickUnit(1024);
        maxRam.setMinorTickCount(3);       // a tick every 256 MB
        maxRam.setSnapToTicks(true);
        maxRam.setBlockIncrement(256);
        maxRam.setPrefWidth(320);
        maxRam.setMaxWidth(420);

        Label maxRamLabel = new Label(com.astrolauncher.util.MemoryAdvisor.format(settings.maxRamMb));
        maxRamLabel.setMinWidth(70);
        Label ramHint = new Label();
        ramHint.setWrapText(true);
        ramHint.getStyleClass().add("play-card-hint");

        Runnable refreshHint = () -> {
            int mb = settings.maxRamMb;
            String base = "Your PC has " + com.astrolauncher.util.MemoryAdvisor.format(sysMb)
                    + ". Recommended: " + com.astrolauncher.util.MemoryAdvisor.format(recommended)
                    + " (4\u20136 GB for most modpacks). The starting memory is set automatically.";
            if (mb > highMb) {
                ramHint.setText("\u26A0 That's more than 75% of your RAM \u2014 Windows and other apps may slow down. " + base);
            } else if (mb < 2048) {
                ramHint.setText("\u26A0 Under 2 GB can cause crashes or lag with mods. " + base);
            } else {
                ramHint.setText(base);
            }
        };
        refreshHint.run();

        maxRam.valueProperty().addListener((obs, ov, nv) -> {
            int mb = com.astrolauncher.util.MemoryAdvisor.roundDown(nv.intValue());
            if (mb == settings.maxRamMb) return;
            maxRamLabel.setText(com.astrolauncher.util.MemoryAdvisor.format(mb));
            settings.maxRamMb = mb;
            refreshHint.run();
            persist();
        });

        maxRamSlider = maxRam;
        maxRamLabelRef = maxRamLabel;
        ramHintRefresh = refreshHint;

        Button recommendedBtn = new Button("Use recommended");
        recommendedBtn.getStyleClass().add("secondary-button");
        recommendedBtn.setOnAction(e -> maxRam.setValue(recommended));

        HBox mcDirRow = new HBox(8, mcDirField, browseMc, useDefault);
        HBox.setHgrow(mcDirField, Priority.ALWAYS);

        grid.add(new Label("Game directory:"), 0, 0); grid.add(mcDirRow, 1, 0);
        grid.add(new Label("Memory (RAM):"), 0, 1);
        grid.add(new HBox(12, maxRam, maxRamLabel, recommendedBtn), 1, 1);
        grid.add(ramHint, 1, 2);
        ramHint.setMaxWidth(520);

        section.getChildren().add(grid);
        return section;
    }

    // ─── Java section ───────────────────────────────────────────────────────

    private VBox buildJavaSection() {
        VBox section = sectionBox("Java Runtime");

        Label hint = new Label("Astro can auto-detect installed Java versions. You can also browse to a specific java executable.");
        hint.setWrapText(true); hint.getStyleClass().add("page-subtitle");

        TextField javaPathField = new TextField(settings.javaPath != null ? settings.javaPath : "");
        javaPathField.setPromptText("Auto-detect (recommended)");
        javaPathField.setPrefWidth(380);
        javaPathField.focusedProperty().addListener((obs, was, isNow) -> {
            if (!isNow) { settings.javaPath = javaPathField.getText().trim().isBlank() ? null : javaPathField.getText().trim(); persist(); }
        });

        Button browseJava = new Button("Browse…");
        browseJava.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Select java executable");
            if (PathResolver.isWindows()) fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Java executable", "java.exe"));
            File chosen = fc.showOpenDialog(javaPathField.getScene().getWindow());
            if (chosen != null) {
                javaPathField.setText(chosen.getAbsolutePath());
                settings.javaPath = chosen.getAbsolutePath();
                persist();
            }
        });

        Label detectedLabel = new Label("Click 'Auto-Detect' to scan your system.");
        detectedLabel.getStyleClass().add("play-card-hint");
        detectedLabel.setWrapText(true);

        Button autoDetect = new Button("Auto-detect Java");
        autoDetect.getStyleClass().add("secondary-button");
        autoDetect.setOnAction(e -> {
            autoDetect.setDisable(true);
            detectedLabel.setText("Scanning…");
            CompletableFuture.supplyAsync(() -> new JavaDetectionService().detectAll(), bg)
                    .thenAccept(found -> Platform.runLater(() -> {
                        autoDetect.setDisable(false);
                        if (found.isEmpty()) {
                            detectedLabel.setText("No Java installations found. Install a JDK 21 (recommended) or set the path manually.");
                        } else {
                            StringBuilder sb = new StringBuilder("Found " + found.size() + " installation(s):\n");
                            for (JavaInstallation j : found) {
                                sb.append("  • Java ").append(j.majorVersion).append(" (").append(j.vendor).append(") — ").append(j.path).append("\n");
                            }
                            detectedLabel.setText(sb.toString());
                            // Auto-fill if user hasn't set a path
                            if (settings.javaPath == null || settings.javaPath.isBlank()) {
                                JavaInstallation best = found.stream()
                                        .filter(j -> j.majorVersion >= 17)
                                        .findFirst()
                                        .orElse(found.get(0));
                                javaPathField.setText(best.path);
                                settings.javaPath = best.path;
                                persist();
                            }
                        }
                    }));
        });

        Button clearJava = new Button("Clear (use auto)");
        clearJava.setOnAction(e -> {
            javaPathField.clear();
            settings.javaPath = null;
            persist();
            detectedLabel.setText("Java path cleared. The launcher will auto-detect on next launch.");
        });

        HBox javaRow = new HBox(8, javaPathField, browseJava, clearJava);
        HBox.setHgrow(javaPathField, Priority.ALWAYS);

        section.getChildren().addAll(hint, javaRow, autoDetect, detectedLabel);
        return section;
    }

    // ─── Downloads section ──────────────────────────────────────────────────

    private VBox buildDownloadsSection() {
        VBox section = sectionBox("Downloads");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);

        Spinner<Integer> concurrent = new Spinner<>(1, 32, settings.concurrentDownloads);
        concurrent.setEditable(true);
        concurrent.valueProperty().addListener((obs, ov, nv) -> { settings.concurrentDownloads = nv; persist(); });

        CheckBox cacheBox = new CheckBox("Use local metadata cache (faster startup)");
        cacheBox.setSelected(settings.useCache);
        cacheBox.selectedProperty().addListener((obs, ov, nv) -> { settings.useCache = nv; persist(); });

        CheckBox mirrorBox = new CheckBox("If Mojang's servers are unreachable, use the BMCLAPI mirror (by bangbang93)");
        mirrorBox.setSelected(settings.useMirrorFallback);
        mirrorBox.setTooltip(new javafx.scene.control.Tooltip(
                "Only used when Mojang's servers fail to connect. Downloaded files are still checked against SHA-1 hashes,\n"
              + "but the version metadata that lists those hashes then comes from the mirror too, so this is a trust choice."));
        mirrorBox.selectedProperty().addListener((obs, ov, nv) -> {
            settings.useMirrorFallback = nv;
            com.astrolauncher.download.MirrorRouter.setEnabled(nv);
            persist();
        });

        grid.add(new Label("Concurrent downloads:"), 0, 0); grid.add(concurrent, 1, 0);
        grid.add(cacheBox, 0, 1, 2, 1);
        grid.add(mirrorBox, 0, 2, 2, 1);
        section.getChildren().add(grid);
        return section;
    }

    // ─── Health & backups section ───────────────────────────────────────────

    private VBox buildHealthSection() {
        VBox section = sectionBox("Health & backups");
        Label hint = new Label("Astro Health checks Java, your installation, mods, memory and disk space and tells you what to fix. "
                + "Backups keep a verified copy of your worlds.");
        hint.setWrapText(true);
        hint.setStyle("-fx-text-fill: -av-text-dim;");

        Button health = new Button("Run Astro Health");
        health.setOnAction(e -> runHealthCheck(health));
        Button backups = new Button("World backups\u2026");
        backups.setOnAction(e -> BackupsDialog.show(settings));
        HBox actions = new HBox(10, health, backups);

        CheckBox auto = new CheckBox("Back up my worlds automatically when I launch the game");
        auto.setSelected(settings.autoBackupWorlds);
        auto.selectedProperty().addListener((o, ov, nv) -> { settings.autoBackupWorlds = nv; persist(); });

        Spinner<Integer> interval = new Spinner<>(1, 168, Math.max(1, settings.backupIntervalHours));
        interval.setEditable(true);
        interval.valueProperty().addListener((o, ov, nv) -> { if (nv != null) { settings.backupIntervalHours = nv; persist(); } });
        Spinner<Integer> keep = new Spinner<>(1, 50, Math.max(1, settings.backupKeepCount));
        keep.setEditable(true);
        keep.valueProperty().addListener((o, ov, nv) -> { if (nv != null) { settings.backupKeepCount = nv; persist(); } });

        TextField dir = new TextField(settings.backupDirectory == null ? "" : settings.backupDirectory);
        dir.setPromptText("Default: the launcher's backups folder");
        dir.setEditable(false);
        HBox.setHgrow(dir, Priority.ALWAYS);
        Button choose = new Button("Choose\u2026");
        choose.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Where should backups be stored?");
            File cur = dir.getText().isBlank() ? null : new File(dir.getText());
            if (cur != null && cur.isDirectory()) chooser.setInitialDirectory(cur);
            File chosen = chooser.showDialog(dir.getScene().getWindow());
            if (chosen != null) {
                settings.backupDirectory = chosen.getAbsolutePath();
                dir.setText(settings.backupDirectory);
                persist();
            }
        });
        Button reset = new Button("Use default");
        reset.setOnAction(e -> { settings.backupDirectory = null; dir.setText(""); persist(); });

        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);
        grid.add(auto, 0, 0, 2, 1);
        grid.add(new Label("At most once every (hours):"), 0, 1); grid.add(interval, 1, 1);
        grid.add(new Label("Backups to keep per world:"), 0, 2); grid.add(keep, 1, 2);
        grid.add(new Label("Backup folder:"), 0, 3);
        grid.add(new HBox(8, dir, choose, reset), 1, 3);

        Label note = new Label("Automatic backups skip worlds that haven't changed and worlds bigger than "
                + settings.autoBackupMaxWorldMb + " MB. Restoring never overwrites a world without asking.");
        note.setWrapText(true);
        note.setStyle("-fx-text-fill: -av-text-dim; -fx-font-size: 11px;");

        section.getChildren().addAll(hint, actions, grid, note);
        return section;
    }

    private void runHealthCheck(Button button) {
        button.setDisable(true);
        button.setText("Checking\u2026");
        bg.execute(() -> {
            try {
                Path mc = com.astrolauncher.diagnostics.DiagnosticsSupport.minecraftDir(settings);
                String versionId = settings.defaultVersionId;
                Integer required = com.astrolauncher.diagnostics.DiagnosticsSupport.requiredJava(mc, versionId);
                // Prefer a Java that satisfies the version; if there is none, still report the best one that exists
                // so the result says "Java 17 is installed but this needs 21" instead of "no Java".
                JavaInstallation j = appContext.launchService.findJava(settings, required == null ? 8 : required);
                if (j == null) j = appContext.launchService.findJava(settings, 1);
                List<com.astrolauncher.diagnostics.AstroHealth.Check> checks = com.astrolauncher.diagnostics.AstroHealth.run(
                        new com.astrolauncher.diagnostics.AstroHealth.Input(mc, mc, versionId, j == null ? null : j.majorVersion, required,
                                0, settings.maxRamMb, com.astrolauncher.util.MemoryAdvisor.totalSystemMb(),
                                com.astrolauncher.diagnostics.DiagnosticsSupport.backupRoot(settings)));
                Platform.runLater(() -> {
                    button.setDisable(false);
                    button.setText("Run Astro Health");
                    com.astrolauncher.ui.kit.DiagnosticsDialog.showHealth(checks);
                });
            } catch (Throwable t) {
                AppLogger.get().warn("SettingsPage", "Astro Health failed: " + t);
                Platform.runLater(() -> { button.setDisable(false); button.setText("Run Astro Health (failed, try again)"); });
            }
        });
    }

    // ─── Appearance section ─────────────────────────────────────────────────

    private VBox buildAppearanceSection() {
        VBox section = sectionBox("Appearance");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);

        CheckBox animations = new CheckBox("Enable animations");
        animations.setSelected(settings.animationsEnabled);
        animations.selectedProperty().addListener((obs, ov, nv) -> { settings.animationsEnabled = nv; persist(); });

        CheckBox compact = new CheckBox("Compact mode");
        compact.setSelected(settings.compactMode);
        compact.selectedProperty().addListener((obs, ov, nv) -> { settings.compactMode = nv; persist(); });

        // Sidebar: icons with names, or icons only. ShellState saves and applies it live.
        CheckBox pinSidebar = new CheckBox("Show names in the sidebar");
        pinSidebar.setSelected(com.astrolauncher.ui.ShellState.isPinned());
        pinSidebar.selectedProperty().addListener((obs, ov, nv) -> com.astrolauncher.ui.ShellState.setPinned(nv));
        Label pinHint = new Label("Turn off for a slim, icon-only sidebar. Narrow windows always use the slim one.");
        pinHint.getStyleClass().add("play-card-hint");

        CheckBox discord = new CheckBox("Discord Rich Presence");
        discord.setSelected(settings.discordRichPresenceEnabled);
        discord.selectedProperty().addListener((obs, ov, nv) -> {
            settings.discordRichPresenceEnabled = nv;
            persist();
            com.astrolauncher.discord.DiscordRichPresenceService.get().setEnabled(nv);
        });
        Label discordHint = new Label("Show what you are playing in Discord. No Discord app of your own needed.");
        discordHint.getStyleClass().add("play-card-hint");

        grid.add(animations, 0, 0); grid.add(compact, 0, 1);
        grid.add(pinSidebar, 0, 2); grid.add(pinHint, 0, 3);
        grid.add(discord, 0, 4); grid.add(discordHint, 0, 5);
        section.getChildren().add(grid);

        Label themeHeading = new Label("Home background");
        themeHeading.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: #f3efff;");
        Label themeHint = new Label("Pick the artwork behind the big Launch button on Home. "
                + "New packs arrive with launcher updates \u2014 and the accent colours follow your pick.");
        themeHint.getStyleClass().add("play-card-hint");
        themeHint.setWrapText(true);
        section.getChildren().addAll(themeHeading, themeHint, buildHomeThemeTiles());
        return section;
    }

    /** Home theme picker tiles: click a preview to wear it (saved immediately). */
    /** Home-theme tile artwork, decoded once at tile size and shared for the app's lifetime:
     *  rebuilding tiles must never re-decode images on the UI thread. */
    private static final java.util.Map<String, javafx.scene.image.Image> THEME_TILE_IMAGES =
            new java.util.concurrent.ConcurrentHashMap<>();

    private javafx.scene.layout.FlowPane buildHomeThemeTiles() {
        javafx.scene.layout.FlowPane flow = new javafx.scene.layout.FlowPane();
        flow.setHgap(12);
        flow.setVgap(12);
        com.astrolauncher.ui.HomeThemes.Pack chosen = com.astrolauncher.ui.HomeThemes.selected(settings);
        for (com.astrolauncher.ui.HomeThemes.Pack pack : com.astrolauncher.ui.HomeThemes.PACKS) {
            javafx.scene.image.ImageView iv = new javafx.scene.image.ImageView(themeTileImage(pack.image()));
            iv.setFitWidth(168);
            iv.setFitHeight(94);
            iv.setPreserveRatio(false);
            iv.setSmooth(true);
            Label name = new Label(pack.name());
            name.setStyle("-fx-font-size: 12px; -fx-text-fill: #d5cfe4;");
            VBox tile = new VBox(6, iv, name);
            tile.getProperties().put("packId", pack.id());
            tile.setStyle(themeTileStyle(pack, pack.id().equals(chosen.id())));
            tile.setCursor(javafx.scene.Cursor.HAND);
            tile.setOnMouseClicked(e -> {
                settings.homeTheme = pack.id();
                persist();
                com.astrolauncher.ui.ThemeAccents.apply(tile.getScene(), pack);
                // Restyle in place. Rebuilding the tiles here used to re-decode every pack image
                // synchronously on the UI thread, freezing the app for a second or more per click.
                for (javafx.scene.Node node : flow.getChildren()) {
                    if (node instanceof VBox v && v.getProperties().get("packId") instanceof String pid) {
                        com.astrolauncher.ui.HomeThemes.Pack p = packById(pid);
                        if (p != null) v.setStyle(themeTileStyle(p, pid.equals(pack.id())));
                    }
                }
            });
            flow.getChildren().add(tile);
        }
        return flow;
    }

    private static String themeTileStyle(com.astrolauncher.ui.HomeThemes.Pack pack, boolean selected) {
        return "-fx-padding: 6; -fx-background-radius: 12; -fx-background-color: "
                + (selected ? "rgba(139,92,246,0.25)" : "rgba(255,255,255,0.04)")
                + "; -fx-border-color: " + (selected ? pack.accent() : "transparent")
                + "; -fx-border-width: 2; -fx-border-radius: 12;";
    }

    private static com.astrolauncher.ui.HomeThemes.Pack packById(String id) {
        for (com.astrolauncher.ui.HomeThemes.Pack p : com.astrolauncher.ui.HomeThemes.PACKS) {
            if (p.id().equals(id)) return p;
        }
        return null;
    }

    /** Tile artwork decoded once at 2x tile size in the background, then cached. */
    private static javafx.scene.image.Image themeTileImage(String path) {
        return THEME_TILE_IMAGES.computeIfAbsent(path, p -> {
            try (java.io.InputStream in = SettingsPage.class.getResourceAsStream(p)) {
                return in == null ? null : new javafx.scene.image.Image(in, 336, 189, true, true, true);
            } catch (Exception ignored) {
                return null;
            }
        });
    }

    // ─── Advanced section ───────────────────────────────────────────────────

    private VBox buildAdvancedSection() {
        VBox section = sectionBox("Advanced");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(12);

        CheckBox lowEnd = new CheckBox("Low-End Mode (reduces RAM/CPU usage, disables animations)");
        lowEnd.setSelected(settings.lowEndMode);

        Label lowEndInfo = new Label();
        lowEndInfo.setWrapText(true);
        lowEndInfo.setMaxWidth(520);
        lowEndInfo.getStyleClass().add("play-card-hint");
        showLowEndSummary(lowEndInfo);

        lowEnd.selectedProperty().addListener((obs, ov, nv) -> {
            settings.lowEndMode = nv;
            if (nv) {
                settings.animationsEnabled = false;
                int before = Math.min(settings.maxRamMb, com.astrolauncher.util.MemoryAdvisor.sliderMaxMb());
                int after = com.astrolauncher.util.MemoryAdvisor.lowEndMb(before);
                if (after < before) {
                    settings.ramBeforeLowEndMb = before;
                    settings.lowEndRamMb = after;
                    setMaxRam(after);
                } else {
                    settings.ramBeforeLowEndMb = 0;
                    settings.lowEndRamMb = 0;
                }
            } else {
                // Give the memory back — but only if the user hasn't changed it since.
                if (settings.ramBeforeLowEndMb > 0 && settings.maxRamMb == settings.lowEndRamMb) {
                    int restored = settings.ramBeforeLowEndMb;
                    settings.ramBeforeLowEndMb = 0;
                    settings.lowEndRamMb = 0;
                    setMaxRam(restored);
                    lowEndInfo.setText("Memory restored to " + com.astrolauncher.util.MemoryAdvisor.format(restored) + ".");
                    persist();
                    return;
                }
                settings.ramBeforeLowEndMb = 0;
                settings.lowEndRamMb = 0;
            }
            persist();
            showLowEndSummary(lowEndInfo);
        });

        ComboBox<String> logLevel = new ComboBox<>();
        logLevel.getItems().addAll("DEBUG", "INFO", "WARN", "ERROR");
        logLevel.setValue(settings.logLevel != null ? settings.logLevel : "INFO");
        logLevel.valueProperty().addListener((obs, ov, nv) -> { settings.logLevel = nv; persist(); });

        // Reset
        Button reset = new Button("Reset all settings");
        reset.setOnAction(e -> {
            new Alert(Alert.AlertType.CONFIRMATION, "Reset all settings to defaults? Your Minecraft directory and accounts are kept.")
                    .showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.OK) {
                    String keepDir = settings.minecraftDirectory;
                    String keepAccountId = settings.activeAccountId;
                    String keepMsId = settings.lastMicrosoftAccountId;
                    LauncherSettings fresh = new LauncherSettings();
                    fresh.maxRamMb = com.astrolauncher.util.MemoryAdvisor.recommendedMaxMb();
                    fresh.minecraftDirectory = keepDir;
                    fresh.activeAccountId = keepAccountId;
                    fresh.lastMicrosoftAccountId = keepMsId;
                    copyInto(fresh, settings);
                    repository.save(settings);
                    AppLogger.get().info(TAG, "Settings reset to defaults");
                }
            });
        });

        // Log file path
        Path logFile = PathResolver.launcherDataDir().resolve("logs").resolve("launcher.log");
        Label logPathLabel = new Label("Log file: " + logFile);
        logPathLabel.getStyleClass().add("play-card-hint");
        logPathLabel.setWrapText(true);

        grid.add(lowEnd, 0, 0, 2, 1);
        grid.add(lowEndInfo, 0, 1, 2, 1);
        grid.add(new Label("Log level:"), 0, 2); grid.add(logLevel, 1, 2);
        grid.add(logPathLabel, 0, 3, 2, 1);
        grid.add(reset, 0, 4);

        section.getChildren().add(grid);
        return section;
    }

    /** Moves the memory slider/label/hint and the saved setting to {@code mb}. */
    private void setMaxRam(int mb) {
        if (maxRamSlider != null) maxRamSlider.setValue(mb);
        settings.maxRamMb = mb; // also covers a saved value outside the slider's range
        if (maxRamLabelRef != null) maxRamLabelRef.setText(com.astrolauncher.util.MemoryAdvisor.format(mb));
        if (ramHintRefresh != null) ramHintRefresh.run();
        persist();
    }

    /** Explains how much memory Low-End Mode is saving (or why it isn't saving any). */
    private void showLowEndSummary(Label info) {
        if (!settings.lowEndMode) {
            info.setText("");
        } else if (settings.ramBeforeLowEndMb > 0 && settings.lowEndRamMb > 0) {
            int before = settings.ramBeforeLowEndMb, after = settings.lowEndRamMb;
            info.setText("Low-End Mode is saving " + com.astrolauncher.util.MemoryAdvisor.format(before - after)
                    + " of RAM \u2014 game memory lowered from " + com.astrolauncher.util.MemoryAdvisor.format(before)
                    + " to " + com.astrolauncher.util.MemoryAdvisor.format(after) + ". Turn it off to get it back.");
        } else {
            info.setText("Game memory is already at the low-end minimum ("
                    + com.astrolauncher.util.MemoryAdvisor.format(settings.maxRamMb) + ") \u2014 nothing more to save.");
        }
    }

    private void copyInto(LauncherSettings from, LauncherSettings to) {
        to.closeBehavior = from.closeBehavior;
        to.launchOnStartup = from.launchOnStartup;
        to.defaultVersionId = from.defaultVersionId;
        to.defaultProfileId = from.defaultProfileId;
        to.maxRamMb = from.maxRamMb;
        to.ramBeforeLowEndMb = from.ramBeforeLowEndMb;
        to.lowEndRamMb = from.lowEndRamMb;
        to.javaPath = from.javaPath;
        to.downloadDirectory = from.downloadDirectory;
        to.concurrentDownloads = from.concurrentDownloads;
        to.useCache = from.useCache;
        to.useMirrorFallback = from.useMirrorFallback;
        to.theme = from.theme;
        to.homeTheme = from.homeTheme;
        to.animationsEnabled = from.animationsEnabled;
        to.compactMode = from.compactMode;
        to.lowEndMode = from.lowEndMode;
        to.logLevel = from.logLevel;
        to.checkForUpdatesOnStartup = from.checkForUpdatesOnStartup;
        to.discordRichPresenceEnabled = from.discordRichPresenceEnabled;
        to.discordStatusMessage = from.discordStatusMessage;
        to.skippedUpdateVersion = from.skippedUpdateVersion;
        to.activeAccountId = from.activeAccountId;
        to.lastMicrosoftAccountId = from.lastMicrosoftAccountId;
        // minecraftDirectory is intentionally not copied — it is preserved across resets.
        // msClientId lives in CredentialStore — never copied here.
    }

    private VBox sectionBox(String heading) {
        VBox box = new VBox(12);
        box.getStyleClass().addAll("settings-section", "settings-panel");
        Label header = new Label(heading);
        header.getStyleClass().add("section-header");
        box.getChildren().add(header);
        return box;
    }

    /** Saves, then lets the motion system re-read Animations / Low-End Mode so they take effect live. */
    private void persist() {
        repository.save(settings);
        com.astrolauncher.ui.Motion.refresh();
    }
}
