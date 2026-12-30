package com.astrolauncher.util;

import com.astrolauncher.ui.NavPage;
import javafx.scene.shape.SVGPath;

/**
 * Small, consistent line-icon set (24x24 grid, stroke-based) for the sidebar
 * nav and a couple of chrome spots (search field). Replaces the old mix of
 * unicode glyphs (\u2318 for Versions, \u263A for Accounts, \u2699 reused for
 * both Mods and Settings) with one deliberate, on-brand family: the same
 * stroke weight and corner language everywhere, and a couple of shapes —
 * the four-square "blocks" glyph for Mods in particular — chosen to nod at
 * Minecraft itself rather than being generic dashboard icons.
 *
 * Fill/stroke color is left to CSS ({@code .nav-icon} and its
 * {@code :selected}/hover descendant selectors in dark-theme.css) so the
 * same path recolors with the button state instead of being baked in here.
 */
public final class IconRegistry {

    private IconRegistry() {}

    public static SVGPath icon(NavPage page) {
        SVGPath svg = build(pathFor(page));
        if (page == NavPage.PLAY) {
            // The play triangle reads more clearly solid than as a thin outline at
            // sidebar size — every other glyph in the set stays a stroked line icon.
            svg.getStyleClass().add("nav-icon-fill");
        }
        return svg;
    }

    /** Door-with-arrow "log out" glyph for the sidebar. */
    public static SVGPath logout() {
        return build("M9 21 H5 A2 2 0 0 1 3 19 V5 A2 2 0 0 1 5 3 H9 M16 17 L21 12 L16 7 M21 12 H9");
    }

    /** Left-pointing chevron (the sidebar collapse button rotates it in compact mode). */
    public static SVGPath chevronLeft() {
        return build("M14.5 5 L7.5 12 L14.5 19");
    }

    /** Down-arrow into a tray: the update bar's badge while an update downloads. */
    public static SVGPath download() {
        return build("M12 3 V13 M7.5 9.5 L12 14 L16.5 9.5 M4 17 V19 A2 2 0 0 0 6 21 H18 A2 2 0 0 0 20 19 V17");
    }

    /** Circular arrow: "restart to finish updating" in the update bar. */
    public static SVGPath restart() {
        return build("M19.5 12 A7.5 7.5 0 1 1 12 4.5 M19.5 3.5 V9 H14");
    }

    /** Small magnifying-glass glyph used inside the top-bar search field. */
    public static SVGPath search() {
        return build("M11 4 A7 7 0 1 0 11.01 4 Z M16.2 16.2 L21 21");
    }

    /** Outlined star (rank summary, activity feed). */
    public static SVGPath star() {
        return build("M12 3.2 L14.7 8.8 L20.9 9.7 L16.4 14.1 L17.5 20.3 L12 17.3 L6.5 20.3 L7.6 14.1 L3.1 9.7 L9.3 8.8 Z");
    }

    /** Crown with a base line (rank summary, leaderboard titles). */
    public static SVGPath crown() {
        return build("M3.5 18.5 L5 8.5 L9.2 12.5 L12 5.5 L14.8 12.5 L19 8.5 L20.5 18.5 Z M4.5 21 H19.5");
    }

    /** Clock face with hands (playtime, last played). */
    public static SVGPath clock() {
        return build("M12 4.2 A7.8 7.8 0 1 1 11.99 4.2 Z M12 7.6 V12 L15.2 13.8");
    }

    /** Circular arrow (refresh the store). */
    public static SVGPath refresh() {
        return build("M19.2 13.5 A7.2 7.2 0 1 1 18.4 8.6 M18.4 4.8 V8.6 H22.2");
    }

    /** Isometric box (installed mods, version pill). */
    public static SVGPath cube() {
        return build("M12 3 L20 7.5 V16.5 L12 21 L4 16.5 V7.5 Z M4 7.5 L12 12 L20 7.5 M12 12 V21");
    }

