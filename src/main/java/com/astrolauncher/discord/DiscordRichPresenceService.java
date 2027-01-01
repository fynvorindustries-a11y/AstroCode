package com.astrolauncher.discord;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Owns the single Discord Rich Presence connection for the whole launcher.
 *
 * <p>One background thread connects (and reconnects with backoff when Discord
 * starts later or the pipe breaks), performs the IPC handshake, and pushes
 * activity updates. Every public method is observational only: failures are
 * logged and swallowed so Rich Presence can never break launching Minecraft
 * or closing the launcher. If Discord is not running, the service simply
 * keeps retrying quietly in the background.
 */
public final class DiscordRichPresenceService {

    private static final String TAG = "DiscordRPC";
    private static final int OP_HANDSHAKE = 0;
    private static final int OP_FRAME = 1;
    private static final long RECONNECT_DELAY_MS = 5_000;

    private enum PresenceState { IDLE, LAUNCHING, PLAYING }

    private static final DiscordRichPresenceService INSTANCE = new DiscordRichPresenceService();

    public static DiscordRichPresenceService get() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private LauncherSettings settings;
    private Thread thread;
    private DiscordIpcTransport transport;
    private boolean ready;
    private boolean stopped = true;
    private boolean warnedDisconnected;

    private PresenceState state = PresenceState.IDLE;
    private String version;
    private long startedEpochSec;

    private DiscordRichPresenceService() {
    }

    /** Wires the launcher settings and starts the connection thread (when enabled + configured). */
    public void init(LauncherSettings settings) {
        synchronized (lock) {
            this.settings = settings;
        }
        if (!DiscordPresenceConfig.isConfigured()) {
            AppLogger.get().warn(TAG, "Discord Rich Presence disabled: no application id configured. "
                    + "Create an app in the Discord Developer Portal, upload the astro_large and "
                    + "minecraft_logo artwork, then paste the id into DiscordPresenceConfig.APPLICATION_ID.");
            return;
        }
        if (isEnabled()) {
            start();
        }
    }

    private boolean isEnabled() {
        synchronized (lock) {
            return settings == null || settings.discordRichPresenceEnabled;
        }
    }

    /** Turns Rich Presence on/off live (Settings toggle). Persisting is the caller's job. */
    public void setEnabled(boolean enabled) {
        synchronized (lock) {
            if (settings != null) {
                settings.discordRichPresenceEnabled = enabled;
            }
        }
        if (enabled) {
            if (DiscordPresenceConfig.isConfigured()) {
                start();
            }
        } else {
            shutdown();
        }
    }

