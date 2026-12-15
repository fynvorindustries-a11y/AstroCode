package com.astrolauncher.ui.pages;

<<<<<<< HEAD
import com.astrolauncher.diagnostics.AstroHealth;
import com.astrolauncher.diagnostics.DiagnosticsSupport;
=======
import com.astrolauncher.health.AstroHealthService;
import com.astrolauncher.health.HealthCheckResult;
import com.astrolauncher.health.HealthStatus;
>>>>>>> origin/main
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.Motion;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/**
 * The Astro Health page: a deep-space "clinic under the constellations" hero (glowing zodiac
 * wheel, beating heart with pulse line, stethoscope, orbit rings, starfield) with a health-score
 * gauge, summary tiles and the real launcher health check underneath.
 * <p>
 * Everything is drawn from JavaFX shapes and styled inline, so the page looks the same under
 * every launcher theme and needs no stylesheet changes.
 */
final class AstroHealthPanel {

    // Palette: deep navy night sky, teal/green health accents, ice-blue text.
    private static final String TEXT = "#eaf3ff";
    private static final String MUTED = "#9db6dc";
    private static final String MINT = "#5eead4";
    private static final String GLASS = "-fx-background-color: rgba(255,255,255,0.07); -fx-background-radius: 18;"
            + "-fx-border-color: rgba(160,200,255,0.18); -fx-border-radius: 18; -fx-border-width: 1;";

    private static final String[] ZODIAC = {
            "\u2648", "\u2649", "\u264A", "\u264B", "\u264C", "\u264D",
            "\u264E", "\u264F", "\u2650", "\u2651", "\u2652", "\u2653"
    };

    private static final double ART = 460;   // side of the square artwork

    private final AppContext ctx;
    private final Label statusChip = new Label();
    private final VBox resultsBox = new VBox(10);

    private final Arc gaugeArc = new Arc(60, 60, 50, 50, 90, 0);
    private final Label gaugeValue = new Label("\u2014");
    private final Label gaugeCaption = new Label("Not checked yet");
    private final Label passedValue = new Label("\u2014");
    private final Label warnValue = new Label("\u2014");
    private final Label failValue = new Label("\u2014");

    AstroHealthPanel(AppContext ctx) {
        this.ctx = ctx;
    }

    Node build() {
        StackPane panel = new StackPane();
        panel.setStyle("-fx-background-color: linear-gradient(to bottom, #061633 0%, #0a2a5c 55%, #0b3f64 100%);"
                + "-fx-background-radius: 26;");
        Rectangle clip = new Rectangle();
        clip.setArcWidth(52);
        clip.setArcHeight(52);
        clip.widthProperty().bind(panel.widthProperty());
        clip.heightProperty().bind(panel.heightProperty());
        panel.setClip(clip);

        Pane backdrop = new Backdrop();
        backdrop.setMouseTransparent(true);
        panel.widthProperty().addListener((o, a, b) -> drawBackdrop(backdrop, panel.getWidth(), panel.getHeight()));
        panel.heightProperty().addListener((o, a, b) -> drawBackdrop(backdrop, panel.getWidth(), panel.getHeight()));

        VBox content = new VBox(12, header(), hero(), summaryRow(), resultsSection());
        content.setPadding(new Insets(14, 20, 22, 20));

        panel.getChildren().addAll(backdrop, content);
        return panel;
    }

    /**
     * Decorative layer that must never influence layout. A plain Pane sizes itself to its children,
     * and the glows and waves reach past the panel edge, so the panel kept growing on every
     * redraw (hence the huge scroll). This one always reports a zero preferred size.
     */
    private static final class Backdrop extends Pane {
        @Override protected double computeMinWidth(double h) { return 0; }
        @Override protected double computeMinHeight(double w) { return 0; }
        @Override protected double computePrefWidth(double h) { return 0; }
        @Override protected double computePrefHeight(double w) { return 0; }
    }

    // ───────────────────────────────────────────────────────────── header pill

