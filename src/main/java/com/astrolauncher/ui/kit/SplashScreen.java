package com.astrolauncher.ui.kit;

import com.astrolauncher.logging.AppLogger;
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
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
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
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The launcher's boot splash, styled after big-game key-art loading screens: a clean light brand
 * panel on the left (logo lockup, runway guide lines, diamond registration marks, corner squares)
 * and a dramatic art panel on the right with a diagonal torn edge, the key art pushing in
 * slowly. A diagonal light sweep crosses
 * the art while a segmented loading bar fills bottom-left. Held for roughly five seconds, then the
 * art panel slides away to the right and the splash fades out. Nothing outside this class needs to
 * know how it works: {@link #playIntro} runs the sequence and calls back when done.
 *
 * <p>Honors Low-End Mode / "animations off" ({@link Motion#enabled()}): every piece still ends up
 * in its final, fully visible state, it just gets there with a quick fade instead of sliding.
 */
public final class SplashScreen extends StackPane {

    private static final int SEGMENTS = 26;
    private static final double SEG_PITCH = 14.4;
    private static final double SEG_W = 9;

    private static final String[] TIPS = {
            "Press Refresh on the Play page if a new Minecraft version isn't listed yet.",
            "Use Modded Loader to install Fabric, Quilt, NeoForge or Forge in a couple of clicks.",
            "Run Astro Health in Labs to catch Java and disk problems before you play.",
            "Time you spend playing earns Astro Points and raises your global rank.",
            "Modpacks you download from the Mods page show up under the Modpacks tab."
    };

    private final List<Animation> loops = new ArrayList<>();
    private final List<Circle> twinklers = new ArrayList<>();
    private final List<Text> letters = new ArrayList<>();
    private final List<Polygon> segments = new ArrayList<>();
    private final List<Color> segmentColors = new ArrayList<>();

    // A Pane (not a Group): the splash StackPane stretches it to fill, anchoring the clipped
    // art at the splash origin. A Group would be centered at its pref size instead, which made
    // the panel position depend on fragile pref-size convergence.
    private final Pane artGroup = new Pane();
    private final ImageView artView;
    private final Rectangle sweep = new Rectangle(230, 0);
    private Polygon sparkleBig;
    private Polygon artClip;
    private final Pane decorLayer = new Overlay();
    private final Line edgeLine = new Line();
    private final Line edgeLineFaint = new Line();
    private final Pane logoBox;
    private final Circle logoGlow = new Circle(56);
    private final Rectangle underline = new Rectangle(252, 2);
    private final Text subtitle;
    private final VBox loadBlock;
    private final Text statusLabel = new Text("Preparing your launcher");
    private final Text pctLabel = new Text("0%");
    private final Text tipText = new Text();
    private final SimpleDoubleProperty progress = new SimpleDoubleProperty(0);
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
        setMouseTransparent(true);

        Region base = new Region();
        base.getStyleClass().add("splash-backdrop");
        // Inline fallback light panel: if splash.css ever fails to load, the splash must still
        // paint a light backdrop instead of showing the dark app background through it.
        base.setStyle("-fx-background-color: linear-gradient(to right, #f7f3fd 0%, #efe9fb 45%, #e7ddf9 62%, #dccdf8 100%);");
        base.setMouseTransparent(true);

        // ---- right art panel: world art + light sweep, clipped to a diagonal-edged polygon ----
        Image artImage = loadImage("/images/splash-keyart.jpg");
        if (artImage == null || artImage.getWidth() <= 0 || artImage.getHeight() <= 0) {
            artImage = loadImage("/images/play-world.png"); // older bundled art: always present
        }
        if (artImage == null || artImage.getWidth() <= 0 || artImage.getHeight() <= 0) {
            artImage = loadImage("/images/hero-background.jpg");
        }
        artView = new ImageView(artImage);
        artView.setPreserveRatio(true);
        artView.setSmooth(true);
        artView.setMouseTransparent(true);
        artView.fitHeightProperty().bind(heightProperty().multiply(1.04));
        double artW = artView.getImage() != null ? artView.getImage().getWidth() : 0;
        double artH = artView.getImage() != null ? artView.getImage().getHeight() : 0;
        double artRatio = (artW > 0 && artH > 0) ? artW / artH : 16.0 / 9.0;
        artView.fitWidthProperty().bind(artView.fitHeightProperty().multiply(artRatio));
        artView.layoutXProperty().bind(widthProperty().subtract(artView.fitWidthProperty()).add(8));
        artView.layoutYProperty().bind(heightProperty().multiply(0.5)
                .subtract(artView.fitHeightProperty().divide(2)));
        artView.setScaleX(1.05);
        artView.setScaleY(1.05);

        sweep.getStyleClass().add("splash-sweep");
        sweep.setMouseTransparent(true);
        sweep.setRotate(-16);
        sweep.heightProperty().bind(heightProperty().multiply(1.5));
        sweep.layoutYProperty().bind(heightProperty().multiply(-0.25));
        sweep.layoutXProperty().bind(widthProperty().multiply(0.30));
        sweep.setOpacity(0);

        Rectangle artShade = new Rectangle();
        artShade.getStyleClass().add("splash-art-shade");
        artShade.setMouseTransparent(true);
        artShade.layoutXProperty().bind(widthProperty().multiply(0.44));
        artShade.widthProperty().bind(widthProperty().multiply(0.60));
        artShade.heightProperty().bind(heightProperty());

        Polygon clip = new Polygon();
        Runnable updateClip = () -> {
            double w = getWidth(), h = getHeight();
            clip.getPoints().setAll(w * 0.500, 0.0, w, 0.0, w, h, w * 0.600, h);
        };
        widthProperty().addListener((o, a, b) -> updateClip.run());
        heightProperty().addListener((o, a, b) -> updateClip.run());
        layoutBoundsProperty().addListener((o, a, b) -> updateClip.run());
        sceneProperty().addListener((o, a, b) -> updateClip.run());
        updateClip.run();
        artClip = clip;

        artGroup.getChildren().addAll(artView, sweep, artShade);
        artGroup.setClip(clip);
        artGroup.setMouseTransparent(true);
        artGroup.setOpacity(0);
        artGroup.setTranslateX(340);

        // Bright diagonal edge lines along the torn panel boundary.
        edgeLine.getStyleClass().add("splash-edge");
        edgeLineFaint.getStyleClass().add("splash-edge-faint");
        edgeLine.setMouseTransparent(true);
        edgeLineFaint.setMouseTransparent(true);
        edgeLine.startXProperty().bind(widthProperty().multiply(0.502));
        edgeLine.setStartY(-6);
        edgeLine.endXProperty().bind(widthProperty().multiply(0.602));
        edgeLine.endYProperty().bind(heightProperty().add(6));
        edgeLineFaint.startXProperty().bind(widthProperty().multiply(0.502).subtract(11));
        edgeLineFaint.setStartY(-6);
        edgeLineFaint.endXProperty().bind(widthProperty().multiply(0.602).subtract(11));
        edgeLineFaint.endYProperty().bind(heightProperty().add(6));
        edgeLine.setOpacity(0);
        edgeLineFaint.setOpacity(0);
        edgeLine.setTranslateX(340);
        edgeLineFaint.setTranslateX(340);

        // ---- left panel decoration: guide curves, orbit scribble, diamonds, corners, micro text ----
        decorLayer.getChildren().add(runway(false));
        decorLayer.getChildren().add(runway(true));

        Group scribble = buildScribble();
        scribble.layoutXProperty().bind(widthProperty().multiply(0.225));
        scribble.layoutYProperty().bind(heightProperty().multiply(0.075));
        decorLayer.getChildren().add(scribble);

        // Orbit ring around the brand lockup, with sparkles sitting on the ring.
        Ellipse orbit = new Ellipse(0, 0, 238, 54);
        orbit.getStyleClass().add("splash-orbit");
        orbit.setFill(Color.TRANSPARENT);
        orbit.setStrokeWidth(3);
        orbit.setRotate(-13);
        orbit.setMouseTransparent(true);
        orbit.centerXProperty().bind(widthProperty().multiply(0.205));
        orbit.centerYProperty().bind(heightProperty().multiply(0.5).subtract(18));
        decorLayer.getChildren().add(orbit);

        sparkleBig = sparkle(0.155, 0.395, 1.0);
        decorLayer.getChildren().add(sparkleBig);
        decorLayer.getChildren().add(sparkle(0.255, 0.432, 0.55));
        decorLayer.getChildren().add(sparkle(0.072, 0.552, 0.45));
        decorLayer.getChildren().add(sparkle(0.312, 0.588, 0.6));

        decorLayer.getChildren().add(diamond(0.175, 0.27));
        decorLayer.getChildren().add(diamond(0.285, 0.27));
        decorLayer.getChildren().add(diamond(0.175, 0.73));
        decorLayer.getChildren().add(diamond(0.285, 0.73));

        for (double[] corner : new double[][]{{22, 22}, {-29, 22}, {22, -29}, {-29, -29}}) {
            Rectangle sq = new Rectangle(7, 7);
            sq.getStyleClass().add("splash-corner-sq");
            sq.setMouseTransparent(true);
            if (corner[0] < 0) sq.layoutXProperty().bind(widthProperty().add(corner[0]));
            else sq.layoutXProperty().set(corner[0]);
            if (corner[1] < 0) sq.layoutYProperty().bind(heightProperty().add(corner[1]));
            else sq.layoutYProperty().set(corner[1]);
            decorLayer.getChildren().add(sq);
        }

        Text microTop = microText("A S T R O   L A U N C H E R");
        microTop.layoutXProperty().bind(widthProperty().multiply(0.055));
        microTop.setLayoutY(38);
        microTop.setX(0);
        microTop.setY(0);
        decorLayer.getChildren().add(microTop);

        Text microBottom = microText("C R A F T   .   P L A Y   .   R E P E A T");
        microBottom.layoutXProperty().bind(widthProperty().multiply(0.055));
        microBottom.layoutYProperty().bind(heightProperty().multiply(0.655));
        decorLayer.getChildren().add(microBottom);

        // Vertical micro label just left of the art panel edge (rotation pivots on bounds center).
        Text vertical = microText("P R E P A R I N G   W O R L D");
        vertical.setRotate(-90);
        vertical.layoutXProperty().bind(widthProperty().multiply(0.478).subtract(115));
        vertical.layoutYProperty().bind(heightProperty().multiply(0.5).subtract(6));
        decorLayer.getChildren().add(vertical);

        decorLayer.setOpacity(0);

        // ---- faint stars over the dark left panel ----
        Overlay stars = new Overlay();
        Random rnd = new Random(5);
        for (int i = 0; i < 55; i++) {
            double fx = rnd.nextDouble() * 0.44;
            double fy = rnd.nextDouble();
            Circle s = new Circle(0.6 + rnd.nextDouble() * 1.2, Color.web("#8b5cf6", 0.25 + rnd.nextDouble() * 0.4));
            s.layoutXProperty().bind(widthProperty().multiply(fx));
            s.layoutYProperty().bind(heightProperty().multiply(fy));
            if (i % 3 == 0) twinklers.add(s);
            stars.getChildren().add(s);
        }


        // ---- brand lockup, left-center ----
        logoGlow.getStyleClass().add("splash-logo-glow");
        logoGlow.setEffect(new GaussianBlur(24));
        logoGlow.setMouseTransparent(true);
        ImageView logo = new ImageView(loadImage("/images/logo.png", 168));
        logo.setFitWidth(84);
        logo.setFitHeight(84);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        logo.getStyleClass().add("splash-logo");
        logoBox = new StackPane(logoGlow, logo);
        logoBox.setMinSize(84, 84);
        logoBox.setMaxSize(84, 84);
        logoBox.setOpacity(0);

        HBox lettersRow = new HBox(3);
        lettersRow.setAlignment(Pos.CENTER_LEFT);
        for (char c : "ASTRO".toCharArray()) {
            Text t = new Text(String.valueOf(c));
            t.getStyleClass().add("splash-wordmark");
            t.setOpacity(0);
            t.setTranslateY(16);
            letters.add(t);
            lettersRow.getChildren().add(t);
        }
        underline.getStyleClass().add("splash-underline");
        underline.setFill(Color.web("#7c3aed"));
        underline.setWidth(0);
        subtitle = new Text("L A U N C H E R");
        subtitle.getStyleClass().add("splash-subtitle");
        subtitle.setOpacity(0);
        VBox wordBox = new VBox(2, lettersRow, underline, subtitle);
        wordBox.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(underline, new Insets(4, 0, 7, 3));
        VBox.setMargin(subtitle, new Insets(0, 0, 0, 4));
        HBox brand = new HBox(18, logoBox, wordBox);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.setMouseTransparent(true);

        // ---- loading block, bottom-left: status, segmented bar + %, rotating tip ----
        Pane segPane = buildSegments();
        statusLabel.getStyleClass().add("splash-status");
        pctLabel.getStyleClass().add("splash-pct");
        HBox barRow = new HBox(16, segPane, pctLabel);
        barRow.setAlignment(Pos.CENTER_LEFT);
        tipText.getStyleClass().add("splash-tip");
        tipText.setText(TIPS[0]);
        tipText.setWrappingWidth(430);
        loadBlock = new VBox(9, statusLabel, barRow, tipText);
        loadBlock.setAlignment(Pos.CENTER_LEFT);
        loadBlock.setMouseTransparent(true);
        loadBlock.setOpacity(0);
        loadBlock.setTranslateY(16);

        getChildren().addAll(base, artGroup, stars, decorLayer, edgeLineFaint, edgeLine);
        getChildren().addAll(brand, loadBlock);
        StackPane.setAlignment(brand, Pos.CENTER_LEFT);
        StackPane.setMargin(brand, new Insets(0, 0, 36, 90));
        StackPane.setAlignment(loadBlock, Pos.BOTTOM_LEFT);
        StackPane.setMargin(loadBlock, new Insets(0, 0, 52, 90));
    }

    /** Striped runway trapezoid converging toward the middle (top=false: bottom runway). */
    private Pane runway(boolean top) {
        Polygon poly = new Polygon();
        poly.getStyleClass().add("splash-runway");
        poly.setMouseTransparent(true);
        Runnable update = () -> {
            double w = getWidth(), h = getHeight();
            if (top) {
                poly.getPoints().setAll(w * 0.050, 0.0, w * 0.400, 0.0, w * 0.285, h * 0.27, w * 0.175, h * 0.27);
            } else {
                poly.getPoints().setAll(w * 0.050, h, w * 0.400, h, w * 0.285, h * 0.73, w * 0.175, h * 0.73);
            }
        };
        widthProperty().addListener((o, a, b) -> update.run());
        heightProperty().addListener((o, a, b) -> update.run());
        update.run();
        Pane group = new Pane(poly);
        group.setMouseTransparent(true);
        for (double f : new double[] {0.28, 0.52, 0.76}) {
            Line stripe = new Line();
            stripe.getStyleClass().add("splash-runway-stripe");
            stripe.setMouseTransparent(true);
            double left = 0.050 + 0.125 * f;
            double right = 0.400 - 0.115 * f;
            stripe.startXProperty().bind(widthProperty().multiply(left));
            stripe.endXProperty().bind(widthProperty().multiply(right));
            if (top) {
                stripe.startYProperty().bind(heightProperty().multiply(0.27 * f));
                stripe.endYProperty().bind(heightProperty().multiply(0.27 * f));
            } else {
                stripe.startYProperty().bind(heightProperty().multiply(1 - 0.27 * f));
                stripe.endYProperty().bind(heightProperty().multiply(1 - 0.27 * f));
            }
            group.getChildren().add(stripe);
        }
        return group;
    }

    /** Orbit scribble: two tilted ellipses and a diamond where they cross. */
    private Group buildScribble() {
        Group g = new Group();
        g.setMouseTransparent(true);
        Ellipse e1 = new Ellipse(0, 0, 30, 13);
        e1.setFill(Color.TRANSPARENT);
        e1.getStyleClass().add("splash-decor");
        e1.setStrokeWidth(1.2);
        e1.setRotate(-18);
        Ellipse e2 = new Ellipse(0, 0, 20, 9);
        e2.setFill(Color.TRANSPARENT);
        e2.getStyleClass().add("splash-decor-faint");
        e2.setStrokeWidth(1.2);
        e2.setRotate(24);
        Polygon d = new Polygon(0, -6, 6, 0, 0, 6, -6, 0);
        d.getStyleClass().add("splash-diamond");
        g.getChildren().addAll(e1, e2, d);
        return g;
    }

    /** Small diamond registration mark at a fraction of the splash size. */
    private Polygon diamond(double fx, double fy) {
        Polygon d = new Polygon(0, -6, 6, 0, 0, 6, -6, 0);
        d.getStyleClass().add("splash-diamond");
        d.setMouseTransparent(true);
        d.layoutXProperty().bind(widthProperty().multiply(fx));
        d.layoutYProperty().bind(heightProperty().multiply(fy));
        return d;
    }

    /** Four-point sparkle star at a fraction of the splash size. */
    private Polygon sparkle(double fx, double fy, double scale) {
        Polygon sp = new Polygon(0, -15, 4, -4, 15, 0, 4, 4, 0, 15, -4, 4, -15, 0, -4, -4);
        sp.getStyleClass().add("splash-sparkle");
        sp.setScaleX(scale);
        sp.setScaleY(scale);
        sp.setMouseTransparent(true);
        sp.layoutXProperty().bind(widthProperty().multiply(fx));
        sp.layoutYProperty().bind(heightProperty().multiply(fy));
        return sp;
    }

    private Text microText(String s) {
        Text t = new Text(s);
        t.getStyleClass().add("splash-micro");
        t.setMouseTransparent(true);
        return t;
    }

    /** The segmented loading bar: slanted ticks that light up violet-to-mint as progress runs. */
    private Pane buildSegments() {
        Pane pane = new Pane();
        pane.setMinSize(SEGMENTS * SEG_PITCH + 6, 14);
        pane.setPrefSize(SEGMENTS * SEG_PITCH + 6, 14);
        pane.setMaxSize(SEGMENTS * SEG_PITCH + 6, 14);
        pane.setMouseTransparent(true);
        Color from = Color.web("#7c3aed");
        Color to = Color.web("#14b8a6");
        Color dim = Color.web("rgba(109,40,217,0.18)");
        for (int i = 0; i < SEGMENTS; i++) {
            double x = i * SEG_PITCH;
            Polygon seg = new Polygon(x, 11, x + 5, 3, x + 5 + SEG_W, 3, x + SEG_W, 11);
            seg.setFill(dim);
            seg.setMouseTransparent(true);
            segments.add(seg);
            segmentColors.add(from.interpolate(to, SEGMENTS == 1 ? 0 : (double) i / (SEGMENTS - 1)));
            pane.getChildren().add(seg);
        }
        progress.addListener((o, oldV, newV) -> {
            double f = Math.max(0, Math.min(1, newV.doubleValue()));
            int lit = (int) Math.round(f * SEGMENTS);
            for (int i = 0; i < SEGMENTS; i++) {
                segments.get(i).setFill(i < lit ? segmentColors.get(i) : dim);
            }
            pctLabel.setText(Math.round(f * 100) + "%");
            statusLabel.setText(f < 0.20 ? "Preparing your launcher"
                    : f < 0.45 ? "Loading your profile"
                    : f < 0.70 ? "Warming up the stars"
                    : f < 0.95 ? "Polishing the pixels"
                    : "Ready to play");
        });
        return pane;
    }

    private static Image loadImage(String path) {
        return loadImage(path, 1600);
    }

    /** Loads an image decoded at most {@code maxPx} on its long side: splash art is only ever
     *  shown scaled down, so full-resolution pixels are pure RAM waste. Synchronous on purpose:
     *  the splash sizes its layout from these dimensions, and a background load would report
     *  0x0 (NaN ratio -> corrupted layout) and pop in late. */
    private static Image loadImage(String path, double maxPx) {
        try (var stream = SplashScreen.class.getResourceAsStream(path)) {
            return stream == null ? null : new Image(stream, maxPx, maxPx, true, false);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Timeline loop(Timeline t) {
        t.setCycleCount(Timeline.INDEFINITE);
        return t;
    }

    private void setFinalState() {
        artGroup.setOpacity(1);
        artGroup.setTranslateX(0);
        edgeLine.setOpacity(1);
        edgeLineFaint.setOpacity(1);
        edgeLine.setTranslateX(0);
        edgeLineFaint.setTranslateX(0);
        decorLayer.setOpacity(1);
        logoBox.setOpacity(1);
        logoBox.setScaleX(1);
        logoBox.setScaleY(1);
        for (Text letter : letters) {
            letter.setOpacity(1);
            letter.setTranslateY(0);
        }
        underline.setWidth(252);
        subtitle.setOpacity(1);
        loadBlock.setOpacity(1);
        loadBlock.setTranslateY(0);
        progress.set(1);
    }

    /**
     * Plays the full entrance + hold + exit sequence, then runs {@code onDone} (which should remove
     * this node from its parent). Safe to call once; this node is meant to be thrown away after.
     */
    public void playIntro(Runnable onDone) {
        // Diagnostics: if the splash ever renders wrong, the log names its laid-out size and
        // whether the key art actually decoded (missing art + black panel was reported once).
        try {
            if (artClip != null) {
                double w = getWidth(), h = getHeight();
                artClip.getPoints().setAll(w * 0.500, 0.0, w, 0.0, w, h, w * 0.600, h);
            }
            javafx.scene.image.Image art = artView.getImage();
            AppLogger.get().info("Splash", "start w=" + getWidth() + " h=" + getHeight()
                    + " bounds=" + getLayoutBounds()
                    + " art=" + (art == null ? "null" : art.getWidth() + "x" + art.getHeight())
                    + " clip=" + (artClip == null ? "null" : artClip.getPoints())
                    + " parent=" + (getParent() == null ? "none" : getParent().getClass().getSimpleName()));
        } catch (Throwable ignored) { }
        boolean live = Motion.enabled();
        double travelW = Math.max(getWidth(), 1280);

        FadeTransition rootIn = new FadeTransition(Duration.millis(live ? 260 : 130), this);
        rootIn.setFromValue(0);
        rootIn.setToValue(1);

        // Art panel slides in from the right.
        ParallelTransition artIn = new ParallelTransition();
        if (live) {
            FadeTransition artFade = new FadeTransition(Duration.millis(520), artGroup);
            artFade.setFromValue(0);
            artFade.setToValue(1);
            TranslateTransition artSlide = new TranslateTransition(Duration.millis(720), artGroup);
            artSlide.setToX(0);
            artSlide.setInterpolator(Motion.EASE);
            artIn.getChildren().addAll(artFade, artSlide);

            artIn.getChildren().add(fadeIn(edgeLine, 300, 420));
            artIn.getChildren().add(fadeIn(edgeLineFaint, 300, 500));
            artIn.getChildren().add(slideTo(edgeLine, 720, 0, 0));
            artIn.getChildren().add(slideTo(edgeLineFaint, 720, 0, 0));
            artIn.getChildren().add(fadeIn(decorLayer, 650, 320));
        } else {
            artIn.getChildren().add(fadeIn(artGroup, 130, 0));
        }

        // Logo pops in with a little overshoot; wordmark letters stagger.
        ParallelTransition brandIn = new ParallelTransition();
        if (live) {
            logoBox.setScaleX(0.55);
            logoBox.setScaleY(0.55);
            ScaleTransition up = new ScaleTransition(Duration.millis(380), logoBox);
            up.setToX(1.08);
            up.setToY(1.08);
            up.setInterpolator(Motion.EASE);
            ScaleTransition settle = new ScaleTransition(Duration.millis(200), logoBox);
            settle.setToX(1);
            settle.setToY(1);
            settle.setInterpolator(Motion.EASE);
            SequentialTransition pop = new SequentialTransition(up, settle);
            pop.setDelay(Duration.millis(340));
            brandIn.getChildren().addAll(fadeIn(logoBox, 300, 340), pop);

            for (int i = 0; i < letters.size(); i++) {
                Text letter = letters.get(i);
                ParallelTransition one = new ParallelTransition(
                        fadeIn(letter, 260, 600 + i * 80),
                        slideToY(letter, 320, 0, 600 + i * 80));
                brandIn.getChildren().add(one);
            }
            brandIn.getChildren().add(fadeIn(subtitle, 300, 1250));
        } else {
            brandIn.getChildren().add(fadeIn(logoBox, 120, 0));
        }

        Timeline underlineSweep = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(underline.widthProperty(), 0, Motion.EASE)),
                new KeyFrame(Duration.millis(live ? 460 : 1), new KeyValue(underline.widthProperty(), 252, Motion.EASE)));
        underlineSweep.setDelay(Duration.millis(live ? 1080 : 0));

        ParallelTransition loadIn = new ParallelTransition();
        if (live) {
            loadIn.getChildren().addAll(fadeIn(loadBlock, 340, 950), slideToY(loadBlock, 380, 0, 950));
        } else {
            loadIn.getChildren().add(fadeIn(loadBlock, 120, 0));
        }

        ParallelTransition entrance = new ParallelTransition(rootIn, artIn, brandIn, loadIn);
        entrance.getChildren().add(underlineSweep);

        if (live) {
            // Slow push-in on the world art for the whole splash.
            Timeline push = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(artView.scaleXProperty(), 1.05), new KeyValue(artView.scaleYProperty(), 1.05)),
                    new KeyFrame(Duration.millis(7000),
                            new KeyValue(artView.scaleXProperty(), 1.13, Interpolator.EASE_OUT),
                            new KeyValue(artView.scaleYProperty(), 1.13, Interpolator.EASE_OUT)));
            push.play();
            loops.add(push);

            // Diagonal light sweep crossing the art panel, repeating with a rest.
            double sweepTravel = travelW * 0.55;
            Timeline sweepTl = loop(new Timeline(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(sweep.translateXProperty(), 0), new KeyValue(sweep.opacityProperty(), 0)),
                    new KeyFrame(Duration.millis(350), new KeyValue(sweep.opacityProperty(), 0.85)),
                    new KeyFrame(Duration.millis(2250),
                            new KeyValue(sweep.translateXProperty(), sweepTravel, Interpolator.LINEAR),
                            new KeyValue(sweep.opacityProperty(), 0.85)),
                    new KeyFrame(Duration.millis(2550), new KeyValue(sweep.opacityProperty(), 0)),
                    new KeyFrame(Duration.millis(3600), new KeyValue(sweep.translateXProperty(), sweepTravel))));
            sweepTl.setDelay(Duration.millis(1500));
            sweepTl.play();
            loops.add(sweepTl);

            Timeline sparklePulse = loop(new Timeline(
                    new KeyFrame(Duration.ZERO,
                            new KeyValue(sparkleBig.scaleXProperty(), 0.75, Motion.EASE),
                            new KeyValue(sparkleBig.scaleYProperty(), 0.75, Motion.EASE)),
                    new KeyFrame(Duration.millis(1300),
                            new KeyValue(sparkleBig.scaleXProperty(), 1.12, Motion.EASE),
                            new KeyValue(sparkleBig.scaleYProperty(), 1.12, Motion.EASE))));
            sparklePulse.setAutoReverse(true);
            sparklePulse.play();
            loops.add(sparklePulse);

            Timeline logoPulse = loop(new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(logoGlow.opacityProperty(), 0.45, Motion.EASE)),
                    new KeyFrame(Duration.millis(1300), new KeyValue(logoGlow.opacityProperty(), 0.95, Motion.EASE))));
            logoPulse.setAutoReverse(true);
            logoPulse.play();
            loops.add(logoPulse);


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

            // One timeline drives the segmented bar, percentage and status line together.
            Timeline bar = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(progress, 0)),
                    new KeyFrame(Duration.millis(1700), new KeyValue(progress, 0.55, Motion.EASE)),
                    new KeyFrame(Duration.millis(3600), new KeyValue(progress, 1, Motion.EASE)));
            bar.setDelay(Duration.millis(950));
            bar.play();
            loops.add(bar);

            Timeline tips = loop(new Timeline(new KeyFrame(Duration.millis(2600), e -> nextTip())));
            tips.setDelay(Duration.millis(1900));
            tips.play();
            loops.add(tips);
        } else {
            setFinalState();
        }

        // Hold long enough that entrance + hold + exit totals at least 5s on screen, in both modes.
        PauseTransition hold = new PauseTransition(Duration.millis(live ? 2900 : 4700));

        // Exit: the art panel slides away right while the whole splash fades.
        FadeTransition exitFade = new FadeTransition(Duration.millis(live ? 420 : 140), this);
        exitFade.setFromValue(1);
        exitFade.setToValue(0);
        exitFade.setInterpolator(Motion.EASE);
        ParallelTransition exit = new ParallelTransition(exitFade);
        if (live) {
            TranslateTransition artOut = new TranslateTransition(Duration.millis(420), artGroup);
            artOut.setToX(240);
            artOut.setInterpolator(Motion.EASE);
            TranslateTransition edgeOut = new TranslateTransition(Duration.millis(420), edgeLine);
            edgeOut.setToX(240);
            edgeOut.setInterpolator(Motion.EASE);
            TranslateTransition edgeFaintOut = new TranslateTransition(Duration.millis(420), edgeLineFaint);
            edgeFaintOut.setToX(240);
            edgeFaintOut.setInterpolator(Motion.EASE);
            exit.getChildren().addAll(artOut, edgeOut, edgeFaintOut);
        }
        exit.setOnFinished(e -> {
            AppLogger.get().info("Splash", "exit animation finished w=" + getWidth() + " h=" + getHeight());
            for (Animation a : loops) a.stop();
            setVisible(false);
            if (onDone != null) onDone.run();
        });

        new SequentialTransition(entrance, hold, exit).play();
    }

    private static FadeTransition fadeIn(javafx.scene.Node node, double millis, double delayMs) {
        return fadeIn(node, millis, delayMs, 1.0);
    }

    private static FadeTransition fadeIn(javafx.scene.Node node, double millis, double delayMs, double to) {
        FadeTransition f = new FadeTransition(Duration.millis(millis), node);
        f.setFromValue(0);
        f.setToValue(to);
        f.setDelay(Duration.millis(delayMs));
        return f;
    }

    private static TranslateTransition slideTo(javafx.scene.Node node, double millis, double toX, double delayMs) {
        TranslateTransition t = new TranslateTransition(Duration.millis(millis), node);
        t.setToX(toX);
        t.setInterpolator(Motion.EASE);
        t.setDelay(Duration.millis(delayMs));
        return t;
    }

    private static TranslateTransition slideToY(javafx.scene.Node node, double millis, double toY, double delayMs) {
        TranslateTransition t = new TranslateTransition(Duration.millis(millis), node);
        t.setToY(toY);
        t.setInterpolator(Motion.EASE);
        t.setDelay(Duration.millis(delayMs));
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