    /** Starts the single connection thread. Safe to call repeatedly. */
    public void start() {
        synchronized (lock) {
            if (thread != null && thread.isAlive()) {
                return;
            }
            stopped = false;
            thread = new Thread(this::connectionLoop, "discord-rpc");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Clears the activity and closes the connection. The launcher calls this on exit. */
    public void shutdown() {
        DiscordIpcTransport toClose;
        Thread toJoin;
        synchronized (lock) {
            stopped = true;
            if (ready && transport != null) {
                // Fire-and-forget on the writer thread: a wedged pipe must never stall shutdown.
                DiscordIpcTransport t = transport;
                byte[] clear = clearActivityJson().toString().getBytes(StandardCharsets.UTF_8);
                try {
                    writer().execute(() -> {
                        try { t.writeFrame(OP_FRAME, clear); } catch (Throwable ignored) { }
                    });
                } catch (Throwable ignored) { }
            }
            toClose = transport;
            transport = null;
            ready = false;
            toJoin = thread;
            thread = null;
        }
        if (toClose != null) {
            try {
                toClose.close();
            } catch (Throwable ignored) {
            }
        }
        if (toJoin != null && toJoin != Thread.currentThread()) {
            toJoin.interrupt();
        }
    }

    // ------------------------------------------------------------------ game state

    /** The launch pipeline has started for this version. */
    public void gameLaunching(String versionId) {
        synchronized (lock) {
            state = PresenceState.LAUNCHING;
            version = normalize(versionId);
            startedEpochSec = 0;
        }
        pushActivity();
    }

    /** The game process is running; elapsed time counts from here. */
    public void onGameLaunched(Process process, String versionId) {
        if (process == null) {
            return;
        }
        synchronized (lock) {
            state = PresenceState.PLAYING;
            version = normalize(versionId);
            startedEpochSec = System.currentTimeMillis() / 1000;
        }
        pushActivity();
        try {
            process.onExit().thenAccept(exited -> gameExited());
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Could not watch the game process for Discord presence: " + t);
        }
        if (!process.isAlive()) {
            gameExited();
        }
    }

    /** The game process ended (or a launch failed before the process started). */
    public void gameExited() {
        synchronized (lock) {
            if (state == PresenceState.IDLE) {
                return;
            }
            state = PresenceState.IDLE;
            version = null;
            startedEpochSec = 0;
        }
        pushActivity();
    }

    /** A launch failed before the game process started. */
    public void gameLaunchFailed() {
        gameExited();
    }

    // ------------------------------------------------------------------ connection loop

    private void connectionLoop() {
        while (true) {
            synchronized (lock) {
                if (stopped) {
                    return;
                }
            }
            DiscordIpcTransport t = null;
            try {
                t = DiscordIpcTransport.connect();
                synchronized (lock) {
                    transport = t;
                    ready = false;
                }
                JsonObject handshake = new JsonObject();
                handshake.addProperty("v", 1);
                handshake.addProperty("client_id", DiscordPresenceConfig.APPLICATION_ID);
                t.writeFrame(OP_HANDSHAKE, handshake.toString().getBytes(StandardCharsets.UTF_8));

                DiscordIpcTransport.Frame frame;
                while ((frame = t.readFrame()) != null) {
                    if (frame.opcode() == OP_FRAME) {
                        handleFrame(frame.payload());
                    }
                    synchronized (lock) {
                        if (stopped) {
                            break;
                        }
                    }
                }
                throw new IOException("Discord closed the RPC connection");
            } catch (Throwable e) {
                boolean wasWarned;
                synchronized (lock) {
                    wasWarned = warnedDisconnected;
                    warnedDisconnected = true;
                }
                if (!wasWarned) {
                    AppLogger.get().warn(TAG, "Discord Rich Presence not connected (Discord not running?): " + e.getMessage());
                }
            } finally {
                synchronized (lock) {
                    if (transport == t) {
                        transport = null;
                        ready = false;
                    }
                }
                if (t != null) {
                    try {
                        t.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            synchronized (lock) {
                if (stopped) {
                    return;
                }
            }
            try {
                Thread.sleep(RECONNECT_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void handleFrame(String payload) {
        try {
            JsonObject json = JsonParser.parseString(payload).getAsJsonObject();
            String evt = json.has("evt") && !json.get("evt").isJsonNull() ? json.get("evt").getAsString() : null;
            if ("READY".equals(evt)) {
                synchronized (lock) {
                    ready = true;
                    warnedDisconnected = false;
                }
                AppLogger.get().info(TAG, "Discord Rich Presence connected (assets: large="
                        + DiscordPresenceConfig.LARGE_IMAGE_KEY + ", small=" + DiscordPresenceConfig.SMALL_IMAGE_KEY + ")");
                pushActivity();
                return;
            }
            if (json.has("message") && !json.get("message").isJsonNull()) {
                AppLogger.get().warn(TAG, "Discord RPC message: " + json.get("message").getAsString());
            }
            if (json.has("data") && json.get("data").isJsonObject()) {
                JsonObject data = json.getAsJsonObject("data");
                if (data.has("message") && !data.get("message").isJsonNull()) {
                    AppLogger.get().warn(TAG, "Discord RPC error response: " + data.get("message").getAsString());
                }
            }
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Could not parse a Discord RPC frame: " + t.getMessage());
        }
    }

    // ------------------------------------------------------------------ activity payload

    private java.util.concurrent.ExecutorService writer;

    /** Single daemon thread that performs pipe writes, so no caller ever blocks on Discord. */
    private java.util.concurrent.ExecutorService writer() {
        synchronized (lock) {
            if (writer == null) {
                writer = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "discord-rpc-writer");
                    t.setDaemon(true);
                    return t;
                });
            }
            return writer;
        }
    }

    private void pushActivity() {
        DiscordIpcTransport t;
        boolean isReady;
        synchronized (lock) {
            t = transport;
            isReady = ready;
        }
        if (t == null || !isReady) {
            return; // sent as soon as READY arrives on the next/current connection
        }
        // Fire-and-forget on the writer thread: a pipe write can block indefinitely when
        // Discord is wedged or has stopped reading, and this runs on the caller's thread
        // (the Play button path) -- it must never stall the UI. Presence is best-effort.
        byte[] payload = activityJson().toString().getBytes(StandardCharsets.UTF_8);
        try {
            writer().execute(() -> {
                try {
                    t.writeFrame(OP_FRAME, payload);
                } catch (Throwable e) {
                    AppLogger.get().warn(TAG, "Could not update Discord presence: " + e.getMessage());
                }
            });
        } catch (Throwable ignored) {
            // Writer already shut down (app exiting): presence is best-effort only.
        }
    }

    private JsonObject activityJson() {
        PresenceState currentState;
        String currentVersion;
        long startSec;
        String customStatus;
        synchronized (lock) {
            currentState = state;
            currentVersion = version;
            startSec = startedEpochSec;
            customStatus = settings != null && settings.discordStatusMessage != null
                    ? settings.discordStatusMessage.trim() : "";
        }

        JsonObject activity = new JsonObject();
        activity.addProperty("name", DiscordPresenceConfig.ACTIVITY_NAME);
        activity.addProperty("details", DiscordPresenceConfig.DETAILS);
        switch (currentState) {
            case LAUNCHING -> activity.addProperty("state",
                    DiscordPresenceConfig.LAUNCHING_STATE_PREFIX + displayVersion(currentVersion) + "…");
            case PLAYING -> {
                activity.addProperty("state",
                        DiscordPresenceConfig.PLAYING_STATE_PREFIX + displayVersion(currentVersion));
                if (startSec > 0) {
                    JsonObject timestamps = new JsonObject();
                    timestamps.addProperty("start", startSec);
                    activity.add("timestamps", timestamps);
                }
            }
            default -> activity.addProperty("state",
                    customStatus.isBlank() ? DiscordPresenceConfig.IDLE_STATE : customStatus);
        }

        JsonObject assets = new JsonObject();
        assets.addProperty("large_image", DiscordPresenceConfig.LARGE_IMAGE_KEY);
        assets.addProperty("large_text", DiscordPresenceConfig.LARGE_IMAGE_TEXT);
        assets.addProperty("small_image", DiscordPresenceConfig.SMALL_IMAGE_KEY);
        assets.addProperty("small_text", DiscordPresenceConfig.SMALL_IMAGE_TEXT);
        activity.add("assets", assets);

        if (DiscordPresenceConfig.BUTTON_URL != null && !DiscordPresenceConfig.BUTTON_URL.isBlank()) {
            JsonObject button = new JsonObject();
            button.addProperty("label", DiscordPresenceConfig.BUTTON_LABEL);
            button.addProperty("url", DiscordPresenceConfig.BUTTON_URL);
            JsonArray buttons = new JsonArray();
            buttons.add(button);
            activity.add("buttons", buttons);
        }
        activity.addProperty("instance", false);
        return wrapSetActivity(activity);
    }

    private JsonObject clearActivityJson() {
        return wrapSetActivity(JsonNull.INSTANCE);
    }

    private JsonObject wrapSetActivity(com.google.gson.JsonElement activity) {
        JsonObject args = new JsonObject();
        args.addProperty("pid", ProcessHandle.current().pid());
        args.add("activity", activity);
        JsonObject root = new JsonObject();
        root.addProperty("cmd", "SET_ACTIVITY");
        root.add("args", args);
        root.addProperty("nonce", UUID.randomUUID().toString());
        return root;
    }

    private static String normalize(String versionId) {
        if (versionId == null || versionId.isBlank()) {
            return null;
        }
        String v = versionId.trim();
        return v.length() > 100 ? v.substring(0, 100) : v;
    }

    private static String displayVersion(String versionId) {
        return versionId == null || versionId.isBlank() ? "Minecraft" : versionId;
    }
}
