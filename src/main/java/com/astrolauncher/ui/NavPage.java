package com.astrolauncher.ui;

import java.util.List;

public enum NavPage {
    HOME("Home"),
    PLAY("Play"),
    INSTANCES("Instances"),
    ATLAS("World Atlas"),
    MODS("Mods"),
    SERVERS("Servers"),
    STORE("Store"),
    RANKS("Ranks"),
    STATS("Stats"),
    LABS("Astro Labs"),
    ADMIN("Admin"),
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

    /** A labelled sidebar group: a small caption over its pages. */
    public record Group(String title, List<NavPage> pages) {}

    /**
     * The sidebar, top to bottom. Accounts has no row of its own: the account button in the
     * sidebar footer opens it. The last group stays pinned above the footer; the rest scroll
     * with the spring between them.
     */
    public static List<Group> groups() {
        return List.of(
                new Group("Launcher", List.of(HOME, PLAY)),
                new Group("Library", List.of(INSTANCES, ATLAS, MODS, SERVERS, STORE)),
                new Group("Progress", List.of(RANKS, STATS)),
                new Group("Discover", List.of(LABS)),
                new Group("Preferences", List.of(SETTINGS, ABOUT)));
    }
}
