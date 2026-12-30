package com.astrolauncher.model;

/**
 * A launcher instance: one isolated game setup with its own folder (mods, saves, configs,
 * resource packs), version, and launch settings — the Prism/MultiMC-style unit players expect.
 * Persisted as JSON by {@code InstanceRepository}; the on-disk folder lives under
 * {@code <minecraft>/instances/<slug>} unless the instance was imported from an existing folder.
 * Plain mutable POJO serialized with Gson, like {@link LaunchProfile}.
 */
import java.util.ArrayList;
import java.util.List;

public class LauncherInstance {

    public String id;
    public String name;
    public String versionId;            // Mojang version id, or an installed loader version id
    public String gameDirectory;        // absolute path to this instance's own game folder

    // Per-instance launch overrides (null/blank = fall back to global settings)
    public Integer ramMbOverride;
    public String jvmArgsExtra = "";
    public int windowWidth = 1280;
    public int windowHeight = 720;
    public boolean fullscreen = false;
    public String serverAddressAutoJoin; // null = don't auto-join
    public String accountId;             // null = use the active account

    public long createdAtMs;
    public long lastPlayedAtMs;
    public long playtimeSeconds;
    /** True when discovered from an existing modpack folder rather than created fresh. */
    public boolean imported;
    /** Free-form player notes shown in the details panel (null/blank = none). */
    public String notes;
    /** Absolute path to the custom icon image copied into the instance folder (null = automatic tile). */
    public String iconPath;
    /** Player tags for organising/finding instances (null/empty = untagged). */
    public List<String> tags;
    /** Pinned instances float to the top of the manager with a star. */
    public boolean pinned;
    /** Party Sync: shared party id (null = not in a party). Friends importing a newer
     *  party code update this instance's settings in place instead of duplicating it. */
    public String partyId;
    /** Party Sync: version of the party setup this instance is on. */
    public int partyVersion;

    public LauncherInstance() {
    }

    public LauncherInstance(String id, String name, String versionId, String gameDirectory) {
        this.id = id;
        this.name = name;
        this.versionId = versionId;
        this.gameDirectory = gameDirectory;
    }
}
