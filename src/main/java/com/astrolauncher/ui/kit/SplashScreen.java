package com.astrolauncher.ui.kit;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.ui.Motion;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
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
import javafx.scene.shape.Polygon;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * The launcher's boot splash: the key-art image fills the screen exactly as authored (no zoom,
 * no crop animation, no clip), with Astro branding in the empty top-left space and the loading
 * block (status line, segmented bar, percentage, rotating tip) along the bottom-left. The whole
 * splash simply fades in, holds for a few seconds, and fades out. Nothing outside this class
 * needs to know how it works: {@link #playIntro} runs the sequence and calls back when done.
 *
 * <p>Honors Low-End Mode / "animations off" ({@link Motion#enabled()}): every piece still ends up
 * in its final, fully visible state, it just gets there with a quick fade.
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
    private final List<Text> letters = new ArrayList<>();
    private final List<Polygon> segments = new ArrayList<>();
    private final List<Color> segmentColors = new ArrayList<>();

    private final ImageView background;
    private final Circle logoGlow = new Circle(42);
    private final StackPane logoBox;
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

        // Light fallback panel behind the artwork (also painted inline so it shows even if
        // splash.css fails to load).
        Region base = new Region();
        base.getStyleClass().add("splash-backdrop");
        base.setStyle("-fx-background-color: linear-gradient(to right, #f7f3fd 0%, #efe9fb 45%, #e7ddf9 62%, #dccdf8 100%);");
        base.setMouseTransparent(true);

        // The key art, exactly as authored: sized to cover the splash (same 16:9 aspect, so
        // nothing is cropped at normal sizes), never zoomed, panned or clipped.
        Image art = loadImage("/images/splash-screen.png", 1920);
        if (art == null || art.getWidth() <= 0 || art.getHeight() <= 0) {
            art = loadImage("/images/play-world.png", 1920);
        }
        background = new ImageView(art);
        background.setPreserveRatio(true);
        background.setSmooth(true);
        background.setMouseTransparent(true);
        double ratio = (art != null && art.getWidth() > 0 && art.getHeight() > 0)
                ? art.getWidth() / art.getHeight() : 16.0 / 9.0;
        background.fitHeightProperty().bind(Bindings.max(heightProperty(), widthProperty().divide(ratio)));
        background.fitWidthProperty().bind(background.fitHeightProperty().multiply(ratio));
        background.layoutXProperty().bind(widthProperty().subtract(background.fitWidthProperty()).divide(2));
        background.layoutYProperty().bind(heightProperty().subtract(background.fitHeightProperty()).divide(2));

        // Astro brand lockup in the empty top-left space of the artwork.
        logoGlow.getStyleClass().add("splash-logo-glow");
        logoGlow.setEffect(new GaussianBlur(20));
        logoGlow.setMouseTransparent(true);
        ImageView logo = new ImageView(loadImage("/images/logo.png", 168));
        logo.setFitWidth(56);
        logo.setFitHeight(56);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        logo.getStyleClass().add("splash-logo");
        logoBox = new StackPane(logoGlow, logo);
        logoBox.setMinSize(56, 56);
        logoBox.setMaxSize(56, 56);
        logoBox.setOpacity(0);

        HBox lettersRow = new HBox(2);
        lettersRow.setAlignment(Pos.CENTER_LEFT);
        for (char c : "ASTRO".toCharArray()) {
            Text t = new Text(String.valueOf(c));
            t.getStyleClass().add("splash-wordmark");
            t.setOpacity(0);
            t.setTranslateY(10);
            letters.add(t);
            lettersRow.getChildren().add(t);
        }
        subtitle = new Text("L A U N C H E R");
        subtitle.getStyleClass().add("splash-subtitle");
        subtitle.setOpacity(0);
        VBox wordBox = new VBox(1, lettersRow, subtitle);
        wordBox.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(subtitle, new Insets(0, 0, 0, 3));
        HBox brand = new HBox(14, logoBox, wordBox);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.setMouseTransparent(true);
        brand.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        // Loading block along the bottom-left, over the artwork's light runway space.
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
        loadBlock.setTranslateY(14);
        loadBlock.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        Overlay bgLayer = new Overlay();
        bgLayer.getChildren().add(background);
        getChildren().addAll(base, bgLayer, brand, loadBlock);
        StackPane.setAlignment(brand, Pos.TOP_LEFT);
        StackPane.setMargin(brand, new Insets(30, 0, 0, 38));
        StackPane.setAlignment(loadBlock, Pos.BOTTOM_LEFT);
        StackPane.setMargin(loadBlock, new Insets(0, 0, 46, 38));
        StackPane.setFillWidth(brand, false);
        StackPane.setFillHeight(brand, false);
        StackPane.setFillWidth(loadBlock, false);
        StackPane.setFillHeight(loadBlock, false);

        setOpacity(0);
    }

    /** The segmented loading bar: slanted ticks that light up violet-to-teal as progress runs. */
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

    /**
     * Loads an image decoded at most {@code maxPx} on its long side, synchronously: the splash
     * sizes its layout from these dimensions, so a background load (0x0 at read time) would
     * corrupt the layout and pop in late. Splash art is shown scaled down, so full-resolution
     * pixels beyond this cap are pure RAM waste.
     */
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
        logoBox.setOpacity(1);
        for (Text letter : letters) {
            letter.setOpacity(1);
            letter.setTranslateY(0);
        }
        subtitle.setOpacity(1);
        loadBlock.setOpacity(1);
        loadBlock.setTranslateY(0);
        progress.set(1);
    }

    /**
     * Plays the entrance + hold + exit sequence, then runs {@code onDone} (which should remove
     * this node from its parent). Safe to call once; this node is meant to be thrown away after.
     */
    public void playIntro(Runnable onDone) {
        // Diagnostics: if the splash ever renders wrong, the log names its laid-out size and
        // whether the artwork decoded (a blank panel was reported once).
        try {
            Image art = background.getImage();
            AppLogger.get().info("Splash", "start w=" + getWidth() + " h=" + getHeight()
                    + " art=" + (art == null ? "null" : art.getWidth() + "x" + art.getHeight())
                    + " parent=" + (getParent() == null ? "none" : getParent().getClass().getSimpleName()));
        } catch (Throwable ignored) { }
        boolean live = Motion.enabled();

        FadeTransition rootIn = new FadeTransition(Duration.millis(live ? 300 : 130), this);
        rootIn.setFromValue(0);
        rootIn.setToValue(1);

        ParallelTransition brandIn = new ParallelTransition();
        if (live) {
            brandIn.getChildren().add(fadeIn(logoBox, 320, 250));
            for (int i = 0; i < letters.size(); i++) {
                Text letter = letters.get(i);
                brandIn.getChildren().add(fadeIn(letter, 240, 350 + i * 60));
                brandIn.getChildren().add(slideToY(letter, 280, 0, 350 + i * 60));
            }
            brandIn.getChildren().add(fadeIn(subtitle, 300, 700));
        } else {
            brandIn.getChildren().add(fadeIn(logoBox, 120, 0));
        }

        ParallelTransition loadIn = new ParallelTransition();
        if (live) {
            loadIn.getChildren().add(fadeIn(loadBlock, 340, 550));
            loadIn.getChildren().add(slideToY(loadBlock, 360, 0, 550));
        } else {
            loadIn.getChildren().add(fadeIn(loadBlock, 120, 0));
        }

        ParallelTransition entrance = new ParallelTransition(rootIn, brandIn, loadIn);

        if (live) {
            Timeline logoPulse = loop(new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(logoGlow.opacityProperty(), 0.45, Motion.EASE)),
                    new KeyFrame(Duration.millis(1300), new KeyValue(logoGlow.opacityProperty(), 0.95, Motion.EASE))));
            logoPulse.setAutoReverse(true);
            logoPulse.play();
            loops.add(logoPulse);

            // One timeline drives the segmented bar, percentage and status line together.
            Timeline bar = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(progress, 0)),
                    new KeyFrame(Duration.millis(1700), new KeyValue(progress, 0.55, Motion.EASE)),
                    new KeyFrame(Duration.millis(3600), new KeyValue(progress, 1, Motion.EASE)));
            bar.setDelay(Duration.millis(600));
            bar.play();
            loops.add(bar);

            Timeline tips = loop(new Timeline(new KeyFrame(Duration.millis(2600), e -> nextTip())));
            tips.setDelay(Duration.millis(1800));
            tips.play();
            loops.add(tips);
        } else {
            setFinalState();
        }

        // Hold long enough that entrance + hold + exit totals at least 5s on screen, in both modes.
        PauseTransition hold = new PauseTransition(Duration.millis(live ? 3100 : 4700));

        FadeTransition exit = new FadeTransition(Duration.millis(live ? 420 : 140), this);
        exit.setFromValue(1);
        exit.setToValue(0);
        exit.setInterpolator(Motion.EASE);
        exit.setOnFinished(e -> {
            AppLogger.get().info("Splash", "exit animation finished w=" + getWidth() + " h=" + getHeight());
            for (Animation a : loops) a.stop();
            setVisible(false);
            if (onDone != null) onDone.run();
        });

        new SequentialTransition(entrance, hold, exit).play();
    }

    private static FadeTransition fadeIn(javafx.scene.Node node, double millis, double delayMs) {
        FadeTransition f = new FadeTransition(Duration.millis(millis), node);
        f.setFromValue(0);
        f.setToValue(1);
        f.setDelay(Duration.millis(delayMs));
        return f;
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
