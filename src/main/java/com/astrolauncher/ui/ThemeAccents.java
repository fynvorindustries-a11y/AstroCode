package com.astrolauncher.ui;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.util.PathResolver;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.paint.Color;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Makes the selected Home theme colour the whole app, not just the hero.
 *
 * <p>The design system routes nearly every colour through looked-up tokens
 * ({@code -av-accent}, {@code -av-bg-2} for card surfaces, ...), so a small
 * generated stylesheet that redefines those tokens — loaded last — recolours
 * primary buttons, active nav, selections and every card surface at once.
 * Card surfaces become a clean dark tint of the pack's accent (the same tint
 * everywhere, no artwork), which is what makes the themes feel like one look.
 *
 * <p>The sheet is written to {@code <dataDir>/cache/theme-accent.css} and
 * re-added on every apply (the previous copy is removed first), so switching
 * packs in Settings recolours the window live.
 */
public final class ThemeAccents {

    private ThemeAccents() {}

    private static final String FILE = "theme-accent.css";

    /** Applies {@code pack}'s colours to {@code scene} (no-op without a scene/pack). */
    public static void apply(Scene scene, HomeThemes.Pack pack) {
        if (scene != null) applyTo(scene.getStylesheets(), pack);
    }

    /** Applies {@code pack}'s colours to any stylesheet list (scene or dialog pane). */
    public static void applyTo(ObservableList<String> sheets, HomeThemes.Pack pack) {
        if (sheets == null || pack == null) return;
        try {
            Path dir = PathResolver.launcherDataDir().resolve("cache");
            Files.createDirectories(dir);
            Path f = dir.resolve(FILE);
            Files.writeString(f, cssFor(pack));
            String url = f.toUri().toURL().toExternalForm();
            sheets.removeIf(u -> u != null && u.endsWith(FILE));
            sheets.add(url);
        } catch (Exception e) {
            AppLogger.get().warn("ThemeAccents", "could not apply theme colours: " + e.getMessage());
        }
    }

    /** The override sheet for one pack: token redefinitions + the hardcoded-gradient spots. */
    static String cssFor(HomeThemes.Pack p) {
        Color a = Color.web(p.accent());
        Color b = Color.web(p.accent2());
        Color press = a.darker().darker();
        Color hi = light(a, 0.35);
        Color bg2 = mix(Color.web("#14101d"), a, 0.10);   // card surfaces (clean tint)
        Color bg3 = mix(Color.web("#1a1526"), a, 0.17);   // raised / hovered cards
        Color bg4 = mix(Color.web("#221b33"), a, 0.24);   // pressed / selected
        Color iconTint = light(a, 0.45);
        return String.join("\n",
                ".root {",
                "    -av-accent: " + hex(a) + ";",
                "    -av-accent-hot: " + hex(b) + ";",
                "    -av-accent-press: " + hex(press) + ";",
                "    -av-accent-soft: " + rgba(a, 0.18) + ";",
                "    -av-accent-glow: transparent;",
                "    -av-bg-2: " + hex(bg2) + ";",
                "    -av-bg-3: " + hex(bg3) + ";",
                "    -av-bg-4: " + hex(bg4) + ";",
                "    -mc-red: " + hex(a) + ";",
                "    -mc-red-hi: " + hex(hi) + ";",
                "    -mc-red-press: " + hex(press) + ";",
                "    -mc-red-hov: " + hex(b) + ";",
                "}",
                ".home-quick .av-card { -fx-background-color: " + hex(bg2) + "; }",
                ".home-quick-iconbg { -fx-background-color: linear-gradient(to bottom right, "
                        + rgba(a, 0.30) + ", " + rgba(a, 0.05) + " 55%, " + rgba(b, 0.14) + "); }",
                ".home-quick-bigicon .nav-icon { -fx-fill: " + rgba(iconTint, 0.60) + "; }",
                ".home-quick-bigicon { -fx-effect: dropshadow(gaussian, " + rgba(a, 0.50) + ", 22, 0.4, 0, 4); }",
                ".home-quick-btn { -fx-background-color: linear-gradient(to right, " + hex(a) + ", " + hex(b) + "); }",
                ".home-launch { -fx-background-color: linear-gradient(to right, " + hex(a) + ", " + hex(b)
                        + "); -fx-effect: dropshadow(gaussian, " + rgba(a, 0.45) + ", 20, 0.35, 0, 6); }",
                ".home-launch:hover, .home-launch:pressed, .home-launch:focused { -fx-background-color: linear-gradient(to right, "
                        + hex(a) + ", " + hex(b)
                        + "); -fx-effect: dropshadow(gaussian, " + rgba(a, 0.45) + ", 20, 0.35, 0, 6); }",
                ".home-launch-ring { -fx-background-color: linear-gradient(to right, " + hex(b) + ", " + hex(a) + "); }",
                ".home-launch-glow { -fx-background-color: " + rgba(a, 0.55)
                        + "; -fx-effect: dropshadow(gaussian, " + rgba(b, 0.85) + ", 26, 0.25, 0, 0); }");
    }

    private static Color mix(Color base, Color over, double t) {
        return new Color(
                base.getRed() + (over.getRed() - base.getRed()) * t,
                base.getGreen() + (over.getGreen() - base.getGreen()) * t,
                base.getBlue() + (over.getBlue() - base.getBlue()) * t, 1.0);
    }

    private static Color light(Color c, double t) {
        return mix(c, Color.WHITE, t);
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x",
                (int) Math.round(c.getRed() * 255),
                (int) Math.round(c.getGreen() * 255),
                (int) Math.round(c.getBlue() * 255));
    }

    private static String rgba(Color c, double alpha) {
        return "rgba(" + (int) Math.round(c.getRed() * 255) + ","
                + (int) Math.round(c.getGreen() * 255) + ","
                + (int) Math.round(c.getBlue() * 255) + "," + alpha + ")";
    }
}