    private Node header() {
        ImageView logo = new ImageView(loadImage("/images/astro-health-logo.png"));
        logo.setFitHeight(54);
        logo.setFitWidth(54);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        logo.setEffect(new DropShadow(14, 0, 0, Color.web("#38e0c8", 0.55)));

        Label brand = new Label("Astro Health");
        brand.setStyle(font(18, "bold") + "-fx-text-fill: " + TEXT + ";");

        setChip("Not checked yet", "rgba(255,255,255,0.10)", "#cfe0ff", "rgba(255,255,255,0.18)");

        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox pill = new HBox(12, logo, brand, grow, statusChip);
        pill.setAlignment(Pos.CENTER_LEFT);
        pill.setPadding(new Insets(8, 20, 8, 20));
        pill.setStyle("-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 99;"
                + "-fx-border-color: rgba(160,200,255,0.22); -fx-border-radius: 99;");
        return pill;
    }

    private void setChip(String text, String bg, String fg, String border) {
        statusChip.setText(text);
        statusChip.setStyle(font(13, "bold") + "-fx-text-fill: " + fg + "; -fx-background-color: " + bg + ";"
                + "-fx-background-radius: 99; -fx-border-color: " + border + "; -fx-border-radius: 99;"
                + "-fx-padding: 9 20 9 20;");
    }

    // ───────────────────────────────────────────────────────────── hero

    private Node hero() {
        Text astro = new Text("Astro ");
        astro.setFill(Color.web("#f2f7ff"));
        Text health = new Text("Health");
        health.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3df0b8")), new Stop(1, Color.web("#19b6d8"))));
        for (Text t : new Text[]{astro, health}) {
            t.setFont(Font.font("Montserrat", FontWeight.BOLD, 50));
        }
        TextFlow title = new TextFlow(astro, health);
        title.setEffect(new DropShadow(22, 0, 4, Color.web("#2dd4bf", 0.25)));

        Label tagline = new Label("Your Health, Guided by the Stars");
        tagline.setWrapText(true);
        tagline.setStyle(font(20, "normal") + "-fx-text-fill: #cfe3ff;");

        Label blurb = new Label("A quick checkup for your installation, so problems show up before they crash your game.");
        blurb.setWrapText(true);
        blurb.setMaxWidth(430);
        blurb.setStyle(font(13, "normal") + "-fx-text-fill: " + MUTED + ";");

        HBox chips = new HBox(8, chip("Java"), chip("Disk space"), chip("Mods"), chip("Version"));
        chips.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(chips, new Insets(6, 0, 0, 0));

        Button run = runButton();
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(26, 26);
        spinner.setVisible(false);
        spinner.setManaged(false);
        spinner.setStyle("-fx-progress-color: " + MINT + ";");
        HBox runRow = new HBox(14, run, spinner);
        runRow.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(runRow, new Insets(10, 0, 0, 0));
        run.setOnAction(e -> runCheck(run, spinner));

        VBox left = new VBox(8, title, tagline, blurb, chips, runRow);
        left.setAlignment(Pos.CENTER_LEFT);
        left.setMinWidth(260);
        HBox.setHgrow(left, Priority.ALWAYS);

        Pane art = artwork();
        art.setScaleX(0.74);
        art.setScaleY(0.74);
        Group artBox = new Group(art);   // Group reports the scaled size to the HBox

        HBox hero = new HBox(6, left, artBox);
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setPadding(new Insets(0, 0, 0, 14));
        return hero;
    }

    private static Node chip(String text) {
        Circle dot = new Circle(3.5, Color.web(MINT));
        dot.setEffect(new DropShadow(6, Color.web(MINT, 0.9)));
        Label l = new Label(text, dot);
        l.setGraphicTextGap(8);
        l.setStyle(font(12, "bold") + "-fx-text-fill: #d6e8ff; -fx-background-color: rgba(255,255,255,0.08);"
                + "-fx-background-radius: 99; -fx-border-color: rgba(160,200,255,0.22); -fx-border-radius: 99;"
                + "-fx-padding: 6 14 6 12;");
        return l;
    }