    /** Rocket (Astro Labs card). */
    public static SVGPath rocket() {
        return build("M12 3 C14.8 5.8 16.2 9.2 16.2 12.8 L12 20.5 L7.8 12.8 C7.8 9.2 9.2 5.8 12 3 Z"
                + " M12 8.6 A1.7 1.7 0 1 0 12.01 8.6 Z M7.9 12.8 L5 15.8 L8.3 15.6 M16.1 12.8 L19 15.8 L15.7 15.6");
    }

    /** Lightning bolt (recent activity). */
    public static SVGPath bolt() {
        return build("M13 2.5 L4.8 13.2 H11 L9.8 21.5 L18.8 10.2 H12.4 Z");
    }

    /** Trophy cup (current rank, rank progress). */
    public static SVGPath trophy() {
        return build("M7.5 4 H16.5 V10.5 A4.5 4.5 0 0 1 7.5 10.5 Z M7.5 6.5 H4.2 C4.2 9.4 5.8 11 8.2 11.3"
                + " M16.5 6.5 H19.8 C19.8 9.4 18.2 11 15.8 11.3 M12 15 V18.5 M8.8 21 H15.2 M10.2 18.5 H13.8 V21 H10.2 Z");
    }

    /** Ascending bars (stats header, leaderboard shortcuts). */
    public static SVGPath chartBars() {
        return build("M4 20 V15 M10 20 V11 M16 20 V6 M2 20 H22");
    }

    /** Tick (installed activity). */
    public static SVGPath check() {
        return build("M4.5 12.8 L9.3 17.6 L19.5 6.8");
    }

    /** Down chevron (version pill, Play dropdown). */
    public static SVGPath chevronDown() {
        return build("M5 9 L12 16 L19 9");
    }

    /** Flowing cape silhouette (Store category tile). */
    public static SVGPath capeGlyph() {
        return build("M8 3.5 H16 L17.6 20.5 C14.8 18.9 9.2 18.9 6.4 20.5 Z M8.4 8.6 C10.2 10 13.8 10 15.6 8.6");
    }

    /** Gift box with bow (Store category tile, free-cosmetics banner). */
    public static SVGPath gift() {
        return build("M4 11.5 H20 V20.5 H4 Z M3.5 8 H20.5 V11.5 H3.5 Z M12 8 V20.5"
                + " M12 8 C12 5.2 9.8 4.2 8.6 5.2 C7.6 6.1 8.4 8 12 8 M12 8 C12 5.2 14.2 4.2 15.4 5.2 C16.4 6.1 15.6 8 12 8");
    }

    /** Picture frame with sun and mountains (Store category tile). */
    public static SVGPath imageGlyph() {
        return build("M4 5 H20 V19 H4 Z M8.6 9.8 A1.5 1.5 0 1 0 8.61 9.8 Z M5 17 L9.8 12.4 L13 15.6 L15.8 13 L19 16.2");
    }

    /** Right arrow (store tile action button). */
    public static SVGPath arrowRight() {
        return build("M4 12 H19 M13.8 6.2 L19.4 12 L13.8 17.8");
    }

    private static SVGPath build(String path) {
        SVGPath svg = new SVGPath();
        svg.setContent(path);
        svg.getStyleClass().add("nav-icon");
        return svg;
    }

