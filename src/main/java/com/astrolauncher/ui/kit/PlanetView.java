package com.astrolauncher.ui.kit;

import com.astrolauncher.ui.Motion;
import javafx.animation.AnimationTimer;
import javafx.scene.Group;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;

/**
 * A little 3D planet built from glowing surface points (a Fibonacci sphere, rotated about a
 * tilted axis). It <em>assembles itself</em> when it appears: every point starts scattered
 * further out and smaller, then flies into place in a sweep around the sphere over ~2 seconds,
 * after which the planet keeps slowly turning with a tilted orbit ring and two tiny moons.
 *
 * <p>Pure JavaFX nodes painted in Java (no image assets, no 3D pipeline), so it stays cheap:
 * ~230 dots updated on a throttled timer, and the timer only runs while the planet is in a
 * scene with animations on. With animations off (Low-End Mode) it renders once, fully assembled
 * and still. Decorative only — mouse-transparent and layout-fixed at the size it was built with.
 */
public final class PlanetView extends StackPane {

    private static final int POINTS = 230;
    private static final double GOLDEN_ANGLE = 2.399963229728653; // radians, Fibonacci spiral
    private static final double TILT_Y = -0.30;                    // axis tilt, radians about X
    private static final double TILT_Z = Math.toRadians(-16);     // orbit ring tilt
    private static final double SPIN = 0.22;                       // radians per second

    private final double size;
    private final double center;
    private final double radius;
    private final double orbitRx;
    private final double orbitRy;

    // Unit-sphere coordinates per point, plus each point's colour, size factor and build delay.
    private final double[] px = new double[POINTS];
    private final double[] py = new double[POINTS];
    private final double[] pz = new double[POINTS];
    private final double[] dotScale = new double[POINTS];
    private final double[] delay = new double[POINTS];
    private final Circle[] dots = new Circle[POINTS];

    private final Pane pointsPane = new Pane();
    private final Ellipse orbitBack;
    private final Arc orbitFront;
    private final Group[] moons = new Group[2];
    private final double[] moonRx = new double[2];
    private final double[] moonRy = new double[2];
    private final double[] moonSpeed = {0.85, -0.55};
    private final double[] moonPhase = {0.6, 3.4};

    private final AnimationTimer timer;
    private boolean running;
    private long startNanos;
    private long lastFrame;