    private Button runButton() {
        SVGPath pulse = new SVGPath();
        pulse.setContent("M0,9 L7,9 L11,1 L16,17 L20,6 L23,9 L31,9");
        pulse.setFill(null);
        pulse.setStroke(Color.WHITE);
        pulse.setStrokeWidth(2.2);
        pulse.setStrokeLineCap(StrokeLineCap.ROUND);
        pulse.setStrokeLineJoin(StrokeLineJoin.ROUND);

        Button b = new Button("Run Health Check", pulse);
        b.setGraphicTextGap(12);
        b.setCursor(Cursor.HAND);
        String shape = font(17, "bold") + "-fx-text-fill: white; -fx-background-radius: 99; -fx-padding: 16 36 16 32;";
        String base = shape + "-fx-background-color: linear-gradient(to right, #10c995, #0aa0b8);";
        String hover = shape + "-fx-background-color: linear-gradient(to right, #1ce0aa, #12b8d0);";
        String off = shape + "-fx-background-color: rgba(255,255,255,0.18); -fx-text-fill: rgba(255,255,255,0.6);";
        Runnable restyle = () -> b.setStyle(b.isDisabled() ? off : b.isHover() || b.isFocused() ? hover : base);
        b.hoverProperty().addListener((o, a, v) -> restyle.run());
        b.focusedProperty().addListener((o, a, v) -> restyle.run());
        b.disabledProperty().addListener((o, a, v) -> restyle.run());
        b.setEffect(new DropShadow(22, 0, 6, Color.web("#19e0b4", 0.45)));
        restyle.run();
        return b;
    }

    private void runCheck(Button run, ProgressIndicator spinner) {
        run.setDisable(true);
        spinner.setVisible(true);
        spinner.setManaged(true);
        setChip("Checking\u2026", "rgba(255,255,255,0.10)", "#cfe0ff", "rgba(255,255,255,0.18)");
        CompletableFuture
<<<<<<< HEAD
                .supplyAsync(() -> DiagnosticsSupport.runHealthCheck(ctx))
=======
                .supplyAsync(() -> new AstroHealthService().runGeneralChecks(ctx.settings))
>>>>>>> origin/main
                .whenComplete((results, err) -> Platform.runLater(() -> {
                    run.setDisable(false);
                    spinner.setVisible(false);
                    spinner.setManaged(false);
                    resultsBox.getChildren().clear();
                    if (err != null) {
                        setChip("Check failed", "rgba(255,90,80,0.18)", "#ff9d94", "rgba(255,120,110,0.45)");
                        resultsBox.getChildren().add(note("The health check could not run: " + err.getMessage()));
                        return;
                    }
                    int pass = 0;
                    int warns = 0;
                    int fails = 0;
<<<<<<< HEAD
                    List<Node> rows = new ArrayList<>();
                    for (AstroHealth.Check c : results) {
                        switch (c.status()) {
                            case FAIL -> fails++;
                            case WARN -> warns++;
                            case OK -> pass++;
                        }
                        rows.add(resultRow(c));
                    }
                    showScore(pass, 0, warns, fails);
=======
                    int info = 0;
                    List<Node> rows = new ArrayList<>();
                    for (HealthCheckResult r : results) {
                        switch (r.status) {
                            case FAIL -> fails++;
                            case WARN -> warns++;
                            case PASS -> pass++;
                            default -> info++;
                        }
                        rows.add(resultRow(r));
                    }
                    showScore(pass, info, warns, fails);
>>>>>>> origin/main
                    resultsBox.getChildren().setAll(rows);
                    Motion.staggerIn(rows, 10, Duration.millis(160));
                }));
    }

    // ───────────────────────────────────────────────────────────── score gauge + tiles

