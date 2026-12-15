package com.astrolauncher.ui.pages;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.Account;
import com.astrolauncher.model.ServerEntry;
import com.astrolauncher.rank.RankService;
import com.astrolauncher.rank.RankSnapshot;
import com.astrolauncher.repository.ServerRepository;
import com.astrolauncher.servers.ServerPinger;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.Motion;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.AvButton;
import com.astrolauncher.ui.kit.PageHeader;
import com.astrolauncher.ui.kit.PlayerSkinSource;
import com.astrolauncher.ui.kit.SkinModel3D;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
<<<<<<< HEAD
=======
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
>>>>>>> origin/main
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.transform.Transform;
import javafx.stage.FileChooser;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;
<<<<<<< HEAD
=======
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
>>>>>>> origin/main
import javafx.util.Duration;

/**
 * Astro Labs: four things most launchers do not have.
 * <ul>
 *   <li><b>Passport</b>: a shareable player card (skin head, rank, AP, playtime) saved as a PNG.</li>
 *   <li><b>Wrapped</b>: a recap of your lifetime stats, also shareable.</li>
 *   <li><b>Server Hub</b>: pings your servers and picks the best one for you.</li>
 *   <li><b>Backups</b>: one-click world backups and restores.</li>
 *   <li><b>Servers</b>: the plain servers list (favorites, directory, your servers).</li>
 * </ul>
 */
public final class LabsPage {

    private static final String TAG = "LabsPage";
    private static final String PINOY_ADDRESS = "play.pinoy-craft.com";

    private final AppContext ctx;
    private final Consumer<NavPage> navigate;
    private final LabsThemes themes = new LabsThemes();
    private final StackPane content = new StackPane();
    private final Label credits = new Label();
    private ServersPage serversPage;

    public LabsPage(AppContext ctx, Consumer<NavPage> navigate) {
        this.ctx = ctx;
        this.navigate = navigate;
    }

    private void refreshCredits() {
        credits.setText("\u25C6 " + themes.balance(RankService.get().lifetime()) + " Astro Credits");
    }

    public VBox build() {
        VBox root = new VBox(18);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(32));
<<<<<<< HEAD
        PageHeader header = new PageHeader("Astro Labs", "Your complete Minecraft companion ecosystem.");
=======
        PageHeader header = new PageHeader("Astro Labs", "Special things only Astro Launcher does.");

        ToggleGroup group = new ToggleGroup();
        HBox tabs = new HBox(8);
        ToggleButton passport = tab("Passport", group);
        ToggleButton wrapped = tab("Wrapped", group);
        ToggleButton hub = tab("Server Hub", group);
        ToggleButton backups = tab("Backups", group);
        ToggleButton health = tab("Health", group);
        serversTab = tab("Servers", group);
        tabs.getChildren().addAll(passport, wrapped, hub, backups, health, serversTab);

        passport.setOnAction(e -> show(passportTab()));
        wrapped.setOnAction(e -> show(wrappedTab()));
        hub.setOnAction(e -> show(hubTab()));
        backups.setOnAction(e -> show(backupsTab()));
        health.setOnAction(e -> show(healthTab()));
        serversTab.setOnAction(e -> showServers());
        group.selectedToggleProperty().addListener((o, was, now) -> {
            if (now == null && was != null) was.setSelected(true);   // keep one tab selected
        });

        passport.setSelected(true);
        show(passportTab());
>>>>>>> origin/main

        credits.getStyleClass().add("labs-credits");
        credits.setTooltip(new javafx.scene.control.Tooltip(
                "Earned by playing: 20 per verified hour and 25 per finished quest. Spend them on card themes."));
        refreshCredits();
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox headerRow = new HBox(12, header, grow, credits);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        VBox rail = buildRail();
        content.setPadding(new Insets(0, 0, 0, 18));
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox body = new HBox(rail, content);

        select("overview");

