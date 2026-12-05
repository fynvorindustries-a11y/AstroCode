package com.astrolauncher.ui.kit;

import com.astrolauncher.ui.Motion;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Group;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The launcher's boot splash. The pixel-world art fills the screen under a slow push-in, stars
 * twinkle over it, and a zodiac ring turns slowly behind the player's character on the right. On
 * the left the logo pops in, the "ASTRO" wordmark types itself out, and a glowing progress bar
 * with a status line and a rotating tip runs for the hold. Held on screen for at least 5 seconds
 * in total, then everything fades out together and removes itself. Nothing outside this class
 * needs to know how it works — {@link #playIntro} runs the sequence and calls back when done.
 *
 * <p>Honors Low-End Mode / "animations off" ({@link Motion#enabled()}): every piece still ends up
 * in its final, fully visible state, it just gets there with a quick fade instead of sliding,
 * spinning or twinkling.
 */
public final class SplashScreen extends StackPane {

    private static final double BAR_W = 360;
    private static final double RING = 560;

    private static final String[] ZODIAC = {
            "\u2648", "\u2649", "\u264A", "\u264B", "\u264C", "\u264D",
            "\u264E", "\u264F", "\u2650", "\u2651", "\u2652", "\u2653"
    };

    private static final String[] TIPS = {
            "Press Refresh on the Play page if a new Minecraft version isn't listed yet.",
            "Use Modded Loader to install Fabric, Quilt, NeoForge or Forge in a couple of clicks.",
            "Run Astro Health in Labs to catch Java and disk problems before you play.",
            "Time you spend playing earns Astro Points and raises your global rank.",
            "Modpacks you download from the Mods page show up under the Modpacks tab."
    };

    private final List<Animation> loops = new ArrayList<>();
    private final List<Circle> twinklers = new ArrayList<>();
    private final List<Circle> embers = new ArrayList<>();
    private final List<Text> letters = new ArrayList<>();
    private final List<Polyline> brackets = new ArrayList<>();
    private final List<Rectangle> beams = new ArrayList<>();

    private final Region world = new Region();
    private final Rectangle scanline = new Rectangle();
    private final Circle characterGlow = new Circle(230);
    private final ImageView character;
    private final ImageView logo;
    private final Circle logoGlow = new Circle(62);
    private final Pane runes;
    private final Group runesOuter = new Group();
    private final Group runesInner = new Group();
    private final Rectangle underline;
    private final Text subtitle;

    private final Rectangle loadingFill = new Rectangle(0, 8);
    private final Circle loadingHead = new Circle(7);
    private final Text pctLabel = new Text("0%");
    private final Text statusLabel = new Text("Preparing your launcher");
    private final StackPane progressBlock;

    private final Text tipText = new Text();
    private final HBox tipRow;
    private int tipIndex;

    /** Decorative layer that never takes part in layout (its children are positioned by bindings). */
    private static final class Overlay extends Pane {
        Overlay() { setMouseTransparent(true); }
        @Override protected double computeMinWidth(double h) { return 0; }
        @Override protected double computeMinHeight(double w) { return 0; }
        @Override protected double computePrefWidth(double h) { return 0; }
        @Override protected double computePrefHeight(double w) { return 0; }
    }

    public SplashScreen() {
        getStyleClass().add("splash-root");
        setPickOnBounds(true); // block input to the shell underneath while the intro plays

        Region base = new Region();
        base.getStyleClass().add("splash-backdrop");

        // The world art, slightly oversized by the push-in animation so its edges never show.
        world.getStyleClass().add("splash-world");
        world.setMouseTransparent(true);

        Region veil = new Region();
        veil.getStyleClass().add("splash-veil");
        veil.setMouseTransparent(true);

        Region vignette = new Region();
        vignette.getStyleClass().add("splash-vignette");
        vignette.setMouseTransparent(true);

        Region grain = new Region();
        grain.getStyleClass().add("splash-grain");
        grain.setMouseTransparent(true);

        // ── stars ──
        Overlay stars = new Overlay();
        Random rnd = new Random(5);
        for (int i = 0; i < 90; i++) {
            double fx = rnd.nextDouble();
            double fy = rnd.nextDouble() * 0.78;
            Circle s = new Circle(0.6 + rnd.nextDouble() * 1.3, Color.web("#e6dcff", 0.35 + rnd.nextDouble() * 0.5));
            s.layoutXProperty().bind(widthProperty().multiply(fx));
            s.layoutYProperty().bind(heightProperty().multiply(fy));
            if (i % 3 == 0) twinklers.add(s);
            stars.getChildren().add(s);
        }

        // ── scan line (a single bright sweep, like a boot scan) ──
        scanline.getStyleClass().add("splash-scanline");
        scanline.setHeight(3);
        scanline.setMouseTransparent(true);
        scanline.setManaged(false);   // a shape's width would otherwise become the splash's minimum width
        scanline.widthProperty().bind(widthProperty());
        scanline.setOpacity(0);

        // ── right side: beams, glow, zodiac ring, character ──
        double[][] beamSpec = {{210, -40, 0.34}, {110, 120, 0.55}};
        Overlay beamLayer = new Overlay();
        for (double[] spec : beamSpec) {
            Rectangle beam = buildBeam(spec[0], spec[2]);
            double rightMargin = spec[1];
            beam.layoutXProperty().bind(widthProperty().subtract(rightMargin + spec[0]));
            beam.layoutYProperty().bind(heightProperty().subtract(beam.getHeight()).divide(2));
            beams.add(beam);
            beamLayer.getChildren().add(beam);
        }

        characterGlow.getStyleClass().add("splash-character-glow");
        characterGlow.setMouseTransparent(true);
        characterGlow.setEffect(new GaussianBlur(70));
        characterGlow.setOpacity(0);

        runes = buildRunes();
        runes.setOpacity(0);
        runes.scaleXProperty().bind(Bindings.max(0.6, Bindings.min(widthProperty().divide(1280), heightProperty().divide(720))));
        runes.scaleYProperty().bind(runes.scaleXProperty());

        character = new ImageView(loadImage("/images/splash-character.png"));
        character.getStyleClass().add("splash-character");
        character.setPreserveRatio(true);
        character.setSmooth(true);
        character.setMouseTransparent(true);
        character.fitHeightProperty().bind(heightProperty().multiply(0.56));
        character.setOpacity(0);

        Ellipse groundShadow = new Ellipse(120, 18);
        groundShadow.getStyleClass().add("splash-ground-shadow");
        groundShadow.setEffect(new GaussianBlur(26));
        groundShadow.setMouseTransparent(true);
        groundShadow.translateYProperty().bind(character.fitHeightProperty().divide(2).subtract(14));

        double[][] emberSpec = { // {size, leftFraction, topFraction, periodMs, delayMs}
                {3.5, 0.56, 0.70, 2900, 0}, {2.5, 0.64, 0.80, 3300, 500}, {4.0, 0.72, 0.74, 3100, 1100},
                {2.0, 0.80, 0.86, 2600, 300}, {3.0, 0.88, 0.78, 3500, 900}, {2.5, 0.48, 0.84, 3000, 1500},
                {3.5, 0.93, 0.68, 3200, 700}, {2.0, 0.30, 0.90, 3400, 1300}, {3.0, 0.12, 0.82, 2800, 200},
        };
        Overlay emberLayer = new Overlay();
        for (double[] spec : emberSpec) {
            Circle e = new Circle(spec[0]);
            e.getStyleClass().add("splash-ember");
            e.setEffect(new GaussianBlur(spec[0]));
            e.setOpacity(0);
            e.layoutXProperty().bind(widthProperty().multiply(spec[1]));
            e.layoutYProperty().bind(heightProperty().multiply(spec[2]));
            e.getProperties().put("periodMs", spec[3]);
            e.getProperties().put("delayMs", spec[4]);
            embers.add(e);
            emberLayer.getChildren().add(e);
        }

        StackPane rightArt = new StackPane();
        rightArt.setMouseTransparent(true);
        rightArt.getChildren().addAll(characterGlow, runes, groundShadow, character);
        StackPane.setAlignment(characterGlow, Pos.CENTER_RIGHT);
        StackPane.setMargin(characterGlow, new Insets(60, 0, 0, 0));
        StackPane.setAlignment(runes, Pos.CENTER_RIGHT);
        StackPane.setMargin(runes, new Insets(60, 16, 0, 0));
        StackPane.setAlignment(character, Pos.CENTER_RIGHT);
        StackPane.setMargin(character, new Insets(60, 130, 0, 0));
        StackPane.setAlignment(groundShadow, Pos.CENTER_RIGHT);
        StackPane.setMargin(groundShadow, new Insets(60, 150, 0, 0));

        // ── HUD corner brackets ──
        for (Pos corner : new Pos[] {Pos.TOP_LEFT, Pos.TOP_RIGHT, Pos.BOTTOM_LEFT, Pos.BOTTOM_RIGHT}) {
            brackets.add(buildBracket(corner));
        }

        // ── left side: logo, wordmark, progress, tip ──
        logoGlow.getStyleClass().add("splash-logo-glow");
        logoGlow.setEffect(new GaussianBlur(26));
        logoGlow.setMouseTransparent(true);
        logo = new ImageView(loadImage("/images/logo.png"));
        logo.setFitWidth(92);
        logo.setFitHeight(92);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        logo.getStyleClass().add("splash-logo");
        StackPane logoBox = new StackPane(logoGlow, logo);
        logoBox.setMinSize(92, 92);
        logoBox.setMaxSize(92, 92);
        logoBox.setOpacity(0);
        logoBox.getProperties().put("role", "logo");

        HBox lettersRow = new HBox(4);
        lettersRow.setAlignment(Pos.CENTER_LEFT);
        for (char c : "ASTRO".toCharArray()) {
            Text t = new Text(String.valueOf(c));
            t.getStyleClass().add("splash-wordmark");
            t.setOpacity(0);
            t.setTranslateY(18);
            letters.add(t);
            lettersRow.getChildren().add(t);
        }
        underline = new Rectangle(230, 2);
        underline.getStyleClass().add("splash-underline");
        underline.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#8b5cf6")), new Stop(0.6, Color.web("#c4b5fd")), new Stop(1, Color.web("#5eead4", 0))));
        underline.setWidth(0);   // grows from the left edge
        subtitle = new Text("LAUNCHER");
        subtitle.getStyleClass().add("splash-subtitle");
        subtitle.setOpacity(0);
        VBox wordBox = new VBox(2, lettersRow, underline, subtitle);
        wordBox.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(underline, new Insets(6, 0, 8, 4));
        VBox.setMargin(subtitle, new Insets(0, 0, 0, 4));
        HBox brand = new HBox(20, logoBox, wordBox);
        brand.setAlignment(Pos.CENTER_LEFT);

        progressBlock = buildProgress();
        progressBlock.setOpacity(0);

        VBox leftContent = new VBox(34, brand, progressBlock);
        leftContent.setAlignment(Pos.CENTER_LEFT);
        leftContent.setMaxWidth(520);
        leftContent.setMaxHeight(Region.USE_PREF_SIZE);

        Text tipTag = new Text("TIP");
        tipTag.getStyleClass().add("splash-tip-tag");
        StackPane tagPill = new StackPane(tipTag);
        tagPill.getStyleClass().add("splash-tip-pill");
        tipText.getStyleClass().add("splash-tip");
        tipText.setText(TIPS[0]);
        tipText.setWrappingWidth(560);
        tipRow = new HBox(14, tagPill, tipText);
        tipRow.setAlignment(Pos.CENTER_LEFT);
        tipRow.setOpacity(0);
        tipRow.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        getChildren().addAll(base, world, stars, beamLayer, rightArt, emberLayer, veil, vignette, grain, scanline);
        getChildren().addAll(brackets);
        getChildren().addAll(leftContent, tipRow);
        for (Polyline b : brackets) StackPane.setAlignment(b, cornerOf(b));
        StackPane.setAlignment(leftContent, Pos.CENTER_LEFT);
        StackPane.setMargin(leftContent, new Insets(0, 0, 40, 96));
        StackPane.setAlignment(tipRow, Pos.BOTTOM_LEFT);
        StackPane.setMargin(tipRow, new Insets(0, 0, 58, 96));
        setAlignment(Pos.CENTER);

        // The world fills the whole splash; scale from the centre for the slow push-in.
        world.prefWidthProperty().bind(widthProperty());
        world.prefHeightProperty().bind(heightProperty());

        setOpacity(0);
    }

    private static Pos cornerOf(Polyline b) {
        return (Pos) b.getProperties().get("corner");
    }

    /** A soft diagonal ribbon of violet light behind the character. */
    private Rectangle buildBeam(double width, double opacity) {
        Rectangle r = new Rectangle(width, 1400);
        r.getProperties().put("baseOpacity", opacity);
        r.setOpacity(0);
        r.setMouseTransparent(true);
        r.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#8b5cf6", 0)),
                new Stop(0.5, Color.web("#a78bfa", 0.55 * opacity)),
                new Stop(1, Color.web("#f0abfc", 0.85 * opacity))));
        r.setRotate(-18);
        r.setEffect(new GaussianBlur(24));
        return r;
    }

    /** The zodiac ring: an outer ring of ticks and signs, and a counter-rotating star ring inside it. */
    private Pane buildRunes() {
        Pane p = new Pane();
        p.setMinSize(0, 0);
        p.setPrefSize(RING, RING);
        p.setMaxSize(RING, RING);
        p.setMouseTransparent(true);
        double c = RING / 2;
        Color lilac = Color.web("#c4b5fd");

        Circle ring1 = new Circle(c, c, 266);
        ring1.setFill(Color.TRANSPARENT);
        ring1.setStroke(Color.web("#c4b5fd", 0.55));
        ring1.setStrokeWidth(1.6);
        Circle ring2 = new Circle(c, c, 256);
        ring2.setFill(Color.TRANSPARENT);
        ring2.setStroke(Color.web("#c4b5fd", 0.20));
        runesOuter.getChildren().addAll(ring1, ring2);
        for (int i = 0; i < 72; i++) {
            double a = Math.toRadians(i * 5);
            double len = i % 6 == 0 ? 12 : 6;
            Line t = new Line(c + Math.cos(a) * 266, c + Math.sin(a) * 266, c + Math.cos(a) * (266 + len), c + Math.sin(a) * (266 + len));
            t.setStroke(Color.web("#e0d4ff", i % 6 == 0 ? 0.65 : 0.30));
            runesOuter.getChildren().add(t);
        }
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(-90 + i * 30);
            Text g = new Text(ZODIAC[i] + "\uFE0E");
            g.setFont(Font.font("Segoe UI Symbol", FontWeight.NORMAL, 26));
            g.setFill(Color.web("#e4d9ff", 0.85));
            g.setTextOrigin(VPos.CENTER);
            g.setX(c + Math.cos(a) * 232 - g.getLayoutBounds().getWidth() / 2);
            g.setY(c + Math.sin(a) * 232);
            g.setRotate(i * 30);   // signs stand on the ring, pointing outward
            runesOuter.getChildren().add(g);
        }
        Circle dashed = new Circle(c, c, 198);
        dashed.setFill(Color.TRANSPARENT);
        dashed.setStroke(Color.web("#c4b5fd", 0.35));
        dashed.getStrokeDashArray().setAll(2.0, 9.0);
        runesOuter.getChildren().add(dashed);

        // inner ring: two interlocking triangles (a six-point star) with a dot at each tip
        Circle ring3 = new Circle(c, c, 160);
        ring3.setFill(Color.TRANSPARENT);
        ring3.setStroke(Color.web("#c4b5fd", 0.30));
        runesInner.getChildren().add(ring3);
        for (int k = 0; k < 2; k++) {
            Polygon tri = new Polygon();
            for (int i = 0; i < 3; i++) {
                double a = Math.toRadians(-90 + k * 60 + i * 120);
                tri.getPoints().addAll(c + Math.cos(a) * 160, c + Math.sin(a) * 160);
            }
            tri.setFill(Color.TRANSPARENT);
            tri.setStroke(Color.web("#d8c8ff", 0.32));
            runesInner.getChildren().add(tri);
        }
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(-90 + i * 60);
            Circle dot = new Circle(c + Math.cos(a) * 160, c + Math.sin(a) * 160, 3.2, i % 2 == 0 ? Color.web("#5eead4") : lilac);
            dot.setEffect(new javafx.scene.effect.DropShadow(8, Color.web("#c4b5fd", 0.9)));
            runesInner.getChildren().add(dot);
        }
        p.getChildren().addAll(runesOuter, runesInner);
        return p;
    }

    /** One L-shaped bracket, oriented and offset for the given screen corner. */
    private static Polyline buildBracket(Pos corner) {
        double arm = 34;
        Polyline p;
        Insets margin;
        switch (corner) {
            case TOP_RIGHT -> { p = new Polyline(0, 0, arm, 0, arm, arm); margin = new Insets(34, 34, 0, 0); }
            case BOTTOM_LEFT -> { p = new Polyline(0, 0, 0, arm, arm, arm); margin = new Insets(0, 0, 34, 34); }
            case BOTTOM_RIGHT -> { p = new Polyline(arm, 0, arm, arm, 0, arm); margin = new Insets(0, 34, 34, 0); }
            default -> { p = new Polyline(0, arm, 0, 0, arm, 0); margin = new Insets(34, 0, 0, 34); } // TOP_LEFT
        }
        p.getStyleClass().add("splash-bracket");
        p.getProperties().put("corner", corner);
        StackPane.setMargin(p, margin);
        p.setMouseTransparent(true);
        return p;
    }

    /** Status line, glowing bar with a bright head, and the percentage beside it. */
    private StackPane buildProgress() {
        Rectangle track = new Rectangle(BAR_W, 8);
        track.setArcWidth(8);
        track.setArcHeight(8);
        track.getStyleClass().add("splash-track");

        loadingFill.setArcWidth(8);
        loadingFill.setArcHeight(8);
        loadingFill.getStyleClass().add("splash-fill");
        loadingFill.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#7c3aed")), new Stop(0.55, Color.web("#c084fc")), new Stop(1, Color.web("#5eead4"))));

        loadingHead.getStyleClass().add("splash-head");
        loadingHead.setCenterY(4);
        loadingHead.setCenterX(0);

        Pane bar = new Pane(track, loadingFill, loadingHead);
        bar.setMinSize(BAR_W, 8);
        bar.setPrefSize(BAR_W, 8);
        bar.setMaxSize(BAR_W, 8);

        statusLabel.getStyleClass().add("splash-status");
        pctLabel.getStyleClass().add("splash-pct");

        HBox barRow = new HBox(20, bar, pctLabel);
        barRow.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(14, statusLabel, barRow);
        box.setAlignment(Pos.CENTER_LEFT);

        loadingFill.widthProperty().addListener((o, a, b) -> {
            double w = b.doubleValue();
            double f = Math.min(1, Math.max(0, w / BAR_W));
            loadingHead.setCenterX(w);
            loadingHead.setOpacity(f >= 0.999 ? 0 : 1);
            pctLabel.setText(Math.round(f * 100) + "%");
            statusLabel.setText(f < 0.20 ? "Preparing your launcher"
                    : f < 0.45 ? "Loading your profile"
                    : f < 0.70 ? "Warming up the stars"
                    : f < 0.95 ? "Polishing the pixels"
                    : "Ready to play");
        });
        return new StackPane(box);
    }

    private static Image loadImage(String path) {
        try (var stream = SplashScreen.class.getResourceAsStream(path)) {
            return stream == null ? null : new Image(stream);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Timeline loop(Timeline t) {
        t.setCycleCount(Timeline.INDEFINITE);
        return t;
    }

    /**
     * Plays the full entrance + hold + exit sequence, then runs {@code onDone} (which should remove
     * this node from its parent). Safe to call once; this node is meant to be thrown away after.
     */
    public void playIntro(Runnable onDone) {
        boolean live = Motion.enabled();

        FadeTransition rootIn = new FadeTransition(Duration.millis(live ? 260 : 130), this);
        rootIn.setFromValue(0);
        rootIn.setToValue(1);

        // HUD brackets snap inward from just past their resting spot.
        ParallelTransition bracketsIn = new ParallelTransition();
        for (int i = 0; i < brackets.size(); i++) {
            Polyline b = brackets.get(i);
            if (!live) { b.setOpacity(1); continue; }
            double dx = (cornerOf(b) == Pos.TOP_RIGHT || cornerOf(b) == Pos.BOTTOM_RIGHT) ? 16 : -16;
            double dy = (cornerOf(b) == Pos.BOTTOM_LEFT || cornerOf(b) == Pos.BOTTOM_RIGHT) ? 16 : -16;
            b.setOpacity(0);
            b.setTranslateX(dx);
            b.setTranslateY(dy);
            FadeTransition f = new FadeTransition(Duration.millis(260), b);
            f.setFromValue(0); f.setToValue(1);
            TranslateTransition t = new TranslateTransition(Duration.millis(320), b);
            t.setToX(0); t.setToY(0);
            t.setInterpolator(Motion.EASE);
            ParallelTransition one = new ParallelTransition(f, t);
            one.setDelay(Duration.millis(i * 60));
            bracketsIn.getChildren().add(one);
        }

        // A bright line sweeps once from top to bottom, like a boot scan.
        SequentialTransition scan = new SequentialTransition();
        if (live) {
            double travel = Math.max(getHeight(), 720) + 40;
            scanline.setTranslateY(-20);
            FadeTransition in = new FadeTransition(Duration.millis(120), scanline);
            in.setFromValue(0); in.setToValue(0.9);
            TranslateTransition move = new TranslateTransition(Duration.millis(900), scanline);
            move.setToY(travel);
            move.setInterpolator(Interpolator.EASE_IN);
            FadeTransition out = new FadeTransition(Duration.millis(200), scanline);
            out.setFromValue(0.9); out.setToValue(0);
            scan.getChildren().addAll(in, move, out);
        }

        // Light beams whip in from the right.
        ParallelTransition beamsIn = new ParallelTransition();
        for (int i = 0; i < beams.size(); i++) {
            Rectangle s = beams.get(i);
            double target = (double) s.getProperties().getOrDefault("baseOpacity", 1.0);
            if (!live) { s.setOpacity(target); continue; }
            s.setTranslateX(420);
            FadeTransition f = new FadeTransition(Duration.millis(240), s);
            f.setFromValue(0); f.setToValue(1);
            TranslateTransition t = new TranslateTransition(Duration.millis(560), s);
            t.setToX(0);
            t.setInterpolator(Motion.EASE);
            ParallelTransition one = new ParallelTransition(f, t);
            one.setDelay(Duration.millis(i * 100));
            beamsIn.getChildren().add(one);
        }

        // Glow blooms, the zodiac ring fades in, then the character slides in and settles.
        FadeTransition glowIn = new FadeTransition(Duration.millis(live ? 520 : 140), characterGlow);
        glowIn.setFromValue(0);
        glowIn.setToValue(0.6);
        glowIn.setDelay(Duration.millis(live ? 120 : 0));

        FadeTransition runesIn = new FadeTransition(Duration.millis(live ? 900 : 140), runes);
        runesIn.setFromValue(0);
        runesIn.setToValue(0.9);
        runesIn.setDelay(Duration.millis(live ? 200 : 0));

        character.setTranslateX(live ? 360 : 0);
        FadeTransition charFade = new FadeTransition(Duration.millis(live ? 420 : 160), character);
        charFade.setFromValue(0);
        charFade.setToValue(1);
        TranslateTransition charSlide = new TranslateTransition(Duration.millis(live ? 640 : 1), character);
        charSlide.setToX(0);
        charSlide.setInterpolator(Motion.EASE);
        ParallelTransition charIn = new ParallelTransition(charFade, charSlide);
        charIn.setDelay(Duration.millis(live ? 280 : 0));

        // Logo pops in with a little overshoot.
        StackPane logoBox = (StackPane) logo.getParent();
        FadeTransition logoFade = new FadeTransition(Duration.millis(live ? 320 : 120), logoBox);
        logoFade.setFromValue(0);
        logoFade.setToValue(1);
        logoFade.setDelay(Duration.millis(live ? 300 : 0));
        ParallelTransition logoIn = new ParallelTransition(logoFade);
        if (live) {
            logoBox.setScaleX(0.55);
            logoBox.setScaleY(0.55);
            // overshoot slightly, then settle (SPLINE control points can't leave [0,1], so two steps)
            ScaleTransition up = new ScaleTransition(Duration.millis(380), logoBox);
            up.setToX(1.08);
            up.setToY(1.08);
            up.setInterpolator(Motion.EASE);
            ScaleTransition settle = new ScaleTransition(Duration.millis(200), logoBox);
            settle.setToX(1);
            settle.setToY(1);
            settle.setInterpolator(Motion.EASE);
            SequentialTransition pop = new SequentialTransition(up, settle);
            pop.setDelay(Duration.millis(300));
            logoIn.getChildren().add(pop);
        }

        // Wordmark reveals one letter at a time.
        ParallelTransition lettersIn = new ParallelTransition();
        for (int i = 0; i < letters.size(); i++) {
            Text letter = letters.get(i);
            if (!live) { letter.setOpacity(1); letter.setTranslateY(0); continue; }
            FadeTransition f = new FadeTransition(Duration.millis(260), letter);
            f.setFromValue(0); f.setToValue(1);
            TranslateTransition t = new TranslateTransition(Duration.millis(320), letter);
            t.setToY(0);
            t.setInterpolator(Motion.EASE);
            ParallelTransition one = new ParallelTransition(f, t);
            one.setDelay(Duration.millis(560 + i * 70));
            lettersIn.getChildren().add(one);
        }

        Timeline underlineSweep = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(underline.widthProperty(), 0, Motion.EASE)),
                new KeyFrame(Duration.millis(live ? 460 : 1), new KeyValue(underline.widthProperty(), 230, Motion.EASE)));
        underlineSweep.setDelay(Duration.millis(live ? 1000 : 0));

        FadeTransition subtitleIn = new FadeTransition(Duration.millis(live ? 300 : 120), subtitle);
        subtitleIn.setFromValue(0);
        subtitleIn.setToValue(1);
        subtitleIn.setDelay(Duration.millis(live ? 1300 : 0));

        FadeTransition progressIn = new FadeTransition(Duration.millis(live ? 320 : 120), progressBlock);
        progressIn.setFromValue(0);
        progressIn.setToValue(1);
        progressIn.setDelay(Duration.millis(live ? 1350 : 0));

        FadeTransition tipIn = new FadeTransition(Duration.millis(live ? 320 : 120), tipRow);
        tipIn.setFromValue(0);
        tipIn.setToValue(1);
        tipIn.setDelay(Duration.millis(live ? 1600 : 0));

        if (live) {
            // The world pushes in very slowly for the whole splash.
            Timeline push = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(world.scaleXProperty(), 1.0), new KeyValue(world.scaleYProperty(), 1.0)),
                    new KeyFrame(Duration.millis(7000),
                            new KeyValue(world.scaleXProperty(), 1.07, Interpolator.EASE_OUT),
                            new KeyValue(world.scaleYProperty(), 1.07, Interpolator.EASE_OUT)));
            push.play();
            loops.add(push);

            loops.add(spin(runesOuter, 360, 70));
            loops.add(spin(runesInner, -360, 48));

            Timeline glowPulse = loop(new Timeline(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(characterGlow.scaleXProperty(), 0.94, Motion.EASE),
                            new KeyValue(characterGlow.scaleYProperty(), 0.94, Motion.EASE)),
                    new KeyFrame(Duration.millis(1500),
                            new KeyValue(characterGlow.scaleXProperty(), 1.08, Motion.EASE),
                            new KeyValue(characterGlow.scaleYProperty(), 1.08, Motion.EASE))));
            glowPulse.setAutoReverse(true);
            glowPulse.play();
            loops.add(glowPulse);

            Timeline logoPulse = loop(new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(logoGlow.opacityProperty(), 0.45, Motion.EASE)),
                    new KeyFrame(Duration.millis(1300), new KeyValue(logoGlow.opacityProperty(), 0.95, Motion.EASE))));
            logoPulse.setAutoReverse(true);
            logoPulse.play();
            loops.add(logoPulse);

            Timeline charFloat = loop(new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(character.translateYProperty(), 0, Motion.EASE)),
                    new KeyFrame(Duration.millis(2300), new KeyValue(character.translateYProperty(), -9, Motion.EASE))));
            charFloat.setAutoReverse(true);
            charFloat.setDelay(Duration.millis(900));
            charFloat.play();
            loops.add(charFloat);

            Random rnd = new Random(9);
            for (Circle star : twinklers) {
                double lo = 0.15 + rnd.nextDouble() * 0.2;
                double hi = 0.7 + rnd.nextDouble() * 0.3;
                Timeline tw = loop(new Timeline(
                        new KeyFrame(Duration.ZERO, new KeyValue(star.opacityProperty(), hi)),
                        new KeyFrame(Duration.millis(900 + rnd.nextInt(1600)), new KeyValue(star.opacityProperty(), lo))));
                tw.setAutoReverse(true);
                tw.setDelay(Duration.millis(rnd.nextInt(1200)));
                tw.play();
                loops.add(tw);
            }

            for (Circle ember : embers) {
                double period = (double) ember.getProperties().get("periodMs");
                double delay = (double) ember.getProperties().get("delayMs");
                Timeline rise = loop(new Timeline(
                        new KeyFrame(Duration.ZERO,
                                new KeyValue(ember.opacityProperty(), 0),
                                new KeyValue(ember.translateYProperty(), 14)),
                        new KeyFrame(Duration.millis(period * 0.25), new KeyValue(ember.opacityProperty(), 0.85)),
                        new KeyFrame(Duration.millis(period * 0.8), new KeyValue(ember.opacityProperty(), 0.85)),
                        new KeyFrame(Duration.millis(period),
                                new KeyValue(ember.opacityProperty(), 0),
                                new KeyValue(ember.translateYProperty(), -170, Interpolator.EASE_OUT))));
                rise.setDelay(Duration.millis(1200 + delay));
                rise.play();
                loops.add(rise);
            }

            // One timeline drives the bar, the percentage, the head and the status line together,
            // so they can never drift apart. Eased out: quick start, slow finish.
            Timeline bar = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(loadingFill.widthProperty(), 0)),
                    new KeyFrame(Duration.millis(3300), new KeyValue(loadingFill.widthProperty(), BAR_W, Interpolator.EASE_OUT)));
            bar.setDelay(Duration.millis(1350));
            bar.play();
            loops.add(bar);

            Timeline tips = loop(new Timeline(new KeyFrame(Duration.millis(1700), e -> nextTip())));
            tips.setDelay(Duration.millis(1600));
            tips.play();
            loops.add(tips);
        } else {
            loadingFill.setWidth(BAR_W);
            pctLabel.setText("100%");
            statusLabel.setText("Ready to play");
            loadingHead.setOpacity(0);
        }

        ParallelTransition entrance = new ParallelTransition(
                rootIn, bracketsIn, scan, beamsIn, glowIn, runesIn, charIn, logoIn, lettersIn,
                underlineSweep, subtitleIn, progressIn, tipIn);

        // Hold long enough that entrance + hold + exit totals at least 5s on screen, in both modes.
        PauseTransition hold = new PauseTransition(Duration.millis(live ? 3000 : 4750));

        FadeTransition exit = new FadeTransition(Duration.millis(live ? 380 : 140), this);
        exit.setFromValue(1);
        exit.setToValue(0);
        exit.setInterpolator(Motion.EASE);
        exit.setOnFinished(e -> {
            for (Animation a : loops) a.stop();
            setVisible(false);
            if (onDone != null) onDone.run();
        });

        new SequentialTransition(entrance, hold, exit).play();
    }

    private static Timeline spin(Group g, double degrees, double seconds) {
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(g.rotateProperty(), 0)),
                new KeyFrame(Duration.seconds(seconds), new KeyValue(g.rotateProperty(), degrees, Interpolator.LINEAR)));
        t.setCycleCount(Timeline.INDEFINITE);
        t.play();
        return t;
    }

    /** Cross-fades to the next tip. */
    private void nextTip() {
        tipIndex = (tipIndex + 1) % TIPS.length;
        FadeTransition out = new FadeTransition(Duration.millis(180), tipText);
        out.setToValue(0);
        out.setOnFinished(e -> {
            tipText.setText(TIPS[tipIndex]);
            FadeTransition in = new FadeTransition(Duration.millis(220), tipText);
            in.setToValue(1);
            in.play();
        });
        out.play();
    }
}