    private Node summaryRow() {
        Circle track = new Circle(60, 60, 50, Color.TRANSPARENT);
        track.setStroke(Color.web("#ffffff", 0.12));
        track.setStrokeWidth(10);

        gaugeArc.setType(ArcType.OPEN);
        gaugeArc.setFill(null);
        gaugeArc.setStroke(gaugeGradient("#3df0b8", "#19b6d8"));
        gaugeArc.setStrokeWidth(10);
        gaugeArc.setStrokeLineCap(StrokeLineCap.ROUND);
        gaugeArc.setEffect(new DropShadow(10, 0, 0, Color.web("#2dd4bf", 0.55)));

        gaugeValue.setStyle(font(26, "bold") + "-fx-text-fill: " + TEXT + ";");
        Pane dial = new Pane(track, gaugeArc);
        dial.setMinSize(120, 120);
        dial.setPrefSize(120, 120);
        dial.setMaxSize(120, 120);
        StackPane gauge = new StackPane(dial, gaugeValue);
        gauge.setMinSize(120, 120);
        gauge.setMaxSize(120, 120);

        Label gaugeTitle = new Label("Health score");
        gaugeTitle.setStyle(font(15, "bold") + "-fx-text-fill: " + TEXT + ";");
        gaugeCaption.setWrapText(true);
        gaugeCaption.setMaxWidth(170);
        gaugeCaption.setStyle(font(12, "normal") + "-fx-text-fill: " + MUTED + ";");
        VBox gaugeText = new VBox(4, gaugeTitle, gaugeCaption);
        gaugeText.setAlignment(Pos.CENTER_LEFT);

        HBox gaugeCard = new HBox(16, gauge, gaugeText);
        gaugeCard.setAlignment(Pos.CENTER_LEFT);
        gaugeCard.setPadding(new Insets(8, 20, 8, 14));
        gaugeCard.setStyle(GLASS);
        gaugeCard.setMinWidth(300);

        HBox tiles = new HBox(12,
                tile(passedValue, "Passed", MINT),
                tile(warnValue, "To review", "#ffcf66"),
                tile(failValue, "Problems", "#ff8a80"));
        HBox.setHgrow(tiles, Priority.ALWAYS);

        HBox row = new HBox(14, gaugeCard, tiles);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(row, new Insets(0));
        return row;
    }

    private static Node tile(Label value, String caption, String accent) {
        value.setStyle(font(26, "bold") + "-fx-text-fill: " + accent + ";");
        Label cap = new Label(caption);
        cap.setStyle(font(12, "bold") + "-fx-text-fill: " + MUTED + ";");
        Region bar = new Region();
        bar.setMinSize(34, 4);
        bar.setMaxSize(34, 4);
        bar.setStyle("-fx-background-color: " + accent + "; -fx-background-radius: 99; -fx-opacity: 0.8;");
        VBox t = new VBox(6, bar, value, cap);
        t.setAlignment(Pos.CENTER_LEFT);
        t.setPadding(new Insets(12, 18, 12, 18));
        t.setStyle(GLASS);
        HBox.setHgrow(t, Priority.ALWAYS);
        t.setMaxWidth(Double.MAX_VALUE);
        return t;
    }

    private static Paint gaugeGradient(String from, String to) {
        return new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(from)), new Stop(1, Color.web(to)));
    }

    private void showScore(int pass, int info, int warns, int fails) {
        int total = pass + info + warns + fails;
        double score = total == 0 ? 1.0 : (pass + info + warns * 0.5) / total;
        int pct = (int) Math.round(score * 100);

        passedValue.setText(String.valueOf(pass));
        warnValue.setText(String.valueOf(warns));
        failValue.setText(String.valueOf(fails));
        gaugeValue.setText(pct + "%");

        if (fails > 0) {
            gaugeArc.setStroke(gaugeGradient("#ff8a80", "#ffb36b"));
            gaugeCaption.setText("Something needs fixing before you play.");
            setChip(fails + (fails == 1 ? " problem found" : " problems found"),
                    "rgba(255,90,80,0.18)", "#ff9d94", "rgba(255,120,110,0.45)");
        } else if (warns > 0) {
            gaugeArc.setStroke(gaugeGradient("#ffd166", "#f7a94b"));
            gaugeCaption.setText("Works today, but a few things are worth a look.");
            setChip(warns + (warns == 1 ? " thing to review" : " things to review"),
                    "rgba(255,200,90,0.16)", "#ffd98a", "rgba(255,210,120,0.45)");
        } else {
            gaugeArc.setStroke(gaugeGradient("#3df0b8", "#19b6d8"));
            gaugeCaption.setText("Your installation looks healthy.");
            setChip("All clear", "rgba(46,230,170,0.16)", MINT, "rgba(94,234,212,0.45)");
        }

        double target = -360.0 * score;
        if (Motion.enabled()) {
            new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(gaugeArc.lengthProperty(), 0)),
                    new KeyFrame(Duration.millis(900), new KeyValue(gaugeArc.lengthProperty(), target, Interpolator.EASE_BOTH))
            ).play();
        } else {
            gaugeArc.setLength(target);
        }
    }

    // ───────────────────────────────────────────────────────────── results

    private Node resultsSection() {
        Label heading = new Label("Checkup results");
        heading.setStyle(font(16, "bold") + "-fx-text-fill: " + TEXT + ";");
        resultsBox.getChildren().setAll(note("Run a check to see your results here."));
        VBox box = new VBox(10, heading, resultsBox);
        VBox.setMargin(box, new Insets(6, 0, 0, 2));
        return box;
    }

    private Node note(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setStyle(font(13, "normal") + "-fx-text-fill: " + MUTED + "; -fx-padding: 16 20 16 20;"
                + "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 16;");
        return l;
    }