        root.getChildren().addAll(headerRow, body);
        VBox.setVgrow(body, Priority.ALWAYS);
        return root;
    }

    /** Opens the Servers tab (the plain servers list). Built once, so its live pings keep running between visits. */
    public void showServers() {
        select("servers");
    }

    private void show(Node n) {
        content.getChildren().setAll(n);
    }

    // ─────────────────────────────────────────────────────────── nav rail

    private final java.util.Map<String, HBox> railRows = new java.util.LinkedHashMap<>();
    private final List<Label> railLabels = new ArrayList<>();
    private String selectedTabId = "overview";

    private record RailEntry(String id, String icon, String label) {}

    private static final List<RailEntry> RAIL_ENTRIES = List.of(
            new RailEntry("overview", "\u2302", "Overview"),
            new RailEntry("passport", "\uD83D\uDC64", "Passport"),
            new RailEntry("wrapped", "\uD83C\uDF81", "Wrapped"),
            new RailEntry("stats", "\uD83D\uDCCA", "Stats"),
            new RailEntry("achievements", "\uD83C\uDFC6", "Achievements"),
            new RailEntry("library", "\uD83D\uDCDA", "Library"),
            new RailEntry("screenshots", "\uD83D\uDDBC", "Screenshots"),
            new RailEntry("sync", "\uD83D\uDD04", "Sync"),
            new RailEntry("cloud", "\u2601", "Cloud"),
            new RailEntry("hub", "\uD83C\uDF10", "Server Hub"),
            new RailEntry("backups", "\uD83D\uDCBE", "Backups"),
            new RailEntry("health", "\u2764", "Health"),
            new RailEntry("servers", "\uD83D\uDDA7", "Servers"));

    /** A narrow icon-only strip that slides wider on hover to reveal labels, like the sidebar it's modeled on. */
    private VBox buildRail() {
        VBox col = new VBox(4);
        col.setPadding(new Insets(10, 6, 10, 0));
        col.setPrefWidth(60);
        col.setMinWidth(60);
        col.setMaxWidth(Region.USE_PREF_SIZE);   // let prefWidth (animated) drive the actual width
        col.setStyle("-fx-background-color: rgba(255,255,255,0.03); -fx-background-radius: 18;"
                + "-fx-border-color: rgba(160,200,255,0.10); -fx-border-radius: 18; -fx-border-width: 1;");

        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
        clip.setArcWidth(36);
        clip.setArcHeight(36);
        clip.widthProperty().bind(col.widthProperty());
        clip.heightProperty().bind(col.heightProperty());
        col.setClip(clip);

        for (RailEntry e : RAIL_ENTRIES) {
            Label icon = new Label(e.icon());
            icon.setMinWidth(40);
            icon.setAlignment(Pos.CENTER);
            icon.setStyle("-fx-font-size: 16px;");
            Label label = new Label(e.label());
            label.setStyle("-fx-text-fill: #d9e6ff; -fx-font-size: 13px; -fx-font-weight: bold;");
            label.setVisible(false);
            label.setManaged(false);
            railLabels.add(label);

            HBox row = new HBox(10, icon, label);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(9, 8, 9, 8));
            row.setStyle("-fx-background-radius: 12; -fx-cursor: hand;");
            row.setOnMouseClicked(ev -> select(e.id()));
            railRows.put(e.id(), row);
            col.getChildren().add(row);
        }

        col.setOnMouseEntered(ev -> {
            Motion.animate(col.prefWidthProperty(), 200.0, Motion.PANEL);
            for (Label l : railLabels) { l.setVisible(true); l.setManaged(true); }
        });
        col.setOnMouseExited(ev -> {
            Motion.animate(col.prefWidthProperty(), 60.0, Motion.PANEL);
            for (Label l : railLabels) { l.setVisible(false); l.setManaged(false); }
        });
        return col;
    }

    private void select(String id) {
        selectedTabId = id;
        for (var e : railRows.entrySet()) {
            boolean sel = e.getKey().equals(id);
            e.getValue().setStyle("-fx-background-radius: 12; -fx-cursor: hand;"
                    + (sel ? " -fx-background-color: rgba(136,100,255,0.24);" : ""));
        }
        show(buildTabContent(id));
    }

    private Node buildTabContent(String id) {
        return switch (id) {
            case "passport" -> passportTab();
            case "wrapped" -> wrappedTab();
            case "hub" -> hubTab();
            case "backups" -> backupsTab();
            case "health" -> healthTab();
            case "servers" -> {
                if (serversPage == null) serversPage = new ServersPage(ctx);
                yield serversPage.buildListOnly();
            }
            case "stats" -> new LabsStats(ctx).build();
            case "achievements" -> new LabsAchievements(ctx).build();
            case "library" -> new LabsLibrary(ctx, navigate).build();
            case "screenshots" -> new LabsScreenshots(ctx).build();
            case "sync" -> new LabsSync(ctx).build();
            case "cloud" -> comingSoon("Astro Cloud", "Optional cloud backup and storage.",
                    List.of("A backend to store things in \u2014 nothing is uploaded anywhere today",
                            "Until then, Astro Sync (export/import a bundle by hand) covers moving things between installs"));
            default -> overviewTab();
        };
    }

    // ─────────────────────────────────────────────────────────── Overview

    private Node overviewTab() {
        Account acct = activeAccount();
        RankSnapshot snap = RankService.get().snapshot();
        RankService.Lifetime life = RankService.get().lifetime();

        VBox journey = journeyCard(acct, snap, life);
        HBox.setHgrow(journey, Priority.ALWAYS);

        GridPane quick = new GridPane();
        quick.setHgap(8);
        quick.setVgap(8);
        List<RailEntry> tiles = RAIL_ENTRIES.stream()
                .filter(e -> !e.id().equals("overview")).toList();
        for (int idx = 0; idx < tiles.size(); idx++) {
            RailEntry e = tiles.get(idx);
            Node t = quickTile(e.icon(), e.label(), () -> select(e.id()));
            quick.add(t, idx % 3, idx / 3);
        }
        VBox quickBox = new VBox(8, sectionLabel("QUICK ACCESS"), quick);
        quickBox.setPrefWidth(340);
        quickBox.setMinWidth(300);
        quickBox.setMaxWidth(340);

        HBox topRow = new HBox(12, journey, quickBox);

        HBox statusRow = new HBox(12, overviewHealthCard(), overviewActivityCard(snap), overviewAchievementsCard());
        for (Node n : statusRow.getChildren()) HBox.setHgrow(n, Priority.ALWAYS);

        HBox bottomRow = new HBox(12, overviewVersionsCard(), overviewWrappedCard(life), overviewBackupCard());
        for (Node n : bottomRow.getChildren()) HBox.setHgrow(n, Priority.ALWAYS);

        VBox box = new VBox(12, topRow, statusRow, bottomRow);
        return scroll(box);
    }

    /** Soft shadow used on every Overview card for a little depth \u2014 built fresh per card since a
     *  javafx.scene.effect.Effect instance can't be shared across nodes. */
    private static javafx.scene.effect.DropShadow cardShadow() {
        javafx.scene.effect.DropShadow ds = new javafx.scene.effect.DropShadow(18, javafx.scene.paint.Color.web("#000000", 0.35));
        ds.setOffsetY(4);
        ds.setSpread(0.02);
        return ds;
    }

    private VBox journeyCard(Account acct, RankSnapshot snap, RankService.Lifetime life) {
        SkinModel3D headSlot = new SkinModel3D(64, 64);
        headSlot.setBust(true);
        loadModel(headSlot, acct);

        Label name = new Label(acct != null && acct.username != null ? acct.username : "No account signed in");
        name.getStyleClass().addAll("labs-name", "player-name-grad");
        String uuid = acct != null ? acct.minecraftUuid : null;
        Label sub = new Label(acct == null ? "Add an account in Settings to see your journey here."
                : (uuid != null && uuid.length() >= 8 ? "UUID: " + uuid.substring(0, 8) + "\u2026" : "")
                        + (acct.type == Account.Type.MICROSOFT ? "  \u2022  Microsoft account" : "  \u2022  Offline account"));
        sub.getStyleClass().add("labs-sub");
        VBox idCol = new VBox(3, name, sub);
        idCol.setAlignment(Pos.CENTER_LEFT);
        HBox idRow = new HBox(12, headSlot, idCol);
        idRow.setAlignment(Pos.CENTER_LEFT);

        HBox statsRow = new HBox(22,
                stat(hours(life.verifiedMs()), "HOURS PLAYED"),
                stat(String.valueOf(life.sessions()), "SESSIONS"),
                stat(snap.signedIn() ? snap.standing().label() : "\u2014", "RANK"));

        Node chart = journeyChartShell();

        VBox journey = new VBox(12, idRow, statsRow, sectionLabel("YOUR MINECRAFT JOURNEY"), chart);
        journey.getStyleClass().add("labs-card");
        journey.setPadding(new Insets(16));
        journey.setEffect(cardShadow());
        return journey;
    }

    /** A real chart component, honestly empty: nothing tracks daily/monthly history yet, so there is no
     *  line to draw \u2014 this says so instead of inventing one, while still looking like the real thing. */
    private Node journeyChartShell() {
        javafx.scene.chart.CategoryAxis x = new javafx.scene.chart.CategoryAxis();
        x.setTickLabelFill(javafx.scene.paint.Color.web("#8ea0c6"));
        javafx.scene.chart.NumberAxis y = new javafx.scene.chart.NumberAxis();
        y.setTickLabelFill(javafx.scene.paint.Color.web("#8ea0c6"));
        javafx.scene.chart.LineChart<String, Number> chart = new javafx.scene.chart.LineChart<>(x, y);
        chart.setLegendVisible(false);
        chart.setCreateSymbols(false);
        chart.setAnimated(false);
        chart.setHorizontalGridLinesVisible(false);
        chart.setVerticalGridLinesVisible(false);
        chart.setStyle("-fx-background-color: transparent;");
        chart.setMinHeight(110);
        chart.setPrefHeight(110);

        Label overlay = new Label("Not tracked yet \u2014 a day-by-day graph needs history this launcher doesn't record yet.");
        overlay.setWrapText(true);
        overlay.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        overlay.setMaxWidth(300);
        overlay.getStyleClass().add("labs-sub");

        StackPane stack = new StackPane(chart, overlay);
        StackPane.setAlignment(overlay, Pos.CENTER);
        return stack;
    }

    private Label sectionLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("av-section-title");
        return l;
    }

    private Node quickTile(String icon, String label, Runnable onClick) {
        String base = "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 12;"
                + "-fx-border-color: rgba(160,200,255,0.14); -fx-border-radius: 12; -fx-cursor: hand;";
        String hover = "-fx-background-color: rgba(255,255,255,0.10); -fx-background-radius: 12;"
                + "-fx-border-color: rgba(160,200,255,0.14); -fx-border-radius: 12; -fx-cursor: hand;";
        Label ic = new Label(icon);
        ic.setStyle("-fx-font-size: 16px;");
        Label lb = new Label(label);
        lb.setWrapText(true);
        lb.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #d9e6ff;");
        VBox v = new VBox(6, ic, lb);
        v.setAlignment(Pos.CENTER_LEFT);
        v.setPadding(new Insets(10));
        v.setPrefWidth(108);
        v.setMinWidth(108);
        v.setMaxWidth(108);
        v.setPrefHeight(76);
        v.setStyle(base);
        v.setOnMouseClicked(e -> onClick.run());
        v.setOnMouseEntered(e -> v.setStyle(hover));
        v.setOnMouseExited(e -> v.setStyle(base));
        return v;
    }

    private VBox overviewHealthCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("labs-card");
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        card.getChildren().add(sectionLabel("SYSTEM HEALTH"));

        StackPane ring = radialGauge(0, "\u2026", "Checking");
        Label status = new Label("Checking\u2026");
        status.getStyleClass().add("labs-sub");
        VBox checklist = new VBox(4, status);
        HBox body = new HBox(14, ring, checklist);
        body.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(body);

        CompletableFuture.supplyAsync(() -> com.astrolauncher.diagnostics.DiagnosticsSupport.runHealthCheck(ctx))
                .whenComplete((checks, err) -> Platform.runLater(() -> {
                    checklist.getChildren().clear();
                    if (err != null) {
                        checklist.getChildren().add(makeSub("Could not run the check."));
                        return;
                    }
                    long fails = checks.stream().filter(c -> c.status() == com.astrolauncher.diagnostics.AstroHealth.Status.FAIL).count();
                    long warns = checks.stream().filter(c -> c.status() == com.astrolauncher.diagnostics.AstroHealth.Status.WARN).count();
                    long pass = checks.size() - fails - warns;
                    double frac = checks.isEmpty() ? 1.0 : pass / (double) checks.size();
                    String pct = String.valueOf(Math.round(frac * 100));
                    String word = fails > 0 ? "Needs attention" : warns > 0 ? "Review" : "Optimal";
                    ring.getChildren().setAll(gaugeArcNodes(frac, pct + "%", word,
                            fails > 0 ? "#ff8a80" : warns > 0 ? "#ffcf66" : "#5eead4", 64));
                    // Only the first few rows: this card stays the same height as its neighbors regardless
                    // of how many checks exist \u2014 the full list is one click away.
                    List<com.astrolauncher.diagnostics.AstroHealth.Check> shown = checks.stream()
                            .filter(c -> c.status() != com.astrolauncher.diagnostics.AstroHealth.Status.OK)
                            .limit(3).toList();
                    if (shown.isEmpty() && !checks.isEmpty()) shown = checks.stream().limit(2).toList();
                    for (var c : shown) {
                        String glyph = c.status() == com.astrolauncher.diagnostics.AstroHealth.Status.FAIL ? "\u2716"
                                : c.status() == com.astrolauncher.diagnostics.AstroHealth.Status.WARN ? "!" : "\u2713";
                        checklist.getChildren().add(makeSub(glyph + "  " + c.title()));
                    }
                }));
        AvButton open = new AvButton("Open Astro Health", AvButton.Kind.GHOST);
        open.setOnAction(e -> select("health"));
        card.getChildren().add(open);
        return card;
    }

    private Label makeSub(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("labs-sub");
        return l;
    }

    /** A small radial percentage ring, built fresh each time rather than reused across cards. */
    private StackPane radialGauge(double frac, String big, String small) {
        StackPane p = new StackPane();
        p.setPrefSize(64, 64);
        p.getChildren().setAll(gaugeArcNodes(frac, big, small, "#5eead4", 64));
        return p;
    }

    private List<Node> gaugeArcNodes(double frac, String big, String small, String color, double size) {
        double radius = size / 2 - 6;
        javafx.scene.shape.Circle track = new javafx.scene.shape.Circle(radius);
        track.setFill(javafx.scene.paint.Color.TRANSPARENT);
        track.setStroke(javafx.scene.paint.Color.web("#ffffff", 0.08));
        track.setStrokeWidth(6);

        javafx.scene.shape.Arc arc = new javafx.scene.shape.Arc(0, 0, radius, radius, 90, -360 * Math.max(0, Math.min(1, frac)));
        arc.setType(javafx.scene.shape.ArcType.OPEN);
        arc.setFill(javafx.scene.paint.Color.TRANSPARENT);
        arc.setStroke(javafx.scene.paint.Color.web(color));
        arc.setStrokeWidth(6);
        arc.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);

        Label bigL = new Label(big);
        bigL.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + color + ";");
        Label smallL = new Label(small);
        smallL.setStyle("-fx-font-size: 9px; -fx-text-fill: #8ea0c6;");
        VBox text = new VBox(0, bigL, smallL);
        text.setAlignment(Pos.CENTER);

        StackPane ring = new StackPane(track, arc, text);
        ring.setPrefSize(size, size);
        return List.of(ring);
    }

    private VBox overviewBackupCard() {
        VBox card = new VBox(8);
        card.getStyleClass().add("labs-card");
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        Label status = new Label("Checking\u2026");
        status.getStyleClass().add("labs-sub");
        card.getChildren().addAll(sectionLabel("BACKUP STATUS"), status);
        CompletableFuture.supplyAsync(() -> new com.astrolauncher.backup.BackupService(
                        com.astrolauncher.diagnostics.DiagnosticsSupport.backupRoot(ctx.settings)).latest())
                .whenComplete((info, err) -> Platform.runLater(() -> {
                    if (err != null) { status.setText("Could not check backups."); return; }
                    if (info == null) { status.setText("No backups yet."); return; }
                    long days = java.time.Duration.between(info.created(), java.time.Instant.now()).toDays();
                    status.setText("Last backup: " + info.world() + ", " + (days == 0 ? "today" : days + "d ago"));
                    status.setStyle("-fx-text-fill: #5eead4;");
                }));
        AvButton manage = new AvButton("Manage backups", AvButton.Kind.GHOST);
        manage.setOnAction(e -> select("backups"));
        card.getChildren().add(manage);
        return card;
    }

    /** Real events from the rank ledger (playtime credit ticks, finished quests) when signed in; an honest
     *  empty state otherwise \u2014 there is no separate activity log beyond this. */
    private VBox overviewActivityCard(RankSnapshot snap) {
        VBox card = new VBox(6);
        card.getStyleClass().add("labs-card");
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        card.getChildren().add(sectionLabel("RECENT ACTIVITY"));
        if (!snap.signedIn() || snap.recent().isEmpty()) {
            card.getChildren().add(makeSub(snap.signedIn()
                    ? "Nothing yet \u2014 play a bit and it'll show up here."
                    : "Sign in to Astro ID in Settings to start tracking this."));
            return card;
        }
        for (var entry : snap.recent().stream().limit(4).toList()) {
            Label row = new Label(timeAgo(entry.at) + "  \u2014  " + (entry.note != null ? entry.note : entry.kind)
                    + " (+" + entry.ap + " AP)");
            row.getStyleClass().add("labs-sub");
            row.setWrapText(true);
            card.getChildren().add(row);
        }
        return card;
    }

    private static String timeAgo(long epochMs) {
        long m = java.time.Duration.between(java.time.Instant.ofEpochMilli(epochMs), java.time.Instant.now()).toMinutes();
        if (m < 1) return "just now";
        if (m < 60) return m + "m ago";
        if (m < 60 * 24) return (m / 60) + "h ago";
        return (m / (60 * 24)) + "d ago";
    }

    private VBox overviewAchievementsCard() {
        VBox card = new VBox(8);
        card.getStyleClass().add("labs-card");
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        long[] progress = LabsAchievements.progress(ctx);
        Label header = sectionLabel("YOUR ACHIEVEMENTS");
        Label countLabel = new Label(progress[0] + " / " + progress[1]);
        countLabel.getStyleClass().add("labs-sub");
        HBox headerRow = new HBox(8, header, countLabel);
        card.getChildren().add(headerRow);

        LabsAchievements.Highlight h = LabsAchievements.highlight(ctx);
        if (h != null) {
            Label icon = new Label(h.icon());
            icon.setStyle("-fx-font-size: 24px;" + (h.done() ? "" : " -fx-opacity: 0.5;"));
            Label title = new Label(h.title());
            title.getStyleClass().add("labs-row-title");
            Label desc = new Label(h.description());
            desc.setWrapText(true);
            desc.getStyleClass().add("labs-sub");
            Label count = new Label(h.current() + " / " + h.target());
            count.getStyleClass().add("labs-sub");
            VBox textCol = new VBox(3, title, desc, count);
            HBox row = new HBox(10, icon, textCol);
            row.setAlignment(Pos.CENTER_LEFT);
            card.getChildren().add(row);
        }
        AvButton open = new AvButton("View all", AvButton.Kind.GHOST);
        open.setOnAction(e -> select("achievements"));
        card.getChildren().add(open);
        return card;
    }

    /** Honest stand-in for "Recently Played": this launcher doesn't track per-instance recency or hours, so
     *  rather than fabricate that, this shows what's real \u2014 the versions actually installed. */
    private VBox overviewVersionsCard() {
        VBox card = new VBox(6);
        card.getStyleClass().add("labs-card");
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        card.getChildren().add(sectionLabel("INSTALLED VERSIONS"));
        java.nio.file.Path mc = com.astrolauncher.diagnostics.DiagnosticsSupport.minecraftDir(ctx.settings);
        List<String> ids = com.astrolauncher.diagnostics.DiagnosticsSupport.installedVersionIds(mc);
        if (ids.isEmpty()) {
            card.getChildren().add(makeSub("No versions installed yet."));
        } else {
            for (String id : ids.stream().limit(3).toList()) {
                Label row = new Label("\u25B8 " + id + "  (" + com.astrolauncher.diagnostics.DiagnosticsSupport.loaderOf(id) + ")");
                row.getStyleClass().add("labs-sub");
                card.getChildren().add(row);
            }
            if (ids.size() > 3) card.getChildren().add(makeSub("+" + (ids.size() - 3) + " more"));
        }
        AvButton open = new AvButton("Open Library", AvButton.Kind.GHOST);
        open.setOnAction(e -> select("library"));
        card.getChildren().add(open);
        return card;
    }

    /** Teaser using the one real number this launcher has for the year: lifetime verified hours. No
     *  month-by-month recap exists (nothing records daily history yet), so this doesn't pretend to have one. */
    private VBox overviewWrappedCard(RankService.Lifetime life) {
        VBox card = new VBox(8);
        card.setPadding(new Insets(14));
        card.setEffect(cardShadow());
        card.setStyle("-fx-background-color: linear-gradient(to bottom right, rgba(136,100,255,0.35), rgba(30,27,75,0.35));"
                + "-fx-background-radius: 16; -fx-border-color: rgba(160,200,255,0.2); -fx-border-radius: 16;");
        Label kicker = new Label("ASTRO WRAPPED");
        kicker.getStyleClass().add("labs-kicker");
        Label headline = new Label(hours(life.verifiedMs()) + " hours played");
        headline.getStyleClass().add("labs-name");
        Label note = new Label("Your full recap needs month-by-month history, which isn't tracked yet \u2014 "
                + "this shows what's real today.");
        note.setWrapText(true);
        note.getStyleClass().add("labs-sub");
        AvButton view = new AvButton("View Wrapped", AvButton.Kind.PRIMARY);
        view.setOnAction(e -> select("wrapped"));
        card.getChildren().addAll(kicker, headline, note, view);
        return card;
    }

    private Node comingSoon(String title, String blurb, List<String> needs) {
        VBox box = new VBox(14);
        box.getStyleClass().add("labs-card");
        box.setPadding(new Insets(28));
        box.setMaxWidth(560);
        Label kicker = new Label("COMING SOON");
        kicker.getStyleClass().add("labs-kicker");
        Label h = new Label(title);
        h.getStyleClass().add("labs-name");
        Label b = new Label(blurb);
        b.setWrapText(true);
        b.getStyleClass().add("labs-sub");
        VBox needList = new VBox(6, sectionLabel("Still needed"));
        for (String n : needs) {
            Label l = new Label("\u2022 " + n);
            l.setWrapText(true);
            l.getStyleClass().add("labs-sub");
            needList.getChildren().add(l);
        }
        box.getChildren().addAll(kicker, h, b, needList);
        return scroll(box);
    }

    // ─────────────────────────────────────────────────────────── Passport

    private Node passportTab() {
        StackPane card = new StackPane();
        card.getStyleClass().add("labs-card");
        card.setMinSize(520, 300);
        card.setPrefSize(520, 300);
        card.setMaxSize(520, 300);

        Account acct = activeAccount();
        String name = acct != null && acct.username != null ? acct.username : "Player";
        RankSnapshot snap = RankService.get().snapshot();
        RankService.Lifetime life = RankService.get().lifetime();

        // Full 3D player standing on the left edge of the card (drag it to turn it).
        SkinModel3D model = new SkinModel3D(150, 270);
        StackPane.setAlignment(model, Pos.BOTTOM_LEFT);
        StackPane.setMargin(model, new Insets(0, 0, 4, 10));

        Label title = new Label("ASTRO PASSPORT");
        title.getStyleClass().add("labs-kicker");
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().addAll("labs-name", "player-name-grad");
        nameLabel.setMaxWidth(280);
        nameLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        Label rank = new Label(snap.signedIn()
                ? snap.standing().label() + "  \u00B7  " + String.format(Locale.US, "%,d", snap.ap()) + " AP"
                : "Unranked");
        rank.getStyleClass().add("labs-rank");

        HBox stats = new HBox(26,
                stat(hours(life.verifiedMs()), "HOURS PLAYED"),
                stat(String.valueOf(life.sessions()), "SESSIONS"),
                stat(String.valueOf(life.questsDone()), "QUESTS DONE"));

        VBox right = new VBox(8, title, nameLabel, rank, stats);
        right.setAlignment(Pos.CENTER_LEFT);
        Label foot = new Label("Astro Launcher");
        foot.getStyleClass().add("labs-foot");
        StackPane.setAlignment(foot, Pos.TOP_RIGHT);
        StackPane.setMargin(foot, new Insets(14, 18, 0, 0));

        // The text sits on a dark glass panel at the bottom so the artwork stays visible above it.
        HBox body = new HBox(right);
        body.setAlignment(Pos.CENTER_LEFT);
        StackPane panel = new StackPane(body);
        panel.getStyleClass().add("labs-panel");
        panel.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);
        StackPane.setMargin(panel, new Insets(0, 16, 16, 172));
        card.getChildren().addAll(panel, model, foot);

        loadModel(model, acct);
        return exportable(card, "Your shareable player card. Save it or copy it and post it anywhere.", "astro-passport", null);
    }

    // ─────────────────────────────────────────────────────────── Wrapped

    private Node wrappedTab() {
        StackPane card = new StackPane();
        card.getStyleClass().add("labs-card");
        card.setMinSize(520, 340);
        card.setPrefSize(520, 340);
        card.setMaxSize(520, 340);

        RankSnapshot snap = RankService.get().snapshot();
        RankService.Lifetime life = RankService.get().lifetime();
        double hrs = life.verifiedMs() / 3_600_000.0;

        Label title = new Label("YOUR ASTRO WRAPPED");
        title.getStyleClass().add("labs-kicker");
        Label big = new Label(hours(life.verifiedMs()) + " hours");
        big.getStyleClass().addAll("labs-big", "player-name-grad");
        Label fun = new Label(snap.signedIn() || hrs > 0
                ? funLine(hrs)
                : "Sign in with Astro ID and play a little. Your recap fills in as you go.");
        fun.getStyleClass().add("labs-sub");
        fun.setWrapText(true);

        HBox stats = new HBox(26,
                stat(String.valueOf(life.sessions()), "SESSIONS"),
                stat(String.valueOf(life.questsDone()), "QUESTS DONE"),
                stat(snap.signedIn() ? String.format(Locale.US, "%,d", snap.ap()) : "-", "ASTRO POINTS"),
                stat(snap.signedIn() ? snap.standing().label() : "Unranked", "RANK"));

        VBox body = new VBox(8, title, big, fun, stats);
        body.setAlignment(Pos.CENTER_LEFT);
        StackPane panel = new StackPane(body);
        panel.getStyleClass().add("labs-panel");
        panel.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(panel, Pos.BOTTOM_CENTER);
        StackPane.setMargin(panel, new Insets(0, 16, 16, 16));
        Label foot = new Label("Astro Launcher");
        foot.getStyleClass().add("labs-foot");
        StackPane.setAlignment(foot, Pos.TOP_RIGHT);
        StackPane.setMargin(foot, new Insets(14, 18, 0, 0));
        card.getChildren().addAll(panel, foot);
        return exportable(card, "Your lifetime stats in one card. Share it.", "astro-wrapped", null);
    }

    private static String funLine(double hrs) {
        if (hrs < 1) return "Just getting started. The first hour is the best one.";
        int movies = (int) Math.round(hrs / 2.0);
        int days = (int) Math.floor(hrs / 24.0);
        if (days >= 1) return "That is about " + days + " full day" + (days == 1 ? "" : "s")
                + " of Minecraft, or roughly " + movies + " movies back to back.";
        return "That is roughly " + Math.max(1, movies) + " movie" + (movies <= 1 ? "" : "s") + " worth of Minecraft.";
    }

    // ─────────────────────────────────────────────────────────── Server Hub

    private Node hubTab() {
        VBox list = new VBox(8);
        Label status = new Label("Testing your servers\u2026");
        status.getStyleClass().add("labs-sub");
        AvButton retest = new AvButton("Test again", AvButton.Kind.GHOST);

        Runnable run = () -> {
            list.getChildren().clear();
            retest.setDisable(true);
            status.setText("Testing your servers\u2026");
            List<ServerEntry> servers = new ArrayList<>();
            try {
                servers.addAll(new ServerRepository().load());
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Could not load saved servers: " + e.getMessage());
            }
            boolean hasPinoy = false;
            for (ServerEntry s : servers) if (s.address != null && s.address.toLowerCase(Locale.ROOT).contains("pinoy-craft")) hasPinoy = true;
            if (!hasPinoy) servers.add(new ServerEntry("pinoycraft", "PINOYCraft", PINOY_ADDRESS));
            final List<ServerEntry> toTest = servers;

            CompletableFuture.supplyAsync(() -> {
                List<Object[]> out = new ArrayList<>();
                for (ServerEntry s : toTest) {
                    ServerPinger.PingResult r;
                    try {
                        r = ServerPinger.ping(s.address);
                    } catch (Exception e) {
                        r = null;
                    }
                    out.add(new Object[] {s, r});
                }
                return out;
            }).thenAccept(results -> Platform.runLater(() -> {
                results.sort(Comparator.comparingInt(o -> {
                    ServerPinger.PingResult r = (ServerPinger.PingResult) o[1];
                    return r != null && r.online ? r.pingMs : Integer.MAX_VALUE;
                }));
                boolean first = true;
                int online = 0;
                for (Object[] o : results) {
                    ServerEntry s = (ServerEntry) o[0];
                    ServerPinger.PingResult r = (ServerPinger.PingResult) o[1];
                    boolean up = r != null && r.online;
                    if (up) online++;
                    list.getChildren().add(serverRow(s, r, up && first));
                    if (up) first = false;
                }
                status.setText(online == 0
                        ? "No server answered. Check your connection."
                        : online + " of " + results.size() + " servers online. Lowest ping first.");
                retest.setDisable(false);
            }));
        };
        retest.setOnAction(e -> run.run());
        run.run();

        VBox box = new VBox(12, status, retest, list);
        return scroll(box);
    }

    private Node serverRow(ServerEntry s, ServerPinger.PingResult r, boolean best) {
        Label name = new Label(s.name != null ? s.name : s.address);
        name.getStyleClass().add("labs-row-title");
        Label addr = new Label(s.address);
        addr.getStyleClass().add("labs-sub");
        VBox left = new VBox(2, name, addr);
        HBox.setHgrow(left, Priority.ALWAYS);

        boolean up = r != null && r.online;
        Label ping = new Label(up ? r.pingMs + " ms" : "Offline");
        ping.getStyleClass().addAll("labs-ping", up ? "labs-ok" : "labs-bad");
        Label players = new Label(up ? r.onlinePlayers + "/" + r.maxPlayers + " players" : "");
        players.getStyleClass().add("labs-sub");

        HBox row = new HBox(16, left, players, ping);
        row.setAlignment(Pos.CENTER_LEFT);
        if (best) {
            Label badge = new Label("BEST FOR YOU");
            badge.getStyleClass().add("labs-badge");
            row.getChildren().add(0, badge);
        }
        AvButton copy = new AvButton("Copy IP", AvButton.Kind.GHOST);
        copy.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(s.address);
            Clipboard.getSystemClipboard().setContent(cc);
        });
        row.getChildren().add(copy);
        row.getStyleClass().add("labs-row");
        return row;
    }

    // ─────────────────────────────────────────────────────────── Health

    private Node healthTab() {
        Node n = scroll(new AstroHealthPanel(ctx).build());
        if (n instanceof ScrollPane sp) {
            sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);   // fit the width, never scroll sideways
        }
        return n;
    }

    // ─────────────────────────────────────────────────────────── Backups

    private static final java.time.format.DateTimeFormatter BACKUP_WHEN =
            java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm");

    private Node backupsTab() {
        VBox box = new VBox(12);
        Label status = new Label();
        status.getStyleClass().add("labs-sub");
        VBox legacyBanner = new VBox(8);
        VBox worlds = new VBox(8);
        VBox saved = new VBox(8);

        com.astrolauncher.backup.BackupService svc =
                new com.astrolauncher.backup.BackupService(com.astrolauncher.diagnostics.DiagnosticsSupport.backupRoot(ctx.settings));

        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            worlds.getChildren().clear();
            saved.getChildren().clear();
            legacyBanner.getChildren().clear();
            Path mc = mcDir();
            if (mc == null) {
                status.setText("Choose your Minecraft folder in Settings first.");
                return;
            }
            Path saves = mc.resolve("saves");
            List<Path> dirs = new ArrayList<>();
            if (Files.isDirectory(saves)) {
                try (Stream<Path> s = Files.list(saves)) {
                    s.filter(Files::isDirectory).sorted().forEach(dirs::add);
                } catch (IOException e) {
                    AppLogger.get().warn(TAG, "Could not list worlds: " + e.getMessage());
                }
            }
            status.setText(dirs.isEmpty()
                    ? "No worlds found in " + saves
                    : "Back up a world before you try something risky. Restoring also saves a copy of the current world first.");
            for (Path w : dirs) {
                Label n = new Label(w.getFileName().toString());
                n.getStyleClass().add("labs-row-title");
                HBox.setHgrow(n, Priority.ALWAYS);
                n.setMaxWidth(Double.MAX_VALUE);
                AvButton b = new AvButton("Back up now", AvButton.Kind.PRIMARY);
                b.setOnAction(e -> {
                    b.setDisable(true);
                    status.setText("Backing up " + w.getFileName() + "\u2026");
                    CompletableFuture.supplyAsync(() -> {
                        try {
                            return svc.backupWorld(w, null);
                        } catch (IOException ex) {
                            AppLogger.get().warn(TAG, "Backup failed: " + ex.getMessage());
                            return null;
                        }
                    }).whenComplete((info, err) -> Platform.runLater(() -> {
                        status.setText(err != null || info == null
                                ? "Backup failed. See the log for details."
                                : "Saved " + info.file().getFileName());
                        refresh[0].run();
                    }));
                });
                HBox row = new HBox(12, n, b);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("labs-row");
                worlds.getChildren().add(row);
            }

            // One-time offer to bring in backups made by this page's old (pre-manifest) backup code, so
            // they can be verified/restored through the same path as everything else instead of sitting
            // in a second, unmanaged location forever.
            List<com.astrolauncher.backup.LegacyBackups.Found> legacy = com.astrolauncher.backup.LegacyBackups.notYetImported(
                    com.astrolauncher.backup.LegacyBackups.scan(mc), ctx.settings.importedLegacyBackups);
            if (!legacy.isEmpty()) {
                long totalBytes = legacy.stream().mapToLong(com.astrolauncher.backup.LegacyBackups.Found::sizeBytes).sum();
                Label msg = new Label(legacy.size() + (legacy.size() == 1 ? " backup" : " backups")
                        + " from before Astro's current backup system ("
                        + com.astrolauncher.update.incremental.IncrementalUpdater.formatBytes(totalBytes)
                        + ") can be brought in here so they show up below and can be verified and restored. "
                        + "The original files are kept untouched.");
                msg.setWrapText(true);
                msg.getStyleClass().add("labs-sub");
                HBox.setHgrow(msg, Priority.ALWAYS);
                msg.setMaxWidth(Double.MAX_VALUE);
                AvButton importBtn = new AvButton("Import", AvButton.Kind.PRIMARY);
                importBtn.setOnAction(e -> {
                    importBtn.setDisable(true);
                    msg.setText("Importing\u2026");
                    CompletableFuture.runAsync(() -> {
                        for (com.astrolauncher.backup.LegacyBackups.Found f : legacy) {
                            try {
                                svc.importLegacy(f.zip(), f.world(), f.createdAt());
                                ctx.settings.importedLegacyBackups.add(f.zip().toAbsolutePath().toString());
                            } catch (IOException ex) {
                                AppLogger.get().warn(TAG, "Could not import legacy backup " + f.zip() + ": " + ex.getMessage());
                            }
                        }
                        ctx.settingsRepository.save(ctx.settings);
                    }).whenComplete((v, err) -> Platform.runLater(refresh[0]));
                });
                HBox row = new HBox(12, msg, importBtn);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("labs-row");
                legacyBanner.getChildren().add(row);
            }

            List<com.astrolauncher.backup.BackupService.Info> infos = svc.listAll();
            for (com.astrolauncher.backup.BackupService.Info info : infos) {
                Label n = new Label(info.world() + " \u2014 " + BACKUP_WHEN.format(
                        java.time.LocalDateTime.ofInstant(info.created(), java.time.ZoneId.systemDefault())));
                n.getStyleClass().add("labs-row-title");
                HBox.setHgrow(n, Priority.ALWAYS);
                n.setMaxWidth(Double.MAX_VALUE);
                Label size = new Label(com.astrolauncher.update.incremental.IncrementalUpdater.formatBytes(info.sizeBytes()));
                size.getStyleClass().add("labs-sub");
                AvButton verify = new AvButton("Verify", AvButton.Kind.GHOST);
                verify.setOnAction(e -> {
<<<<<<< HEAD
                    com.astrolauncher.backup.BackupService.VerifyResult r = svc.verify(info.file());
                    Alert result = new Alert(r.ok() ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR,
                            r.ok() ? "This backup is intact." : String.join("\n", r.problems()));
=======
                    java.util.Optional<Boolean> ok = verifyBackup(z);
                    Alert result = new Alert(ok.isEmpty() ? Alert.AlertType.INFORMATION
                            : (ok.get() ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR),
                            ok.isEmpty() ? "No checksum was recorded for this backup (made before checksums were added), so it can't be verified."
                                    : (ok.get() ? "Checksum matches \u2014 this backup is intact."
                                            : "Checksum does NOT match. This backup file may be corrupted."));
>>>>>>> origin/main
                    result.setTitle("Verify backup");
                    result.showAndWait();
                });
                AvButton restore = new AvButton("Restore", AvButton.Kind.GHOST);
                restore.setOnAction(e -> {
                    Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                            "Restore " + info.world() + " from " + BACKUP_WHEN.format(
                                    java.time.LocalDateTime.ofInstant(info.created(), java.time.ZoneId.systemDefault())) + "?\n"
                                    + "The current version of that world is renamed (not deleted) first.",
                            ButtonType.OK, ButtonType.CANCEL);
                    a.setHeaderText(null);
                    a.setTitle("Restore world");
                    if (a.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
                    status.setText("Restoring\u2026");
                    CompletableFuture.runAsync(() -> {
                        try {
                            svc.restore(info.file(), mc.resolve("saves"), null, true);
                            Platform.runLater(() -> status.setText("Restored " + info.world()));
                        } catch (IOException ex) {
                            AppLogger.get().warn(TAG, "Restore failed: " + ex.getMessage());
                            Platform.runLater(() -> status.setText("Restore failed: " + ex.getMessage()));
                        }
                        Platform.runLater(refresh[0]);
                    });
                });
                AvButton del = new AvButton("Delete", AvButton.Kind.GHOST);
                del.setOnAction(e -> {
<<<<<<< HEAD
                    svc.delete(info);
=======
                    try {
                        Files.deleteIfExists(z);
                        Files.deleteIfExists(sha256SidecarFor(z));
                    } catch (IOException ex) { AppLogger.get().warn(TAG, "Delete failed: " + ex.getMessage()); }
>>>>>>> origin/main
                    refresh[0].run();
                });
                HBox row = new HBox(12, n, size, verify, restore, del);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("labs-row");
                saved.getChildren().add(row);
            }
            if (infos.isEmpty() && !dirs.isEmpty()) {
                Label none = new Label("No backups yet.");
                none.getStyleClass().add("labs-sub");
                saved.getChildren().add(none);
            }
        };
        refresh[0].run();

        Label h1 = new Label("WORLDS");
        h1.getStyleClass().add("av-section-title");
        Label h2 = new Label("BACKUPS");
        h2.getStyleClass().add("av-section-title");
        box.getChildren().addAll(status, legacyBanner, h1, worlds, h2, saved);
        return scroll(box);
    }

    /** Loads a bundled image from the classpath, or null if it's missing/invalid. Never throws. */
    private static Image loadClasspathImageStatic(String path) {
        try (InputStream in = LabsPage.class.getResourceAsStream(path)) {
            if (in == null) return null;
            Image img = new Image(in);
            return img.isError() ? null : img;
        } catch (Exception e) {
            return null;
        }
    }

    private Path mcDir() {
        String d = ctx.settings.minecraftDirectory;
        if (d == null || d.isBlank()) return null;
        return Path.of(d);
    }

