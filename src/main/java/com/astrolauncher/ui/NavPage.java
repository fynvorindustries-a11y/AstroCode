package com.astrolauncher.ui;

import java.util.List;

public enum NavPage {
    HOME("Home"),
    PLAY("Play"),
    MODS("Mods"),
    SERVERS("Servers"),
    STORE("Store"),
    RANKS("Ranks"),
    LABS("Astro Labs"),
    ACCOUNTS("Accounts"),
    SETTINGS("Settings"),
    ABOUT("About");

    private final String label;

    NavPage(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Sidebar, top: getting into the game. */
    public static List<NavPage> primary() {
        return List.of(HOME, PLAY, MODS, SERVERS);
    }

    /** Sidebar, middle: everything Astro adds on top. */
    public static List<NavPage> extras() {
        return List.of(STORE, RANKS, LABS);
    }

    /** Sidebar, bottom. Accounts has no row of its own: the account button under these opens it. */
    public static List<NavPage> utility() {
        return List.of(ABOUT, SETTINGS);
    }
}