<<<<<<< HEAD
    private Node resultRow(AstroHealth.Check c) {
        String glyph;
        String accent;
        switch (c.status()) {
            case FAIL -> { glyph = "\u2716"; accent = "#ff8a80"; }
            case WARN -> { glyph = "!";      accent = "#ffcf66"; }
            case OK   -> { glyph = "\u2714"; accent = MINT; }
=======
    private Node resultRow(HealthCheckResult r) {
        String glyph;
        String accent;
        switch (r.status) {
            case FAIL -> { glyph = "\u2716"; accent = "#ff8a80"; }
            case WARN -> { glyph = "!";      accent = "#ffcf66"; }
            case PASS -> { glyph = "\u2714"; accent = MINT; }
>>>>>>> origin/main
            default   -> { glyph = "i";      accent = "#8ec5ff"; }
        }
        Region bar = new Region();
        bar.setMinWidth(4);
        bar.setMaxWidth(4);
        bar.setStyle("-fx-background-color: " + accent + "; -fx-background-radius: 99;");

        Label badge = new Label(glyph);
        badge.setMinSize(36, 36);
        badge.setMaxSize(36, 36);
        badge.setAlignment(Pos.CENTER);
        badge.setStyle(font(15, "bold") + "-fx-text-fill: " + accent + ";"
                + "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 99;"
                + "-fx-border-color: " + accent + "; -fx-border-radius: 99; -fx-border-width: 1.2;");
        badge.setEffect(new DropShadow(10, 0, 0, Color.web(accent, 0.4)));

<<<<<<< HEAD
        Label title = new Label(c.title());
        title.setStyle(font(15, "bold") + "-fx-text-fill: " + TEXT + ";");
        Label message = new Label(c.detail());
        message.setWrapText(true);
        message.setStyle(font(13, "normal") + "-fx-text-fill: #c3d5f1;");
        VBox text = new VBox(3, title, message);
        if (c.recommendation() != null && !c.recommendation().isBlank()) {
            Label rec = new Label(c.recommendation());
=======
        Label title = new Label(r.title);
        title.setStyle(font(15, "bold") + "-fx-text-fill: " + TEXT + ";");
        Label message = new Label(r.message);
        message.setWrapText(true);
        message.setStyle(font(13, "normal") + "-fx-text-fill: #c3d5f1;");
        VBox text = new VBox(3, title, message);
        if (r.recommendation != null && !r.recommendation.isBlank()) {
            Label rec = new Label(r.recommendation);
>>>>>>> origin/main
            rec.setWrapText(true);
            rec.setStyle(font(12, "normal") + "-fx-text-fill: " + accent + ";");
            text.getChildren().add(rec);
        }
        HBox.setHgrow(text, Priority.ALWAYS);

        HBox row = new HBox(14, bar, badge, text);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(12, 18, 12, 14));
        row.setStyle("-fx-background-color: rgba(255,255,255,0.07); -fx-background-radius: 16;"
                + "-fx-border-color: rgba(160,200,255,0.14); -fx-border-radius: 16;");
        return row;
    }

    // ───────────────────────────────────────────────────────────── artwork

    private Pane artwork() {
        Pane p = new Pane();
        p.setMinSize(ART, ART);
        p.setPrefSize(ART, ART);
        p.setMaxSize(ART, ART);
        double c = ART / 2;

        // Soft glow behind the whole wheel.
        Circle glow = new Circle(c, c, 232);
        glow.setFill(new RadialGradient(0, 0, c, c, 232, false, CycleMethod.NO_CYCLE,
                new Stop(0.55, Color.web("#3d8cff", 0.38)), new Stop(1, Color.web("#3d8cff", 0))));
        p.getChildren().add(glow);

        // Orbit ring with two small planets, tilted behind the wheel.
        Ellipse orbitLine = new Ellipse(c, c, 232, 84);
        orbitLine.setFill(null);
        orbitLine.setStroke(Color.web("#9fd0ff", 0.30));
        orbitLine.setStrokeWidth(1);
        Group orbit = new Group(orbitLine);
        for (double deg : new double[]{200, 330}) {
            double a = Math.toRadians(deg);
            Circle planet = new Circle(c + 232 * Math.cos(a), c + 84 * Math.sin(a), deg == 200 ? 5 : 3.5,
                    Color.web(deg == 200 ? "#5eead4" : "#bcdcff"));
            planet.setEffect(new DropShadow(10, Color.web("#5eead4", 0.8)));
            orbit.getChildren().add(planet);
        }
        orbit.setRotate(-24);
        p.getChildren().add(orbit);

        // Degree ticks around the outside.
        for (int i = 0; i < 72; i++) {
            double a = Math.toRadians(i * 5);
            double len = i % 6 == 0 ? 9 : 4;
            Line t = new Line(c + Math.cos(a) * 214, c + Math.sin(a) * 214,
                    c + Math.cos(a) * (214 + len), c + Math.sin(a) * (214 + len));
            t.setStroke(Color.web("#bcdcff", i % 6 == 0 ? 0.55 : 0.28));
            t.setStrokeWidth(i % 6 == 0 ? 1.4 : 1);
            p.getChildren().add(t);
        }

        // Zodiac band and inner disc.
        Circle band = new Circle(c, c, 204);
        band.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3f86ea", 0.95)), new Stop(0.5, Color.web("#1e55b4", 0.96)),
                new Stop(1, Color.web("#0d2f73", 0.98))));
        band.setStroke(Color.web("#a8d2ff", 0.7));
        band.setStrokeWidth(1.6);

        Circle disc = new Circle(c, c, 140);
        disc.setFill(new RadialGradient(0, 0, c, c - 20, 150, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#2a6fd0")), new Stop(0.6, Color.web("#133f8c")), new Stop(1, Color.web("#0a2559"))));
        disc.setStroke(Color.web("#bfe0ff", 0.75));
        disc.setStrokeWidth(1.6);

        Circle dashed = new Circle(c, c, 124, Color.TRANSPARENT);
        dashed.setStroke(Color.web("#cfe6ff", 0.40));
        dashed.getStrokeDashArray().setAll(2.0, 7.0);
        p.getChildren().addAll(band, disc, dashed);

        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(-105 + i * 30);
            Line l = new Line(c + Math.cos(a) * 140, c + Math.sin(a) * 140,
                    c + Math.cos(a) * 204, c + Math.sin(a) * 204);
            l.setStroke(Color.web("#cfe6ff", 0.5));
            l.setStrokeWidth(1);
            p.getChildren().add(l);
        }
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(-90 + i * 30);
            Text g = new Text(ZODIAC[i] + "\uFE0E");   // FE0E: text presentation, not the colour emoji
            g.setFont(Font.font("Segoe UI Symbol", FontWeight.NORMAL, 34));
            g.setFill(Color.web("#e4f1ff"));
            g.setTextOrigin(VPos.CENTER);
            g.setX(c + Math.cos(a) * 172 - g.getLayoutBounds().getWidth() / 2);
            g.setY(c + Math.sin(a) * 172);
            g.setEffect(new DropShadow(9, 0, 0, Color.web("#8cc4ff", 0.75)));
            p.getChildren().add(g);
        }

        // Faint constellation inside the disc, around the heart.
        double[][] stars = {{-96, -60}, {-70, 48}, {-104, 6}, {92, -64}, {104, 20}, {78, 70}, {-30, -104}, {40, 100}};
        int[][] links = {{0, 2}, {2, 1}, {3, 4}, {4, 5}, {0, 6}};
        for (int[] ln : links) {
            Line l = new Line(c + stars[ln[0]][0], c + stars[ln[0]][1], c + stars[ln[1]][0], c + stars[ln[1]][1]);
            l.setStroke(Color.web("#bcdcff", 0.28));
            p.getChildren().add(l);
        }
        for (double[] s : stars) {
            Circle d = new Circle(c + s[0], c + s[1], 2.2, Color.web("#e4f1ff", 0.9));
            d.setEffect(new DropShadow(6, Color.web("#bcdcff", 0.9)));
            p.getChildren().add(d);
        }

        p.getChildren().addAll(heart(c, c), stethoscope());

        p.getChildren().addAll(
                sparkle(44, 120, 18, "#ffffff"),
                sparkle(398, 34, 14, "#ffffff"),
                sparkle(18, 262, 8, "#8fd3f0"),
                sparkle(158, 432, 15, "#5eead4"),
                sparkle(444, 330, 9, "#ffffff"),
                sparkle(300, 12, 7, "#bcdcff"));
        return p;
    }

    private Node heart(double cx, double cy) {
        SVGPath body = new SVGPath();
        body.setContent("M0,-28 C-8,-60 -72,-62 -72,-10 C-72,28 -28,54 0,82 C28,54 72,28 72,-10 C72,-62 8,-60 0,-28 Z");
        body.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#35f5c4")), new Stop(0.5, Color.web("#18b2c6")), new Stop(1, Color.web("#2358c8"))));
        body.setStroke(Color.web("#ffffff", 0.55));
        body.setStrokeWidth(1.5);
        body.setEffect(new DropShadow(36, 0, 6, Color.web("#27e8c4", 0.60)));

        SVGPath shine = new SVGPath();
        shine.setContent("M-52,-34 C-44,-50 -22,-52 -12,-40 C-24,-42 -40,-38 -52,-34 Z");
        shine.setFill(Color.web("#ffffff", 0.45));

        SVGPath ecg = new SVGPath();
        ecg.setContent("M-60,14 L-30,14 L-16,-24 L2,46 L16,-4 L26,14 L60,14");
        ecg.setFill(null);
        ecg.setStroke(Color.WHITE);
        ecg.setStrokeWidth(5.5);
        ecg.setStrokeLineCap(StrokeLineCap.ROUND);
        ecg.setStrokeLineJoin(StrokeLineJoin.ROUND);
        ecg.setEffect(new DropShadow(8, 0, 0, Color.web("#ffffff", 0.7)));

        Group beat = new Group(body, shine, ecg);
        Motion.heartbeat(beat, 1.0, 1.07, Duration.seconds(1.6));

        Group placed = new Group(beat);
        placed.setTranslateX(cx);
        placed.setTranslateY(cy - 6);
        placed.setScaleX(1.12);
        placed.setScaleY(1.12);

        // Medical cross badge, as in the logo.
        Circle disc = new Circle(cx + 84, cy - 62, 19, Color.web("#ffffff", 0.96));
        disc.setEffect(new DropShadow(14, 0, 0, Color.web("#5eead4", 0.7)));
        SVGPath cross = new SVGPath();
        cross.setContent("M-3.5,-10 L3.5,-10 L3.5,-3.5 L10,-3.5 L10,3.5 L3.5,3.5 L3.5,10 L-3.5,10 L-3.5,3.5 L-10,3.5 L-10,-3.5 L-3.5,-3.5 Z");
        cross.setFill(Color.web("#0fa88a"));
        cross.setTranslateX(cx + 84);
        cross.setTranslateY(cy - 62);
        return new Group(placed, disc, cross);
    }

    private Node stethoscope() {
        Color tube = Color.web("#2f74e0");
        Color shine = Color.web("#a9d2ff", 0.65);
        Group g = new Group();

        String[] paths = {
                "M402,238 C412,190 380,142 340,112",
                "M402,238 C440,200 436,146 402,118",
                "M402,238 C386,304 334,360 268,366 C218,371 192,352 154,382"
        };
        double[] widths = {8, 8, 10};
        for (int i = 0; i < paths.length; i++) {
            SVGPath t = tube(paths[i], tube, widths[i]);
            t.setEffect(new DropShadow(12, 0, 3, Color.web("#020b22", 0.55)));
            SVGPath hl = tube(paths[i], shine, 2);
            hl.setTranslateX(-2);
            hl.setTranslateY(-2);
            g.getChildren().addAll(t, hl);
        }

        for (double[] tip : new double[][]{{340, 110}, {402, 116}}) {
            Circle ear = new Circle(tip[0], tip[1], 8.5);
            ear.setFill(new RadialGradient(0, 0, 0.35, 0.3, 0.9, true, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#f4f8ff")), new Stop(1, Color.web("#7f93ad"))));
            ear.setStroke(Color.web("#1d4fa8"));
            ear.setStrokeWidth(2);
            g.getChildren().add(ear);
        }

        Circle outer = new Circle(130, 384, 29);
        outer.setFill(new RadialGradient(0, 0, 0.4, 0.35, 0.85, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#fafcff")), new Stop(1, Color.web("#7d8da3"))));
        outer.setStroke(Color.web("#2f74e0"));
        outer.setStrokeWidth(6);
        outer.setEffect(new DropShadow(16, 0, 5, Color.web("#020b22", 0.6)));
        Circle inner = new Circle(130, 384, 15);
        inner.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#eef3f9")), new Stop(1, Color.web("#8e9db1"))));
        inner.setStroke(Color.web("#566679"));
        g.getChildren().addAll(outer, inner);
        return g;
    }

    private static SVGPath tube(String d, Color c, double w) {
        SVGPath t = new SVGPath();
        t.setContent(d);
        t.setFill(null);
        t.setStroke(c);
        t.setStrokeWidth(w);
        t.setStrokeLineCap(StrokeLineCap.ROUND);
        t.setStrokeLineJoin(StrokeLineJoin.ROUND);
        return t;
    }

    /** Four-point star centred on (x, y) with the given radius. */
    private static Node sparkle(double x, double y, double r, String color) {
        SVGPath s = new SVGPath();
        s.setContent("M0,-" + r + " Q0,0 " + r + ",0 Q0,0 0," + r + " Q0,0 -" + r + ",0 Q0,0 0,-" + r + " Z");
        s.setFill(Color.web(color));
        s.setTranslateX(x);
        s.setTranslateY(y);
        s.setEffect(new DropShadow(10, Color.web(color, 0.9)));
        return s;
    }

    // ───────────────────────────────────────────────────────────── backdrop

    /** Glows, starfield and waves, redrawn whenever the panel is resized. */
    private static void drawBackdrop(Pane layer, double w, double h) {
        if (w <= 0 || h <= 0) return;
        List<Node> nodes = new ArrayList<>();

        Circle blue = new Circle(w * 0.78, 250, 360);
        blue.setFill(new RadialGradient(0, 0, w * 0.78, 250, 360, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3d8cff", 0.42)), new Stop(1, Color.web("#3d8cff", 0))));
        Circle teal = new Circle(w * 0.08, h * 0.88, 320);
        teal.setFill(new RadialGradient(0, 0, w * 0.08, h * 0.88, 320, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#14d6b0", 0.30)), new Stop(1, Color.web("#14d6b0", 0))));
        nodes.add(blue);
        nodes.add(teal);

        Random rnd = new Random(7);   // fixed seed: the same sky every time
        int count = (int) Math.min(220, w * h / 6500);
        for (int i = 0; i < count; i++) {
            double r = 0.5 + rnd.nextDouble() * 1.1;
            Circle s = new Circle(rnd.nextDouble() * w, rnd.nextDouble() * h * 0.85, r,
                    Color.web("#dcecff", 0.25 + rnd.nextDouble() * 0.6));
            nodes.add(s);
        }

        nodes.add(wave(w, h, h - 150, 50, Color.web("#2a8fe0", 0.22), Color.web("#ffffff", 0.18)));
        nodes.add(wave(w, h, h - 90, 36, Color.web("#14d6b0", 0.20), Color.web("#5eead4", 0.22)));
        layer.getChildren().setAll(nodes);
    }

    private static Path wave(double w, double h, double y0, double amp, Color fill, Color edge) {
        Path p = new Path(
                new MoveTo(0, y0 + amp * 0.4),
                new CubicCurveTo(w * 0.25, y0 - amp, w * 0.55, y0 + amp, w, y0 - amp * 0.3),
                new LineTo(w, h),
                new LineTo(0, h),
                new ClosePath());
        p.setFill(fill);
        p.setStroke(edge);
        p.setStrokeWidth(1.2);
        return p;
    }

    // ───────────────────────────────────────────────────────────── helpers

    private static String font(int px, String weight) {
        return "-fx-font-family: 'Montserrat'; -fx-font-size: " + px + "px; -fx-font-weight: " + weight + ";";
    }

    private static Image loadImage(String path) {
        try (InputStream in = AstroHealthPanel.class.getResourceAsStream(path)) {
            if (in == null) return null;
            Image img = new Image(in);
            return img.isError() ? null : img;
        } catch (Exception e) {
            return null;
        }
    }
}