    public PlanetView(double size) {
        this.size = size;
        this.center = size / 2.0;
        this.radius = size * 0.27;
        this.orbitRx = radius * 1.72;
        this.orbitRy = radius * 0.50;

        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        setMouseTransparent(true);
        setPickOnBounds(false);

        // Atmosphere glow.
        Circle glow = new Circle(radius * 2.05);
        glow.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#8b5cf6", 0.30)),
                new Stop(0.55, Color.web("#8b5cf6", 0.10)),
                new Stop(1, Color.web("#8b5cf6", 0))));
        glow.setMouseTransparent(true);
        getChildren().add(glow);

        // Orbit ring, behind the planet.
        orbitBack = new Ellipse(center, center, orbitRx, orbitRy);
        orbitBack.setFill(Color.TRANSPARENT);
        orbitBack.setStroke(Color.web("#a78bfa", 0.40));
        orbitBack.setStrokeWidth(1.2);
        orbitBack.setRotate(Math.toDegrees(TILT_Z));
        orbitBack.setMouseTransparent(true);
        Pane backPane = fixedPane();
        backPane.getChildren().add(orbitBack);
        getChildren().add(backPane);

        // Planet body: a dark sphere with a soft light side, so the surface points read as light on it.
        Circle body = new Circle(radius);
        body.setFill(new RadialGradient(0.5, 0.5, 0.38, 0.34, 0.62, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3b2568")),
                new Stop(0.55, Color.web("#201238")),
                new Stop(1, Color.web("#120a28"))));
        body.setStroke(Color.web("#a78bfa", 0.35));
        body.setStrokeWidth(1);
        body.setMouseTransparent(true);
        getChildren().add(body);

        // Surface points.
        buildPoints();
        pointsPane.setMinSize(size, size);
        pointsPane.setPrefSize(size, size);
        pointsPane.setMaxSize(size, size);
        pointsPane.setMouseTransparent(true);
        pointsPane.getChildren().addAll(dots);
        getChildren().add(pointsPane);

        // Orbit ring front half + moons, above the planet.
        orbitFront = new Arc(center, center, orbitRx, orbitRy, 6, 168);
        orbitFront.setType(ArcType.OPEN);
        orbitFront.setFill(Color.TRANSPARENT);
        orbitFront.setStroke(Color.web("#c4b5fd", 0.70));
        orbitFront.setStrokeWidth(1.5);
        orbitFront.setRotate(Math.toDegrees(TILT_Z));
        orbitFront.setMouseTransparent(true);
        Pane frontPane = fixedPane();
        frontPane.getChildren().add(orbitFront);
        double[] moonScale = {1.0, 0.62};
        for (int m = 0; m < moons.length; m++) {
            moonRx[m] = orbitRx * (m == 0 ? 1.0 : 1.28);
            moonRy[m] = orbitRy * (m == 0 ? 1.0 : 1.24);
            Group g = new Group();
            Circle halo = new Circle(6.5 * moonScale[m], Color.web("#c4b5fd", 0.25));
            Circle core = new Circle(2.6 * moonScale[m], Color.web("#e9e2ff"));
            g.getChildren().addAll(halo, core);
            g.setMouseTransparent(true);
            moons[m] = g;
            frontPane.getChildren().add(g);
        }
        getChildren().add(frontPane);

        this.timer = new AnimationTimer() {
            @Override public void handle(long now) {
                if (!running || getScene() == null || !isVisible()) { lastFrame = now; return; }
                if (now - lastFrame < 16_000_000L) return; // ~60 fps is plenty for a slow spin
                double dt = lastFrame == 0 ? 0 : (now - lastFrame) / 1_000_000_000.0;
                lastFrame = now;
                render((now - startNanos) / 1_000_000_000.0, dt, true);
            }
        };
        sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                startNanos = System.nanoTime();
                lastFrame = 0;
                if (Motion.enabled()) { timer.start(); running = true; }
                else render(99, 0, false);
            } else {
                timer.stop();
                running = false;
            }
        });
        render(99, 0, false); // a finished planet until the scene (and its build animation) arrives
    }

    /** Stops the animation loop (the scene listener also stops it when removed from the window). */
    public void stop() {
        timer.stop();
        running = false;
    }

    private Pane fixedPane() {
        Pane p = new Pane();
        p.setMinSize(size, size);
        p.setPrefSize(size, size);
        p.setMaxSize(size, size);
        p.setMouseTransparent(true);
        return p;
    }

    private void buildPoints() {
        double unit = size / 300.0; // dot sizes were tuned around a 300px planet
        for (int i = 0; i < POINTS; i++) {
            double y = 1 - (i + 0.5) / POINTS * 2;
            double ring = Math.sqrt(Math.max(0, 1 - y * y));
            double theta = i * GOLDEN_ANGLE;
            px[i] = Math.cos(theta) * ring;
            py[i] = y;
            pz[i] = Math.sin(theta) * ring;

            // "Continents": a cheap directional wave picks mint land vs violet ocean; poles go icy.
            double n = Math.sin(px[i] * 4.1 + 1.7) * Math.cos(y * 3.3) + Math.sin(pz[i] * 5.2 + y * 2.0) * 0.6;
            Color c;
            if (Math.abs(y) > 0.80) c = Color.web("#e6dcff");
            else if (n > 0.45) c = Color.web("#5eead4");
            else if (n > 0.05) c = Color.web("#b79cff");
            else c = Color.web("#7c4dff");
            Circle dot = new Circle(1.6 * unit, c);
            dot.setMouseTransparent(true);
            dots[i] = dot;

            double sparkle = 0.75 + 0.45 * Math.abs(Math.sin(i * 12.9898) * 43758.5453 % 1);
            dotScale[i] = sparkle * (i % 9 == 0 ? 1.6 : 1.0); // a few brighter "city" lights
            delay[i] = (i / (double) POINTS) * 1.5 + Math.abs(Math.sin(i * 78.233) * 12543.21 % 1) * 0.25;
        }
    }

    private void render(double elapsed, double dt, boolean animate) {
        double angle = 0.7 + (animate ? elapsed * SPIN : 0);
        double cosA = Math.cos(angle), sinA = Math.sin(angle);
        double cosT = Math.cos(TILT_Y), sinT = Math.sin(TILT_Y);
        double unit = size / 300.0;

        for (int i = 0; i < POINTS; i++) {
            double x = px[i] * cosA + pz[i] * sinA;
            double z = -px[i] * sinA + pz[i] * cosA;
            double y2 = py[i] * cosT - z * sinT;
            double z2 = py[i] * sinT + z * cosT;

            double local = clamp((elapsed - delay[i]) / 0.55, 0, 1);
            double eased = 1 - Math.pow(1 - local, 3);            // fly-in ease-out
            double dist = 1.55 - 0.55 * eased;                    // from scattered-out to surface
            double depth = clamp((z2 + 0.35) / 1.35, 0, 1);       // far side fades away
            Circle dot = dots[i];
            dot.setLayoutX(center + x * radius * dist);
            dot.setLayoutY(center + y2 * radius * dist);
            dot.setRadius(Math.max(0.01, 1.6 * unit * dotScale[i] * (0.55 + 0.55 * depth) * eased));
            dot.setOpacity(0.95 * depth * eased);
        }

        double ringIn = clamp((elapsed - 1.1) / 0.8, 0, 1);
        orbitBack.setOpacity(ringIn * 0.9);
        orbitFront.setOpacity(ringIn);

        for (int m = 0; m < moons.length; m++) {
            double s = moonPhase[m] + elapsed * 0.55 * moonSpeed[m];
            double ex = Math.cos(s) * moonRx[m], ey = Math.sin(s) * moonRy[m];
            double cosZ = Math.cos(TILT_Z), sinZ = Math.sin(TILT_Z);
            Group moon = moons[m];
            moon.setLayoutX(center + ex * cosZ - ey * sinZ);
            moon.setLayoutY(center + ex * sinZ + ey * cosZ);
            double front = clamp((Math.sin(s) + 0.12) / 0.30, 0, 1); // slips behind the planet
            double appear = clamp((elapsed - 1.6 - m * 0.4) / 0.7, 0, 1);
            moon.setOpacity(front * appear);
            double sc = 0.8 + 0.3 * Math.max(0, Math.sin(s));
            moon.setScaleX(sc);
            moon.setScaleY(sc);
        }

        setTranslateY(animate ? Math.sin(elapsed * 0.85) * size * 0.018 : 0); // gentle hover bob
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
