package com.astrolauncher.model;

/**
 * Persisted launcher-wide settings. Plain mutable POJO serialized with Gson.
 */
public class LauncherSettings {

    // General
    public String closeBehavior = "EXIT"; // EXIT or KEEP_OPEN
    public boolean launchOnStartup = false;

    // Minecraft
    public String minecraftDirectory; // absolute path, set at first run
    public String defaultVersionId;
    public String defaultProfileId;
    /** Max game memory (-Xmx). The starting heap (-Xms) is derived automatically — see MemoryAdvisor. */
    public int maxRamMb = 2048;
    /** Memory the user had before Low-End Mode lowered it (0 = Low-End Mode hasn't changed it). */
    public int ramBeforeLowEndMb = 0;
    /** The value Low-End Mode set; the old value is only restored if memory is still at this value. */
    public int lowEndRamMb = 0;
    public String javaPath; // null = auto-detect best match

    // Downloads
    public String downloadDirectory; // defaults to minecraftDirectory
    public int concurrentDownloads = 4;
    public boolean useCache = true;
    /** If Mojang's servers can't be reached, fall back to the BMCLAPI mirror (see MirrorRouter). */
    public boolean useMirrorFallback = true;

    // Appearance
    public String theme = "DARK";
    public String homeTheme; // Home hero theme pack id (ui.HomeThemes); null = default pack
    public boolean animationsEnabled = true;
    public boolean compactMode = false;
    /** Keep the sidebar expanded (pushing the page) instead of a hover-to-open icon rail. */
    public boolean pinSidebar = false;
    /** One-shot: the Astro Violet look opens the labeled sidebar by default, including for existing profiles. */
    public boolean violetLookApplied = false;

    // Advanced
    public boolean lowEndMode = false;
    public String logLevel = "INFO";

    // Discord Rich Presence (on by default for everyone; the Discord application id and artwork
    // are developer config in com.astrolauncher.discord.DiscordPresenceConfig, never per-user)
    public boolean discordRichPresenceEnabled = true;
    /** Custom idle status line shown in Discord; empty = the built-in default. */
    public String discordStatusMessage = "";

    // Updates
    /** Whether to silently check GitHub Releases for a newer build shortly after startup. */
    public boolean checkForUpdatesOnStartup = true;
    /**
     * When a signed update is found, download just the changed files in the background by themselves.
     * At launch the launcher then restarts into the new version on its own; mid-session it shows
     * "Restart now" instead so a running game is never interrupted. Off = the player clicks "Update now".
     */
    public boolean autoInstallUpdates = true;

    // ── World backups ───────────────────────────────────────────────────────────
    /** Back up worlds automatically when a game launch starts and the interval below has passed. */
    public boolean autoBackupWorlds = true;
    public int backupIntervalHours = 24;
    /** How many backups to keep per world; older ones are deleted. */
    public int backupKeepCount = 3;
    /** Where backups are stored; null = a "backups" folder in the launcher's data folder. */
    public String backupDirectory;
    /** Automatic backups skip worlds bigger than this (you can still back them up by hand). 0 = no limit. */
    public int autoBackupMaxWorldMb = 4096;
    public long lastAutoBackupAt;
    /** Last release tag the launcher restarted itself to install automatically (guards against restart loops). */
    public String autoUpdateAttemptTag;
    /** Install/load the Astro cape mod when launching Fabric profiles (Store page toggle). */
    public boolean astroCapesEnabled = true;
    /** Loads the Astro client (HUD/visuals) as a JVM java-agent at launch — never installed as a mod. */
    public boolean astroClientEnabled = true;
    /** Tag name of a release the user dismissed with "Skip this version" — not re-nagged. */
    public String skippedUpdateVersion;
    // NOTE: msClientId is NOT stored here. It is stored encrypted in credentials.dat
    // via CredentialStore. Use CredentialStore.read(KEY_MS_CLIENT_ID) to access it.
    public String activeAccountId; // id of the Account currently selected for launching (the "Playing as" choice), null = none
    /** The saved Microsoft session "Microsoft" stands for in Playing as, when several are saved. */
    public String lastMicrosoftAccountId;
    /**
     * "<tierId>:<division>" of the highest rank standing the cinematic rank-up screen has already
     * been shown for. Checked whenever the Ranks page opens (and on a live promotion) so a promotion
     * earned while the launcher wasn't focused, or AP credited in a single large batch, still gets its
     * celebration the next time the player actually looks — see MainWindow#celebrateIfNew.
     */
    public String rankCelebratedKey;
    public String lastPlayedVersionId; // version last actually launched (Home "Continue Playing"), null = never
    public long lastPlayedAt;          // epoch ms of that launch, 0 = never
    public String dailyChallengeDate;       // yyyy-MM-dd the active Daily Seed Challenge belongs to
    public String dailyChallengeInstanceId; // instance created for it
    public long dailyChallengeBaselineSeconds; // its playtime when created (usually 0)
    public int dailyChallengeBaselineShots;    // screenshots in it when created
    public boolean dailyChallengeClaimed;
    public java.util.List<String> recentActivity = new java.util.ArrayList<>(); // "epoch|kind|title|sub", newest first
    public java.util.List<com.astrolauncher.model.ServerEntry> savedServers = new java.util.ArrayList<>();
    /** Server addresses (host:port, lowercase) starred on the Servers page. Shown first, in the Favorites tab. */
    public java.util.Set<String> favoriteServerAddresses = new java.util.LinkedHashSet<>();

    public LauncherSettings() {
        // Defaults resolved lazily by SettingsService on first load, since
        // static initializers here would run before PathResolver context matters.
    }
}