    private static String pathFor(NavPage page) {
        switch (page) {
            case HOME:
                // Roof + walls + a doorway notch open at the bottom.
                return "M4 12 L12 5 L20 12 M6.5 10.3 V19 H17.5 V10.3 M10 19 V14 H14 V19";
            case PLAY:
                return "M8 5 L19 12 L8 19 Z";
            case INSTANCES:
                // Stacked layers: separate setups piled up, each its own sheet.
                return "M12 3 L21 8 L12 13 L3 8 Z M3 12.5 L12 17.5 L21 12.5 M3 16.8 L12 21.8 L21 16.8";
            case ATLAS:
                // Folded map: three panels with a centre crease line either side.
                return "M9 4 L3 6 V20 L9 18 L15 20 L21 18 V4 L15 6 Z M9 4 V18 M15 6 V20";
            case MODS:
                // Four blocks in a 2x2 grid — a nod at Minecraft's own building block,
                // and visually distinct from the Settings glyph below (previously both
                // reused the same gear).
                return "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z";
            case SERVERS:
                return "M4 5 H20 V8 H4 Z M4 11 H20 V14 H4 Z M4 17 H20 V20 H4 Z";
            case STORE:
                // Shopping bag: body + handle.
                return "M5.5 8 H18.5 L19.5 20 H4.5 Z M9 8 V6.5 A3 3 0 0 1 15 6.5 V8";
            case RANKS:
                // Hexagonal emblem with a diamond inside: the rank badge silhouette.
                return "M12 3 L19.5 7.5 V16.5 L12 21 L4.5 16.5 V7.5 Z M12 8 L15.2 12 L12 16 L8.8 12 Z";
            case STATS:
                // Bar chart: rising bars over a baseline.
                return "M3.5 20.5 H20.5 M6.5 20.5 V13 M11 20.5 V6.5 M15.5 20.5 V10 M20 20.5 V4";
            case LABS:
                // Four-point sparkle for the special-features page.
                return "M12 3 L14.2 9.8 L21 12 L14.2 14.2 L12 21 L9.8 14.2 L3 12 L9.8 9.8 Z";
            case ADMIN:
                // Shield with a check: the admin dashboard.
                return "M12 3 L19 5.5 V11 C19 16.5 16 19.6 12 21 C8 19.6 5 16.5 5 11 V5.5 Z M9 11.5 L11.2 13.7 L15.2 9.3";
            case ACCOUNTS:
                // A person: round head over rounded shoulders. The head is two half-circle arcs (a zero-length
                // arc is unreliable across renderers) and the shoulders are an open curve with round caps.
                return "M12 4.6 A3.6 3.6 0 1 1 12 11.8 A3.6 3.6 0 1 1 12 4.6 Z "
                        + "M4.8 20 C4.8 15.9 7.9 13.9 12 13.9 C16.1 13.9 19.2 15.9 19.2 20";
            case SETTINGS:
                // A cog: eight evenly spaced teeth around a round hub. (Mods keeps the block grid above.)
                return "M 10.36 4.89 L 10.58 2.51 L 13.42 2.51 L 13.64 4.89 A 7.3 7.3 0 0 1 15.87 5.81 L 17.71 4.28 L 19.72 6.29 L 18.19 8.13 A 7.3 7.3 0 0 1 19.11 10.36 L 21.49 10.58 L 21.49 13.42 L 19.11 13.64 A 7.3 7.3 0 0 1 18.19 15.87 L 19.72 17.71 L 17.71 19.72 L 15.87 18.19 A 7.3 7.3 0 0 1 13.64 19.11 L 13.42 21.49 L 10.58 21.49 L 10.36 19.11 A 7.3 7.3 0 0 1 8.13 18.19 L 6.29 19.72 L 4.28 17.71 L 5.81 15.87 A 7.3 7.3 0 0 1 4.89 13.64 L 2.51 13.42 L 2.51 10.58 L 4.89 10.36 A 7.3 7.3 0 0 1 5.81 8.13 L 4.28 6.29 L 6.29 4.28 L 8.13 5.81 A 7.3 7.3 0 0 1 10.36 4.89 Z M 15.2 12 A 3.2 3.2 0 1 1 8.8 12 A 3.2 3.2 0 1 1 15.2 12 Z";
            case ABOUT:
                return "M12 21 A9 9 0 1 1 12.01 21 Z M12 11 V16.2 M12 7.6 L12 7.61";
            default:
                return "M4 4 H20 V20 H4 Z";
        }
    }
}