<<<<<<< HEAD
=======
    private static Path backupWorld(Path mc, Path world) {
        try {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path dir = mc.resolve("astro-backups").resolve(world.getFileName().toString());
            Files.createDirectories(dir);
            Path zip = dir.resolve(world.getFileName() + "_" + stamp + ".zip");
            java.security.MessageDigest digest = sha256();
            try (OutputStream rawOut = Files.newOutputStream(zip);
                 OutputStream out = digest != null ? new java.security.DigestOutputStream(rawOut, digest) : rawOut;
                 ZipOutputStream zos = new ZipOutputStream(out);
                 Stream<Path> walk = Files.walk(world)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (Files.isDirectory(p)) continue;
                    if (p.getFileName().toString().equals("session.lock")) continue;   // held open by a running game
                    String entry = world.getFileName() + "/" + world.relativize(p).toString().replace('\\', '/');
                    try {
                        zos.putNextEntry(new ZipEntry(entry));
                        Files.copy(p, zos);
                        zos.closeEntry();
                    } catch (IOException skip) {
                        AppLogger.get().warn(TAG, "Skipped " + p + ": " + skip.getMessage());
                    }
                }
            }
            // Record the checksum alongside the zip so "Verify" can detect later corruption/tampering
            // even after the app restarts. Best-effort: a failure here doesn't invalidate the backup.
            if (digest != null) {
                try {
                    Files.writeString(sha256SidecarFor(zip), toHex(digest.digest()));
                } catch (IOException e) {
                    AppLogger.get().warn(TAG, "Could not write checksum for " + zip + ": " + e.getMessage());
                }
            }
            return zip;
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Backup failed: " + e.getMessage());
            return null;
        }
    }

    private static Path sha256SidecarFor(Path zip) {
        return zip.resolveSibling(zip.getFileName().toString() + ".sha256");
    }

    private static java.security.MessageDigest sha256() {
        try {
            return java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            return null; // every standard JVM has SHA-256; this is just defensive
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /**
     * Recomputes a backup zip's SHA-256 and compares it to the checksum recorded at backup time.
     * Returns empty if there's no recorded checksum to compare against (e.g. a backup made before
     * this check existed) rather than reporting a false positive or negative.
     */
    private static java.util.Optional<Boolean> verifyBackup(Path zip) {
        Path sidecar = sha256SidecarFor(zip);
        if (!Files.isRegularFile(sidecar)) return java.util.Optional.empty();
        try {
            String recorded = Files.readString(sidecar).strip();
            java.security.MessageDigest digest = sha256();
            if (digest == null) return java.util.Optional.empty();
            try (InputStream in = Files.newInputStream(zip)) {
                byte[] buf = new byte[8192];
                int read;
                while ((read = in.read(buf)) != -1) digest.update(buf, 0, read);
            }
            return java.util.Optional.of(toHex(digest.digest()).equalsIgnoreCase(recorded));
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not verify " + zip + ": " + e.getMessage());
            return java.util.Optional.of(false);
        }
    }

    private void restoreWorld(Path mc, Path zip, Label status, Runnable refresh) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                "Restore " + zip.getFileName() + "?\nThe current version of that world is backed up first, then replaced.",
                ButtonType.OK, ButtonType.CANCEL);
        a.setHeaderText(null);
        a.setTitle("Restore world");
        if (a.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        status.setText("Restoring\u2026");
        CompletableFuture.runAsync(() -> {
            try {
                Path saves = mc.resolve("saves").toAbsolutePath().normalize();
                String worldName = null;
                try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
                    ZipEntry e = zin.getNextEntry();
                    if (e != null) worldName = e.getName().split("/")[0];
                }
                if (worldName == null || worldName.isBlank()) throw new IOException("Empty backup");
                Path target = saves.resolve(worldName).normalize();
                if (!target.startsWith(saves)) throw new IOException("Unsafe backup");
                if (Files.isDirectory(target)) {
                    Path safety = backupWorld(mc, target);
                    if (safety == null) throw new IOException("Could not back up the current world, so nothing was changed");
                    deleteTree(target);
                }
                try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
                    ZipEntry e;
                    while ((e = zin.getNextEntry()) != null) {
                        Path out = saves.resolve(e.getName()).normalize();
                        if (!out.startsWith(saves)) throw new IOException("Unsafe entry " + e.getName());
                        if (e.isDirectory()) {
                            Files.createDirectories(out);
                        } else {
                            Files.createDirectories(out.getParent());
                            Files.copy(zin, out, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                }
                Platform.runLater(() -> status.setText("Restored " + zip.getFileName()));
            } catch (Exception ex) {
                AppLogger.get().warn(TAG, "Restore failed: " + ex.getMessage());
                Platform.runLater(() -> status.setText("Restore failed: " + ex.getMessage()));
            }
            Platform.runLater(refresh);
        });
    }

    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> w = Files.walk(root)) {
            List<Path> all = new ArrayList<>();
            w.forEach(all::add);
            all.sort(Comparator.reverseOrder());
            for (Path p : all) Files.deleteIfExists(p);
        }
    }

    private static String megabytes(Path p) {
        try {
            return String.format(Locale.US, "%.1f MB", Files.size(p) / 1_048_576.0);
        } catch (IOException e) {
            return "";
        }
    }

