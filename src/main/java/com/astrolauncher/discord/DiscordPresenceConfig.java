package com.astrolauncher.discord;

/**
 * Central developer configuration for Discord Rich Presence.
 *
 * <p>Every install shows the same presence — players never create their own
 * Discord application and never configure anything. To enable it for real:
 *
 * <ol>
 *   <li>Create an application at https://discord.com/developers/applications
 *       (name it e.g. "Astro Launcher").</li>
 *   <li>Paste its Application ID below.</li>
 *   <li>Under Rich Presence &rarr; Art Assets, upload two images named exactly
 *       {@link #LARGE_IMAGE_KEY} (big artwork — e.g.
 *       {@code src/main/resources/images/hero-background.jpg}) and
 *       {@link #SMALL_IMAGE_KEY} (a square Minecraft logo).</li>
 * </ol>
 *
 * <p>Until an application id is pasted in, the service stays disabled and just
 * logs one warning — the launcher itself is unaffected.
 */
public final class DiscordPresenceConfig {

    private DiscordPresenceConfig() {
    }

    /** Discord application (client) id. Empty = Rich Presence disabled. */
    public static final String APPLICATION_ID = "1587315272795160943";

    /** Activity name shown in Discord. */
    public static final String ACTIVITY_NAME = "Playing Minecraft";

    /** Details line. */
    public static final String DETAILS = "Playing Minecraft through AstroLauncher";

    /** State line while the launcher is open and no game is running. */
    public static final String IDLE_STATE = "In Astro Launcher";

    /** State line prefix while a launch is in progress (version id follows). */
    public static final String LAUNCHING_STATE_PREFIX = "Launching Minecraft ";

    /** State line prefix while the game runs (version id follows). */
    public static final String PLAYING_STATE_PREFIX = "Minecraft ";

    /** Large artwork asset key (uploaded in the Discord developer portal). */
    public static final String LARGE_IMAGE_KEY = "astro_large";

    /** Hover text for the large artwork. */
    public static final String LARGE_IMAGE_TEXT = "Astro Launcher";

    /** Small artwork asset key (uploaded in the Discord developer portal). */
    public static final String SMALL_IMAGE_KEY = "minecraft_logo";

    /** Hover text for the small artwork. */
    public static final String SMALL_IMAGE_TEXT = "Minecraft";

    /**
     * Community Discord server invite (https://discord.gg/...). Blank hides the community card
     * in About; paste the invite once the server exists and it appears for every player.
     */
    public static final String COMMUNITY_DISCORD_URL = "https://discord.com/invite/7BgEPqHyhN";

    /** YouTube channel. Blank hides its button on the About community card. */
    public static final String YOUTUBE_CHANNEL_URL = "https://www.youtube.com/@AstroLabs-team";

    /** Profile button. Leave {@link #BUTTON_URL} blank to hide it. */
    public static final String BUTTON_LABEL = "Download AstroLauncher";
    public static final String BUTTON_URL = "https://github.com/fynvorindustries-a11y/AstroLauncher/releases";

    /** True once a real (numeric) application id has been pasted in. */
    public static boolean isConfigured() {
        return APPLICATION_ID != null && APPLICATION_ID.matches("\\d{5,}");
    }
}