>>>>>>> origin/main
    // ─────────────────────────────────────────────────────────── shared bits

    private Node scroll(Node n) {
        ScrollPane sp = new ScrollPane(n);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private Node stat(String value, String label) {
        Label v = new Label(value);
        v.getStyleClass().add("labs-stat");
        Label l = new Label(label);
        l.getStyleClass().add("labs-stat-label");
        return new VBox(2, v, l);
    }

    private static String hours(long ms) {
        double h = ms / 3_600_000.0;
        return h >= 100 ? String.valueOf(Math.round(h)) : String.format(Locale.US, "%.1f", h);
    }

    private Account activeAccount() {
        String id = ctx.settings.activeAccountId;
        if (id == null) return null;
        return ctx.accountRepository.load().stream().filter(a -> id.equals(a.id)).findFirst().orElse(null);
    }

    private void loadModel(SkinModel3D model, Account acct) {
        if (acct == null) {
            model.showEmpty("No account");
            return;
        }
        model.showLoading();
        PlayerSkinSource.load(() -> acct).whenComplete((prepared, err) -> Platform.runLater(() -> {
            if (err != null || prepared == null) {
                model.showEmpty("Skin unavailable");
                return;
            }
            model.show(prepared);
        }));
    }

    // ─────────────────────────────────────────────────────────── themes

    private static final java.util.Map<String, javafx.scene.image.Image> THEME_IMAGES = new java.util.HashMap<>();

    /** Background layer for a card or a preview tile: artwork (cover-fitted) or a gradient, with a dark scrim. */
    private static Node themeLayer(LabsThemes.Theme t, double w, double h, double arc, double scrimBottom) {
        StackPane layer = new StackPane();
        layer.setMinSize(w, h);
        layer.setPrefSize(w, h);
        layer.setMaxSize(w, h);
        layer.setStyle("-fx-background-color: " + t.gradientCss() + ";");
        javafx.scene.image.Image img = null;
        if (t.image() != null) {
            // A background bundled with the launcher (/images/themes/*.jpg). Decoded once per size and shared,
            // because the picker rebuilds every tile on each click and there are dozens of them.
            java.net.URL res = LabsPage.class.getResource("/images/" + t.image());
            if (res != null) {
                String key = t.image() + "@" + w + "x" + h;
                javafx.scene.image.Image cached = THEME_IMAGES.get(key);
                if (cached == null) {
                    cached = new javafx.scene.image.Image(res.toExternalForm(), w * 2, h * 2, true, true, true);
                    THEME_IMAGES.put(key, cached);
                }
                if (cached.isError()) THEME_IMAGES.remove(key); else img = cached;
            }
        }
        if (img == null && t.previewUrl() != null && !t.previewUrl().isBlank()) {
            // A background that came from the server catalog: load it over the network, in the
            // background, like every other remote image in the app (e.g. CapePreview).
            try {
                javafx.scene.image.Image loaded = new javafx.scene.image.Image(t.previewUrl(), w * 2, h * 2, true, true, true);
                img = loaded;
            } catch (Exception ignored) { }
        }
        if (img != null) {
            final javafx.scene.image.Image loadedImg = img; // lambdas below need an effectively-final capture
            javafx.scene.image.ImageView iv = new javafx.scene.image.ImageView(loadedImg);
            Region scrim = new Region();
            scrim.setStyle("-fx-background-color: linear-gradient(to bottom, rgba(8,5,30,0.0) 35%, rgba(8,5,30," + scrimBottom + ") 100%);");
            iv.setPreserveRatio(false);
            iv.setSmooth(true);
            Runnable fit = () -> {
                double iw = loadedImg.getWidth(), ih = loadedImg.getHeight();
                if (iw <= 0 || ih <= 0) return;
                double scale = Math.max(w / iw, h / ih);
                iv.setFitWidth(iw * scale);
                iv.setFitHeight(ih * scale);
            };
            if (loadedImg.getProgress() >= 1.0 && !loadedImg.isError()) fit.run();
            else loadedImg.progressProperty().addListener((o, was, now) -> { if (now.doubleValue() >= 1.0 && !loadedImg.isError()) fit.run(); });
            layer.getChildren().addAll(iv, scrim);
        }
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle(w, h);
        clip.setArcWidth(arc);
        clip.setArcHeight(arc);
        layer.setClip(clip);
        layer.setMouseTransparent(true);
        return layer;
    }

    private void applyTheme(StackPane card, LabsThemes.Theme t) {
        card.getChildren().removeIf(n -> "theme-bg".equals(n.getUserData()));
        Node layer = themeLayer(t, card.getPrefWidth(), card.getPrefHeight(), 44, 0.55);
        layer.setUserData("theme-bg");
        card.getChildren().add(0, layer);
    }

    /** Row of background tiles under a card: pick an owned one, buy one with credits, or see how to unlock it. */
    private Node themeBar(StackPane card) {
        javafx.scene.layout.TilePane row = new javafx.scene.layout.TilePane(10, 10);
        row.setPrefColumns(2);
        row.setPadding(new Insets(2, 4, 8, 2));
        javafx.scene.layout.FlowPane chipRow = new javafx.scene.layout.FlowPane(6, 6);
        chipRow.getStyleClass().add("store-cat-row");
        Object[] filter = new Object[1]; // null = All, else a ThemeArt.Category
        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            RankSnapshot snap = RankService.get().snapshot();
            RankService.Lifetime life = RankService.get().lifetime();
            LabsThemes.Theme current = themes.selected(life);
            List<LabsThemes.Theme> all = themes.all();
            if (!themes.unlocked(current, snap, life)) current = all.isEmpty() ? current : all.get(0);
            applyTheme(card, current);
            refreshCredits();

            java.util.Map<ThemeArt.Category, Integer> counts = new java.util.EnumMap<>(ThemeArt.Category.class);
            for (LabsThemes.Theme t : all) counts.merge(ThemeArt.categoryOf(t.id(), t.name()), 1, Integer::sum);
            if (filter[0] instanceof ThemeArt.Category fc && !counts.containsKey(fc)) filter[0] = null;
            List<CategoryUi.Chip> chips = new ArrayList<>();
            chips.add(new CategoryUi.Chip("All  " + all.size(), null));
            for (ThemeArt.Category c : ThemeArt.order()) {
                Integer n = counts.get(c);
                if (n != null) chips.add(new CategoryUi.Chip(c.label + "  " + n, c));
            }
            CategoryUi.fill(chipRow, chips, filter[0], key -> { filter[0] = key; rebuild[0].run(); });

            row.getChildren().clear();
            for (LabsThemes.Theme t : all) {
                if (filter[0] != null && filter[0] != ThemeArt.categoryOf(t.id(), t.name())) continue;
                boolean open = themes.unlocked(t, snap, life);
                StackPane tile = new StackPane();
                tile.setMinSize(128, 84);
                tile.setPrefSize(128, 84);
                tile.setMaxSize(128, 84);
                Node bg = themeLayer(t, 128, 84, 18, 0.7);
                Label name = new Label(t.name());
                name.getStyleClass().add("labs-tile-name");
                String need = t.kind() == LabsThemes.Kind.STORE
                        ? "Store \u00B7 " + livePrice.getOrDefault(LabsThemes.storeId(t), String.format("$%.2f", t.need() / 100.0))
                        : LabsThemes.requirement(t);
                Label sub = new Label(open ? (t.id().equals(current.id()) ? "Selected" : "Unlocked") : need);
                sub.getStyleClass().add(open ? "labs-tile-open" : "labs-tile-locked");
                VBox text = new VBox(1, name, sub);
                text.setAlignment(Pos.BOTTOM_LEFT);
                text.setPadding(new Insets(8));
                tile.getChildren().addAll(bg, text);
                tile.getStyleClass().add("labs-tile");
                if (t.id().equals(current.id())) tile.getStyleClass().add("labs-tile-selected");
                if (!open) bg.setOpacity(0.55);
                tile.setCursor(javafx.scene.Cursor.HAND);
                tile.setOnMouseClicked(e -> {
                    if (open) {
                        themes.select(t, life);
                    } else if (t.kind() == LabsThemes.Kind.CREDITS) {
                        int bal = themes.balance(life);
                        if (bal < t.need()) {
                            info("Not enough credits", t.name() + " costs " + t.need() + " Astro Credits. You have " + bal
                                    + ".\nPlay more to earn them: 20 per verified hour and 25 per finished quest.");
                            return;
                        }
                        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                                "Unlock " + t.name() + " for " + t.need() + " Astro Credits?", ButtonType.OK, ButtonType.CANCEL);
                        a.setHeaderText(null);
                        a.setTitle("Unlock theme");
                        if (a.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
                        if (themes.buy(t, life)) themes.select(t, life);
                    } else if (t.kind() == LabsThemes.Kind.STORE) {
                        buyTheme(t, rebuild[0]);
                        return;
                    } else {
                        info("Locked", t.name() + ": " + LabsThemes.requirement(t) + " to unlock this background.");
                        return;
                    }
                    rebuild[0].run();
                });
                row.getChildren().add(tile);
            }
        };
        rebuild[0].run();
        refreshStore(rebuild[0]);   // what the account owns in the Store + the live prices
        ScrollPane sp = new ScrollPane(row);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sp.setMinWidth(300);
        sp.setPrefWidth(300);
        sp.setMaxWidth(300);
        sp.setPrefViewportHeight(card.getPrefHeight() + 60);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox box = new VBox(8, chipRow, sp);
        box.setMinWidth(300);
        box.setPrefWidth(300);
        box.setMaxWidth(300);
        return box;
    }

    // ─────────────────────────────────────────────────── Store backgrounds

    private final java.util.Map<String, String> livePrice = new java.util.HashMap<>();
    private javafx.animation.Timeline ownershipPoll;
    private int pollTicks;

    /** Loads the backgrounds' live prices and which of them the signed-in account owns, then runs {@code after} on the FX thread. */
    private void refreshStore(Runnable after) {
        com.astrolauncher.store.AstroId astro = com.astrolauncher.store.AstroId.get();
        com.astrolauncher.store.StoreApi api = astro.api();
        api.themeCatalog().whenComplete((list, err) -> {
            if (err == null && list != null) {
                // The source of truth for which backgrounds exist: anything the server is selling
                // under kind "theme" shows up here, not just the curated set baked into the launcher.
                themes.setStoreCatalog(list);
                for (com.astrolauncher.store.StoreApi.CapeItem c : list) if (c.id != null) livePrice.put(c.id, c.priceLabel());
            }
            if (!astro.isSignedIn()) { themes.setStoreOwned(null); Platform.runLater(after); return; }
            api.wardrobe().whenComplete((w, e2) -> {
                if (e2 == null && w != null) themes.setStoreOwned(w.owned);
                Platform.runLater(after);
            });
        });
    }

    /** Confirm, open the Store checkout in the browser, then watch the account until the background shows up as owned. */
    private void buyTheme(LabsThemes.Theme t, Runnable after) {
        com.astrolauncher.store.AstroId astro = com.astrolauncher.store.AstroId.get();
        if (!astro.isSignedIn()) {
            info("Sign in to buy", "Sign in with your Astro ID (Accounts page) to buy " + t.name() + ".");
            return;
        }
        String price = livePrice.getOrDefault(LabsThemes.storeId(t), String.format("$%.2f", t.need() / 100.0));
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                "Buy the " + t.name() + " background for " + price + "?\nCheckout opens in your browser; "
                        + "the background unlocks here as soon as the payment goes through.",
                ButtonType.OK, ButtonType.CANCEL);
        a.setHeaderText(null);
        a.setTitle("Buy background");
        if (a.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        astro.api().checkoutUrl(LabsThemes.storeId(t)).whenComplete((url, err) -> Platform.runLater(() -> {
            if (err != null) {
                Throwable r = err; while (r.getCause() != null && r.getCause() != r) r = r.getCause();
                info("Couldn't start checkout", r.getMessage() == null ? "Please try again." : r.getMessage());
                return;
            }
            try {
                if (url != null && java.awt.Desktop.isDesktopSupported()
                        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
                }
            } catch (Exception e) { AppLogger.get().warn(TAG, "Could not open the browser: " + e.getMessage()); }
            watchOwnership(t, after);
        }));
    }

    private void watchOwnership(LabsThemes.Theme t, Runnable after) {
        if (ownershipPoll != null) ownershipPoll.stop();
        pollTicks = 0;
        ownershipPoll = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(4), e ->
                refreshStore(() -> {
                    after.run();
                    boolean owned = themes.unlocked(t, RankService.get().snapshot(), RankService.get().lifetime());
                    if (owned || ++pollTicks > 75) { ownershipPoll.stop(); }
                })));
        ownershipPoll.setCycleCount(javafx.animation.Animation.INDEFINITE);
        ownershipPoll.play();
    }

    private static void info(String title, String text) {
        Alert a = new Alert(Alert.AlertType.INFORMATION, text, ButtonType.OK);
        a.setHeaderText(null);
        a.setTitle(title);
        a.showAndWait();
    }

    /** A card with Save / Copy buttons that render it to a 2x PNG. */
    private Node exportable(StackPane card, String hint, String fileBase, Node extra) {
        Label h = new Label(hint);
        h.getStyleClass().add("labs-sub");
        Label msg = new Label();
        msg.getStyleClass().add("labs-sub");
        AvButton save = new AvButton("Save as PNG", AvButton.Kind.PRIMARY);
        AvButton copy = new AvButton("Copy image", AvButton.Kind.GHOST);
        save.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setInitialFileName(fileBase + ".png");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
            File f = fc.showSaveDialog(card.getScene() != null ? card.getScene().getWindow() : null);
            if (f == null) return;
            try {
                writePng(render(card), f);
                msg.setText("Saved " + f.getName());
            } catch (Exception ex) {
                AppLogger.get().warn(TAG, "Saving image failed: " + ex.getMessage());
                msg.setText("Could not save the image.");
            }
        });
        copy.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putImage(render(card));
            Clipboard.getSystemClipboard().setContent(cc);
            msg.setText("Copied to the clipboard.");
        });
        HBox buttons = new HBox(10, save, copy, msg);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox left = new VBox(14, h, card);
        if (extra != null) left.getChildren().add(extra);
        left.getChildren().add(buttons);
        left.setAlignment(Pos.TOP_LEFT);
        Label pick = new Label("BACKGROUNDS");
        pick.getStyleClass().add("av-section-title");
        VBox right = new VBox(8, pick, themeBar(card));
        HBox both = new HBox(28, left, right);
        both.setAlignment(Pos.TOP_LEFT);
        return both;
    }

    private static WritableImage render(Node card) {
        double w = card.getLayoutBounds().getWidth(), h = card.getLayoutBounds().getHeight();
        SnapshotParameters sp = new SnapshotParameters();
        sp.setTransform(Transform.scale(2, 2));
        sp.setFill(javafx.scene.paint.Color.TRANSPARENT);
        return card.snapshot(sp, new WritableImage((int) (w * 2), (int) (h * 2)));
    }

    /** PNG writer that needs no javafx.swing: copies the pixels into an AWT image and uses ImageIO. */
    private static void writePng(WritableImage img, File f) throws IOException {
        int w = (int) img.getWidth(), h = (int) img.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader pr = img.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) out.setRGB(x, y, pr.getArgb(x, y));
        }
        if (!javax.imageio.ImageIO.write(out, "png", f)) throw new IOException("No PNG writer");
    }
}
