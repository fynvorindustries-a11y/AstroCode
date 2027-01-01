package com.astrolauncher.store;

import com.astrolauncher.logging.AppLogger;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Client for the Astro account + cape store backend (see STORE_GUIDE.md and store-backend/).
 *
 * <p><b>Astro account</b> is a real email/username + password account. The backend is the source of
 * truth for authentication, profiles, sessions, entitlements and cosmetics. This client:
 * <ul>
 *   <li>keeps the short-lived <b>access token</b> in memory and the long-lived <b>refresh token</b>
 *       in the launcher's encrypted credential store (via {@link AstroId});</li>
 *   <li>transparently <b>refreshes</b> an expired/near-expiry access token and retries once, so an
 *       expired access token never forces a re-login;</li>
 *   <li>never stores or transits the password after login.</li>
 * </ul>
 *
 * <p>The Astro account is its own login, separate from Mojang/Microsoft. Two things connect them:
 * <ul>
 *   <li>names that already exist at Mojang can't be claimed as an Astro username or linked by hand
 *       (the server rejects them with code {@code MOJANG_NAME});</li>
 *   <li>signing in with Microsoft lets the launcher hand the server a Minecraft token <i>once</i>
 *       ({@link #linkMicrosoft}) so the server can verify you really own that name and link it
 *       automatically. The server forwards it to Mojang and never stores it.</li>
 * </ul>
 *
 * <p>If no backend URL is configured there is NO account system: register/login fail with a clear
 * message (the store catalog still shows demo capes, but nothing can be signed in or owned). Configure with the environment variable {@code ASTRO_STORE_API}
 * or the JVM property {@code -Dastro.store.api=https://host/api/v1}.
 */
public class StoreApi {

    private static final String TAG = "StoreApi";

    /**
     * Your live store server, baked into release builds so players don't configure anything,
     * e.g. {@code "https://store.yourdomain.com/api/v1"}. Leave empty while developing: the
     * launcher then runs in demo mode (or uses ASTRO_STORE_API / -Dastro.store.api if set).
     */
    private static final String PRODUCTION_URL = "https://rzgojdzvscarhytixszk.supabase.co/functions/v1/store-api/api/v1";

    /** Refresh the access token this many ms before it actually expires. */
    private static final long REFRESH_MARGIN_MS = 60_000;

    // ------------------------------------------------------------------ models

    public static class CapeItem {
        public String id;
        public String name;
        public String description;
        public int priceCents;
        public String currency = "USD";
        public String previewUrl;   // optional; a placeholder tile is drawn when absent
        public boolean limited;

        public String priceLabel() {
            if (priceCents <= 0) return "Free";
            return String.format("%s %.2f", currency, priceCents / 100.0);
        }
    }

    public static class Wardrobe {
        public List<String> owned = new ArrayList<>();
        public String equipped; // cape id or null
    }

    /** A cape reference returned by the cosmetics endpoints. */
    public static class Cape {
        public String id;
        public String name;
        public String textureUrl;
    }

    /** Full cosmetics payload: the equipped cape plus every owned cape. */
    public static class Cosmetics {
        public Cape equippedCape;                       // null when nothing is equipped
        public List<Cape> ownedCapes = new ArrayList<>();
    }

    /** A Minecraft player name linked to the Astro account. {@code verified} = proven via Microsoft sign-in. */
    public static class LinkedProfile {
        public String uuid;
        public String username;
        public boolean verified;
    }

    /** Answer of the live "is this Astro username free?" check. */
    public static class UsernameCheck {
        public boolean available;
        public String code;     // INVALID | USERNAME_TAKEN | MOJANG_NAME | null
        public String reason;   // human readable, null when available
    }

    public static class AstroUser {
        public String id;
        public String username;
        public String email;
        public boolean emailVerified;
        /** Set by an admin; such an account can neither sign in nor refresh. */
        public boolean disabled;
        /** Only set by the responses that trigger an email: false means no email is coming. */
        public boolean mailSent;
        public String createdAt;
        public String lastLoginAt;
        public String displayName;
        public String avatar;
        public String minecraftUsername;
        public List<LinkedProfile> profiles = new ArrayList<>();
    }

    /** One active login session (device) on the account. */
    public static class SessionInfo {
        public String id;
        public String deviceName;
        public String createdAt;
        public String lastUsedAt;
        public String expiresAt;
        public boolean current;
    }

    /** A short-lived, scoped token handed to the Minecraft cosmetics adapter. */
    public static class LaunchSession {
        public String token;
        public String sessionId;
        public String userId;
        public String expiresAt;
        public List<String> scope = new ArrayList<>();
    }

    /**
     * The signed-in Astro session. The access token is short-lived and lives in memory only; the
     * refresh token is long-lived and is what {@link AstroId} persists (encrypted). A session is
     * "valid" as long as it holds a refresh token — an expired access token is refreshed, never
     * turned into a re-login prompt.
     */
    public static class AstroSession {
        public String accessToken;      // memory only
        public String refreshToken;     // persisted (encrypted) by AstroId
        public long accessExpiresAtMs;  // memory only
        public String userId;
        public String sessionId;
        public String email;
        public String username;
        /** Whether the account's email is confirmed, as the server last told us. */
        public boolean emailVerified;
        /** True when the last register/resend actually put an email in the outgoing queue. Memory only. */
        public boolean mailSent;

        public boolean hasRefresh() { return refreshToken != null && !refreshToken.isBlank(); }
        public boolean accessValid() { return accessToken != null && System.currentTimeMillis() < accessExpiresAtMs - REFRESH_MARGIN_MS; }
    }

    /** One player row of the admin dashboard (server admin API; fields the server omits stay null/0). */
    public static class AdminUser {
        public String id;
        public String username;
        public String email;
        /** Suspended by an admin: the account can neither sign in nor refresh. */
        public boolean disabled;
        public boolean premium;
        public String createdAt;
        public String lastLoginAt;
        public String minecraftUsername;
        /** Id of the equipped cosmetic, or null. */
        public String capeEquipped;
        /** How many cosmetics the account owns (0 when the server does not report it). */
        public int capeCount;
        /** Lifetime Astro Points when the server reports them (0 = unknown). */
        public long grantedAp;
        public List<LinkedProfile> profiles = new ArrayList<>();
    }

    /** One page of {@link #adminUsers}. */
    public static class AdminUserPage {
        public List<AdminUser> users = new ArrayList<>();
        public long total;
    }

    /** Headline counts for the admin dashboard header. */
    public static class AdminStats {
        public long total;
        public long premium;
        public long suspended;
        public long newThisWeek;
    }

    /** A news post shown on the Home updates card (title, description, background image). */
    public static class NewsItem {
        public String id;
        public String title;
        public String description;
        public String imageUrl;
        public String publishedAt; // ISO-8601
    }

    /** A notification delivered to the signed-in player (unseen ones only). */
    public static class UserNotification {
        public String id;
        public String title;
        public String body;
        public String createdAt;
    }

    /** A notification an admin sent (admin list view). */
    public static class SentNotification {
        public String id;
        public String title;
        public String body;
        /** ALL | PREMIUM | USER */
        public String audience;
        public String userId;
        public String createdAt;
        public long recipients;
    }

    public static class StoreException extends RuntimeException {
        public final String code;
        /** HTTP status when the server answered, or 0 for client-side / connection failures. */
        public final int status;
        public StoreException(String msg) { this(msg, "INVALID_REQUEST", null, 0); }
        public StoreException(String msg, String code) { this(msg, code, null, 0); }
        public StoreException(String msg, String code, Throwable cause) { this(msg, code, cause, 0); }
        public StoreException(String msg, String code, Throwable cause, int status) {
            super(msg, cause); this.code = code; this.status = status;
        }

        /**
         * True when the failure says nothing about whether the session is still valid: the server
         * was unreachable, asleep (free hosts return 502/503 while waking), overloaded or rate
         * limiting. Such a failure must NEVER sign the player out — the saved session is retried.
         */
        public boolean isTransient() {
            return "NETWORK".equals(code) || status >= 500 || status == 429 || status == 408;
        }

        /**
         * True only when the Astro server itself answered with a structured error that says the saved
         * session is no good (revoked / expired / account disabled...). A bare 400/401/403/404 with no
         * Astro error code is what a gateway, a redeploying function or a captive portal returns; that
         * says nothing about the session and must never sign the player out.
         */
        public boolean isSessionRejected() {
            if (isTransient() || status < 400 || status >= 500) return false;
            return code != null && !"INVALID_REQUEST".equals(code) && !"NO_SERVER".equals(code) && !"TLS".equals(code);
        }
    }

    /** Lets {@link AstroId} supply the current session and persist rotated tokens. */
    public interface SessionStore {
        AstroSession current();
        void persist(AstroSession s);
        void clear();
        /**
         * Adopts a refresh token another launcher process saved after we loaded ours. Refresh tokens
         * are single-use, so sending a stale one gets the whole session revoked. Default: no-op.
         */
        default void reloadFromDisk() { }
    }

    // ------------------------------------------------------------------- state

    private static final Gson GSON = new Gson();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
    private final String baseUrl;
    private volatile SessionStore sessionStore;

    /** Held for the whole rotate-and-persist, so shutdown can wait for a rotation that is mid-flight. */
    private final ReentrantLock refreshLock = new ReentrantLock();
    /** Set once the launcher is closing: no NEW rotation may start (we'd not be around to save its result). */
    private volatile boolean quiescing;

    // Demo-mode state (in memory only, never persisted, never pretends to be real).
    private final Set<String> demoOwned = new LinkedHashSet<>();
    private String demoEquipped;
    private final List<LinkedProfile> demoProfiles = new ArrayList<>();

    public StoreApi() {
        String url = System.getProperty("astro.store.api");
        if (url == null || url.isBlank()) url = System.getenv("ASTRO_STORE_API");
        if (url == null || url.isBlank()) url = PRODUCTION_URL; // what real players use
        if (url != null) url = url.trim();
        while (url != null && url.endsWith("/")) url = url.substring(0, url.length() - 1);
        this.baseUrl = (url == null || url.isBlank()) ? null : url;
    }

    public void setSessionStore(SessionStore store) { this.sessionStore = store; }
    public boolean isDemo() { return baseUrl == null; }

    /** Server URL without trailing slash, or null in demo mode. */
    public String baseUrl() { return baseUrl; }

    /**
     * Base URL of the Astro skins service (shared skins of offline names), or null in demo mode. Defaults to the
     * {@code astro-skins} function next to the main {@code astro} function; override with
     * {@code -Dastro.skins.api=} / {@code ASTRO_SKINS_API}.
     */
    public String skinsUrl() {
        String url = System.getProperty("astro.skins.api");
        if (url == null || url.isBlank()) url = System.getenv("ASTRO_SKINS_API");
        if (url == null || url.isBlank()) {
            if (baseUrl == null) return null;
            // The function slug in the URL (avero, or the older astro) names its sibling "<slug>-skins".
            String slug = baseUrl.endsWith("/avero/api/v1") ? "avero" : baseUrl.endsWith("/astro/api/v1") ? "astro" : null;
            url = slug == null ? null
                    : baseUrl.substring(0, baseUrl.length() - ("/" + slug + "/api/v1").length()) + "/" + slug + "-skins";
        }
        if (url == null) return null;
        url = url.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url.isEmpty() ? null : url;
    }

    // ---------------------------------------------------------------- catalog

    public CompletableFuture<List<CapeItem>> catalog() {
        if (isDemo()) return CompletableFuture.completedFuture(demoCatalog());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/capes", null, false);
            List<CapeItem> list = GSON.fromJson(o.get("capes"), new TypeToken<List<CapeItem>>() {}.getType());
            if (list == null) list = new ArrayList<CapeItem>();
            knownCatalog = new ArrayList<>(list); // the ids in GET /capes are the source of truth for every cape id
            return list;
        });
    }

    /** The Astro Labs backgrounds on sale (GET /capes?kind=theme). Ids start with "bg_". */
    public CompletableFuture<List<CapeItem>> themeCatalog() {
        if (isDemo()) return CompletableFuture.completedFuture(new ArrayList<>());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/capes?kind=theme", null, false);
            List<CapeItem> list = GSON.fromJson(o.get("capes"), new TypeToken<List<CapeItem>>() {}.getType());
            return list == null ? new ArrayList<CapeItem>() : list;
        });
    }

    // ------------------------------------------------------ cape id reconciliation

    /** Latest catalog from GET /capes. Its ids are the ones the launcher shows, so every other id is matched to them. */
    private volatile List<CapeItem> knownCatalog = new ArrayList<>();
    /** catalog id -> the id the server itself used for that cape in /me/capes (only when it differs). */
    private final java.util.Map<String, String> serverIdFor = new java.util.concurrent.ConcurrentHashMap<>();

    /** "Wildwind_v2" / "wildwind_2" / "wildwind" all give "wildwind": a loose key used only to pair up near-identical ids. */
    private static String capeKey(String id) {
        if (id == null) return "";
        String k = id.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return k.replaceAll("(v2|2|new)$", "");
    }

    private boolean inCatalog(String id) {
        for (CapeItem c : knownCatalog) if (c.id != null && c.id.equals(id)) return true;
        return false;
    }

    /**
     * Maps an id the server sent (owned / equipped) to the catalog id. Exact match wins; otherwise a case/punctuation/
     * "_v2"/"_2" insensitive match when exactly one catalog cape fits. Unknown ids are returned unchanged.
     */
    private String toCatalogId(String serverId) {
        if (serverId == null || knownCatalog.isEmpty() || inCatalog(serverId)) return serverId;
        String key = capeKey(serverId);
        String only = null;
        for (CapeItem c : knownCatalog) {
            if (c.id != null && capeKey(c.id).equals(key)) {
                if (only != null) return serverId; // ambiguous (e.g. wildwind_v2 and wildwind_2): don't guess
                only = c.id;
            }
        }
        if (only != null) serverIdFor.put(only, serverId);
        return only != null ? only : serverId;
    }

    /** The catalog's name/texture win over whatever the cosmetics endpoint sent (it may say "Unknown" for ids it doesn't know). */
    private void applyCatalogInfo(Cape cp) {
        if (cp == null) return;
        for (CapeItem it : knownCatalog) {
            if (it.id != null && it.id.equals(cp.id)) {
                if (it.name != null && !it.name.isBlank()) cp.name = it.name;
                if ((cp.textureUrl == null || cp.textureUrl.isBlank()) && it.previewUrl != null) cp.textureUrl = it.previewUrl;
                return;
            }
        }
        if (cp.name != null && cp.name.toLowerCase(java.util.Locale.ROOT).contains("unknown")) cp.name = prettyName(cp.id);
    }

    // -------------------------------------------------------- server directory

    /**
     * The centrally-maintained list of public servers shown on the Servers page
     * (see ADMIN.md -> "Server directory"). Falls back to a small curated list in
     * demo mode, same as {@link #catalog()}.
     */
    public CompletableFuture<List<com.astrolauncher.model.DirectoryServerEntry>> fetchServerDirectory() {
        if (isDemo()) return CompletableFuture.completedFuture(demoDirectory());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/servers/directory", null, false);
            List<com.astrolauncher.model.DirectoryServerEntry> list = GSON.fromJson(o.get("servers"),
                    new TypeToken<List<com.astrolauncher.model.DirectoryServerEntry>>() {}.getType());
            return list != null ? list : new ArrayList<com.astrolauncher.model.DirectoryServerEntry>();
        });
    }

    private List<com.astrolauncher.model.DirectoryServerEntry> demoDirectory() {
        List<com.astrolauncher.model.DirectoryServerEntry> list = new ArrayList<>();
        list.add(dirServer("hypixel", "Hypixel", "mc.hypixel.net",
                "The biggest Minecraft network — Bedwars, SkyWars, Murder Mystery and dozens more minigames.", "Minigames", true));
        list.add(dirServer("cubecraft", "CubeCraft Games", "play.cubecraft.net",
                "Polished minigames network known for Eggwars, SkyWars and Lucky Islands.", "Minigames", true));
        list.add(dirServer("hive", "The Hive", "play.hivemc.com",
                "One of the original minigame networks — DeathRun, Survival Games, SkyWars and more.", "Minigames", true));
        list.add(dirServer("wynncraft", "Wynncraft", "play.wynncraft.com",
                "A sprawling custom MMORPG built entirely on vanilla Minecraft, no mods required.", "MMORPG", true));
        list.add(dirServer("complex", "Complex Gaming", "hub.mc-complex.com",
                "Pixelmon, survival and PvP servers with a large, active modded community.", "Modded", true));
        return list;
    }

    private com.astrolauncher.model.DirectoryServerEntry dirServer(String id, String name, String address, String desc, String category, boolean requiresPremium) {
        com.astrolauncher.model.DirectoryServerEntry d = new com.astrolauncher.model.DirectoryServerEntry();
        d.id = id; d.name = name; d.address = address; d.description = desc; d.category = category; d.requiresPremium = requiresPremium;
        return d;
    }

    // ------------------------------------------------------------------- auth

    /** Creates an account and signs straight in. */
    public CompletableFuture<AstroSession> register(String username, String email, String password, String deviceName) {
        String bad = validateRegistration(username, email, password);
        if (bad != null) return CompletableFuture.failedFuture(new StoreException(bad));
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("The Astro server isn't set up, so accounts can't be created or signed in to. "
                + "Run the store backend and set ASTRO_STORE_API (or -Dastro.store.api=https://host/api/v1), or set PRODUCTION_URL in StoreApi.", "NO_SERVER"));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("username", username.trim());
            b.addProperty("email", email.trim());
            b.addProperty("password", password);
            b.addProperty("deviceName", deviceName);
            return adopt(call("POST", "/auth/register", b, false), email.trim().toLowerCase(), username.trim());
        });
    }

    /** Mirrors the server's rules so mistakes are caught instantly with a clear message. */
    private static String validateRegistration(String username, String email, String password) {
        String u = username == null ? "" : username.trim();
        String e = email == null ? "" : email.trim();
        if (!u.matches("[A-Za-z0-9_]{3,20}")) return "Username must be 3-20 letters, numbers or underscores.";
        if (!e.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) return "Enter a valid email address.";
        if (password == null || password.length() < 8) return "Password must be at least 8 characters.";
        return null;
    }

    public CompletableFuture<AstroSession> login(String emailOrUsername, String password, String deviceName) {
        if (emailOrUsername == null || emailOrUsername.isBlank() || password == null || password.isEmpty()) {
            return CompletableFuture.failedFuture(new StoreException("Enter your email/username and password."));
        }
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("The Astro server isn't set up, so accounts can't be created or signed in to. "
                + "Run the store backend and set ASTRO_STORE_API (or -Dastro.store.api=https://host/api/v1), or set PRODUCTION_URL in StoreApi.", "NO_SERVER"));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            String ident = emailOrUsername.trim();
            if (ident.contains("@")) b.addProperty("email", ident); else b.addProperty("username", ident);
            b.addProperty("password", password);
            b.addProperty("deviceName", deviceName);
            return adopt(call("POST", "/auth/login", b, false), ident, ident);
        });
    }

    /**
     * Exchanges the refresh token for a fresh access + refresh token pair (rotation). Updates the
     * session store. Throws {@link StoreException} if the refresh token is invalid/revoked/expired.
     */
    public AstroSession refreshBlocking() {
        refreshLock.lock();
        try {
            // Another thread may have rotated while we waited for the lock: don't rotate twice.
            AstroSession already = sessionStore != null ? sessionStore.current() : null;
            if (already != null && already.accessValid()) return already;
            if (isDemo()) return refreshLocked();
            // Cross-process: another launcher window may be rotating the same single-use token right now.
            try (com.astrolauncher.util.ProcessLock ignored = com.astrolauncher.util.ProcessLock.acquire(
                    com.astrolauncher.util.PathResolver.launcherDataDir().resolve("astro-refresh.lock"), 20_000)) {
                return refreshLocked();
            }
        } finally {
            refreshLock.unlock();
        }
    }

    /**
     * Waits (bounded) for a rotation that is already in flight to finish saving its new token, then
     * refuses to start any more. Without this, closing the launcher mid-refresh throws away the new
     * token the server already issued, and the next start is signed out with TOKEN_REVOKED.
     *
     * @return true if no rotation was left running
     */
    public boolean quiesce(long timeoutMs) {
        boolean idle = false;
        try {
            if (refreshLock.tryLock(timeoutMs, TimeUnit.MILLISECONDS)) {
                try { quiescing = true; idle = true; } finally { refreshLock.unlock(); }
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        quiescing = true; // even on timeout, never begin another rotation
        return idle;
    }

    private AstroSession refreshLocked() {
        if (sessionStore != null) sessionStore.reloadFromDisk(); // pick up a token another process rotated
        AstroSession cur = sessionStore != null ? sessionStore.current() : null;
        if (isDemo()) {
            if (cur != null) { cur.accessExpiresAtMs = System.currentTimeMillis() + 30L * 86_400_000L; }
            return cur;
        }
        if (cur == null || !cur.hasRefresh()) throw new StoreException("Not signed in.", "TOKEN_REVOKED");
        if (quiescing) {
            // Transient on purpose: the saved (still valid) token is kept and used on the next launch.
            throw new StoreException("The launcher is closing; the session will refresh next time.", "NETWORK");
        }
        JsonObject b = new JsonObject();
        b.addProperty("refreshToken", cur.refreshToken);
        AppLogger.get().info(TAG, "Refreshing the Astro session with token #" + AstroIdFingerprint.of(cur.refreshToken));
        JsonObject o = call("POST", "/auth/refresh", b, false);
        if (!o.has("accessToken") || !o.has("refreshToken") || o.get("accessToken").isJsonNull() || o.get("refreshToken").isJsonNull()) {
            // A 2xx without tokens is a server hiccup, not a verdict on the session — don't sign out over it.
            throw new StoreException("The Astro server sent an unexpected refresh response.", "NETWORK");
        }
        cur.accessToken = o.get("accessToken").getAsString();
        cur.refreshToken = o.get("refreshToken").getAsString();
        long ttl = o.has("accessExpiresIn") ? o.get("accessExpiresIn").getAsLong() : 900L;
        cur.accessExpiresAtMs = System.currentTimeMillis() + ttl * 1000;
        if (o.has("sessionId")) cur.sessionId = o.get("sessionId").getAsString();
        if (o.has("userId") && !o.get("userId").isJsonNull()) cur.userId = o.get("userId").getAsString();
        if (o.has("username") && !o.get("username").isJsonNull()) cur.username = o.get("username").getAsString();
        if (o.has("email") && !o.get("email").isJsonNull()) cur.email = o.get("email").getAsString();
        if (o.has("emailVerified")) cur.emailVerified = o.get("emailVerified").getAsBoolean();
        AppLogger.get().info(TAG, "Astro session refreshed; new token #" + AstroIdFingerprint.of(cur.refreshToken));
        if (sessionStore != null) sessionStore.persist(cur);
        return cur;
    }

    /** Short, non-reversible tag of a token so the log can show which token was used/saved without exposing it. */
    static final class AstroIdFingerprint {
        static String of(String t) {
            if (t == null) return "none";
            try {
                byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(t.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return java.util.HexFormat.of().formatHex(h, 0, 3);
            } catch (Exception e) { return "?"; }
        }
    }

    public CompletableFuture<AstroSession> refresh() {
        return CompletableFuture.supplyAsync(this::refreshBlocking);
    }

    /** Revokes the current server-side session and clears local tokens. */
    public CompletableFuture<Void> logout() {
        if (isDemo()) { if (sessionStore != null) sessionStore.clear(); return CompletableFuture.completedFuture(null); }
        return CompletableFuture.runAsync(() -> {
            AstroSession cur = sessionStore != null ? sessionStore.current() : null;
            try {
                if (cur != null && cur.hasRefresh()) {
                    JsonObject b = new JsonObject();
                    b.addProperty("refreshToken", cur.refreshToken);
                    call("POST", "/auth/logout", b, false);
                }
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Logout call failed (clearing locally anyway): " + e.getMessage());
            } finally {
                if (sessionStore != null) sessionStore.clear();
            }
        });
    }

    /**
     * Completes a password reset. {@code codeOrToken} is either the short code from the email body
     * ("K7QF-2MBX", typed into the launcher) or the 64-character token from the link someone opened
     * in a browser; the server tells the two apart. Each one works once.
     */
    public CompletableFuture<Void> resetPassword(String codeOrToken, String newPassword) {
        if (isDemo()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("code", codeOrToken.trim());
            b.addProperty("password", newPassword);
            call("POST", "/auth/reset-password", b, false);
        });
    }

    /** Verifies an email address with the code from the email (or the token from its link). */
    public CompletableFuture<Void> verifyEmail(String codeOrToken) {
        if (isDemo()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("code", codeOrToken.trim());
            call("POST", "/auth/verify-email", b, false);
        });
    }

    /**
     * Sends a fresh verification email. The returned {@code mailSent} flag matters: when no mail
     * provider is configured on the server nothing was sent, and the UI must not tell the player to
     * go and check their inbox.
     */
    public CompletableFuture<Boolean> resendVerification(String email) {
        if (isDemo()) return CompletableFuture.completedFuture(false);
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("email", email.trim());
            JsonObject o = call("POST", "/auth/resend-verification", b, false);
            return o.has("mailSent") && o.get("mailSent").getAsBoolean();
        });
    }

    /** Requests a password-reset email. Always succeeds for a valid email shape (no enumeration). */
    public CompletableFuture<Boolean> forgotPassword(String email) {
        if (isDemo()) return CompletableFuture.completedFuture(false);
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("email", email.trim());
            JsonObject o = call("POST", "/auth/forgot-password", b, false);
            return o.has("mailSent") && o.get("mailSent").getAsBoolean();
        });
    }

    /**
     * Authenticated JSON call for feature modules that own their own endpoints (e.g. the rank system).
     * Reuses the normal token refresh and error mapping. Fails with a {@link StoreException} in demo mode.
     */
    public CompletableFuture<JsonObject> authedJson(String method, String path, JsonObject body) {
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("The Astro server isn't set up.", "NO_SERVER"));
        return CompletableFuture.supplyAsync(() -> call(method, path, body, true));
    }

    // ------------------------------------------------------------- leaderboard

    /** One player on the leaderboard: an Astro ID ranked by total AP. */
    public static class LeaderboardEntry {
        public int rank;
        public String userId;
        public String username;
        /** Verified linked Minecraft name, used only to draw the head icon; may be null. */
        public String minecraftUsername;
        public long totalAp;
    }

    public static class Leaderboard {
        public List<LeaderboardEntry> entries = new ArrayList<>();
        /** The signed-in player's own place (even when outside the top list); null when signed out. */
        public LeaderboardEntry me;
        public String updatedAt;
    }

    /**
     * Live top players by total AP, straight from the server (GET /leaderboard?limit=N). Public data
     * (Astro username + AP only); when signed in the answer also carries the caller's own place.
     * There is no demo data: without a server this fails with NO_SERVER.
     */
    public CompletableFuture<Leaderboard> leaderboard(int limit) {
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("The Astro server isn't set up.", "NO_SERVER"));
        int n = Math.max(1, Math.min(limit, 100));
        return CompletableFuture.supplyAsync(() -> {
            AstroSession s = sessionStore != null ? sessionStore.current() : null;
            JsonObject o = call("GET", "/leaderboard?limit=" + n, null, s != null && s.hasRefresh());
            Leaderboard lb = GSON.fromJson(o, Leaderboard.class);
            if (lb == null) lb = new Leaderboard();
            if (lb.entries == null) lb.entries = new ArrayList<>();
            return lb;
        });
    }

    // ------------------------------------------------------------- referrals

    /**
     * Referral state for the signed-in player (GET /me/referral): their code and how many players
     * they have brought in. The server endpoint is not live yet — callers treat a failure here as
     * "keep showing the locally generated code" rather than an error.
     */
    public static class ReferralInfo {
        public String code;
        public int invited;
        public int rewarded;
    }

    /** The signed-in player's referral code + counts, once the server supports it. */
    public CompletableFuture<ReferralInfo> referralInfo() {
        return authedJson("GET", "/me/referral", null)
                .thenApply(o -> GSON.fromJson(o, ReferralInfo.class));
    }

    /** Redeem a friend's invite code (POST /me/referral/redeem). Fails until the server supports it. */
    public CompletableFuture<Void> redeemReferral(String code) {
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        return authedJson("POST", "/me/referral/redeem", body).thenApply(o -> null);
    }

    // -------------------------------------------------------------------- me

    public CompletableFuture<AstroUser> me() {
        if (isDemo()) {
            AstroSession s = sessionStore != null ? sessionStore.current() : null;
            AstroUser u = new AstroUser();
            u.id = "demo"; u.email = s != null ? s.email : ""; u.username = s != null ? s.username : "";
            u.displayName = u.username; u.emailVerified = true; u.profiles = new ArrayList<>(demoProfiles);
            return CompletableFuture.completedFuture(u);
        }
        return CompletableFuture.supplyAsync(() -> parseUser(call("GET", "/me", null, true)));
    }

    /** Updates display name / avatar / minecraft username. Pass null for fields you don't change. */
    public CompletableFuture<AstroUser> patchMe(String displayName, String minecraftUsername) {
        if (isDemo()) return me();
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            if (displayName != null) b.addProperty("displayName", displayName);
            if (minecraftUsername != null) b.addProperty("minecraftUsername", minecraftUsername);
            return parseUser(call("PATCH", "/me", b, true));
        });
    }

    /** Changes the account email (password required). The new address must be verified again. */
    public CompletableFuture<AstroUser> changeEmail(String password, String newEmail) {
        if (newEmail == null || !newEmail.trim().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            return CompletableFuture.failedFuture(new StoreException("Enter a valid email address."));
        }
        if (isDemo()) return me();
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("password", password);
            b.addProperty("email", newEmail.trim());
            JsonObject o = call("POST", "/me/change-email", b, true);
            AstroSession cur = sessionStore != null ? sessionStore.current() : null;
            if (cur != null && o.has("email") && !o.get("email").isJsonNull()) {
                cur.email = o.get("email").getAsString();
                sessionStore.persist(cur);
            }
            return parseUser(o);
        });
    }

    public CompletableFuture<Void> changePassword(String currentPassword, String newPassword) {
        if (isDemo()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("currentPassword", currentPassword);
            b.addProperty("password", newPassword);
            // Hit the dedicated endpoint (also falls back gracefully to the PATCH /me handler)
            call("POST", "/me/change-password", b, true);
        });
    }

    /**
     * Permanently deletes the Astro account. The password must be confirmed by the caller before
     * passing it here. On success the caller must clear the local session.
     */
    public CompletableFuture<Void> deleteAccount(String password) {
        if (isDemo()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("password", password);
            // POST rather than DELETE-with-body: some proxies silently drop a DELETE body, and the
            // password confirmation in it is not optional.
            call("POST", "/me/delete", b, true);
        });
    }

    // --------------------------------------------------------------- sessions

    public CompletableFuture<List<SessionInfo>> sessions() {
        if (isDemo()) {
            SessionInfo s = new SessionInfo();
            s.id = "demo"; s.deviceName = "This device"; s.current = true;
            return CompletableFuture.completedFuture(new ArrayList<>(List.of(s)));
        }
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/sessions", null, true);
            return GSON.fromJson(o.get("sessions"), new TypeToken<List<SessionInfo>>() {}.getType());
        });
    }

    public CompletableFuture<List<SessionInfo>> revokeSession(String id) {
        if (isDemo()) return sessions();
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("DELETE", "/sessions/" + id, null, true);
            return GSON.fromJson(o.get("sessions"), new TypeToken<List<SessionInfo>>() {}.getType());
        });
    }

    public CompletableFuture<List<SessionInfo>> logoutAllOtherDevices() {
        if (isDemo()) return sessions();
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("POST", "/sessions/logout-all", null, true);
            return GSON.fromJson(o.get("sessions"), new TypeToken<List<SessionInfo>>() {}.getType());
        });
    }

    // ----------------------------------------------------------- profiles/link

    /**
     * Links a free-form player name (first come first served). Names that exist at Mojang are rejected by
     * the server with code {@code MOJANG_NAME}: those can only be linked with {@link #linkMicrosoft}.
     */
    public CompletableFuture<List<LinkedProfile>> linkOffline(String username) {
        if (isDemo()) return CompletableFuture.completedFuture(demoLink(username, username));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("username", username);
            return parseProfiles(call("POST", "/me/profiles/offline", b, true).get("profiles"));
        });
    }

    /**
     * Links the Minecraft profile that owns {@code minecraftAccessToken} and marks it verified. The server
     * checks the token against Mojang, uses it once and discards it.
     */
    public CompletableFuture<List<LinkedProfile>> linkMicrosoft(String minecraftAccessToken) {
        if (isDemo()) return CompletableFuture.completedFuture(new ArrayList<>(demoProfiles));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("minecraftAccessToken", minecraftAccessToken);
            return parseProfiles(call("POST", "/me/profiles/microsoft", b, true).get("profiles"));
        });
    }

    /** Live availability check for the registration form (no sign-in needed). Never fails: errors read as "available". */
    public CompletableFuture<UsernameCheck> checkUsername(String name) {
        UsernameCheck ok = new UsernameCheck(); ok.available = true;
        if (isDemo() || name == null || name.isBlank()) return CompletableFuture.completedFuture(ok);
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject o = call("GET", "/auth/username-check?name=" + java.net.URLEncoder.encode(name.trim(), java.nio.charset.StandardCharsets.UTF_8), null, false);
                UsernameCheck c = new UsernameCheck();
                c.available = o.has("available") && o.get("available").getAsBoolean();
                if (o.has("code") && !o.get("code").isJsonNull()) c.code = o.get("code").getAsString();
                if (o.has("reason") && !o.get("reason").isJsonNull()) c.reason = o.get("reason").getAsString();
                return c;
            } catch (Exception e) { return ok; }
        });
    }

    public CompletableFuture<List<LinkedProfile>> unlink(String uuid) {
        if (isDemo()) {
            demoProfiles.removeIf(p -> p.uuid.equals(undash(uuid)));
            return CompletableFuture.completedFuture(new ArrayList<>(demoProfiles));
        }
        return CompletableFuture.supplyAsync(() ->
                parseProfiles(call("DELETE", "/me/profiles/" + undash(uuid), null, true).get("profiles")));
    }

    // --------------------------------------------------------------- wardrobe

    public CompletableFuture<Wardrobe> wardrobe() {
        if (isDemo()) return CompletableFuture.completedFuture(demoWardrobe());
        return CompletableFuture.supplyAsync(() -> parseWardrobe(call("GET", "/me/capes", null, true)));
    }

    /** Full cosmetics payload (equipped cape + owned capes with names/textures). */
    public CompletableFuture<Cosmetics> cosmetics() {
        if (isDemo()) {
            Cosmetics c = new Cosmetics();
            for (String id : demoOwned) { Cape cp = new Cape(); cp.id = id; cp.name = demoName(id); c.ownedCapes.add(cp); }
            if (demoEquipped != null) { Cape cp = new Cape(); cp.id = demoEquipped; cp.name = demoName(demoEquipped); c.equippedCape = cp; }
            return CompletableFuture.completedFuture(c);
        }
        return CompletableFuture.supplyAsync(() -> {
            Cosmetics c = GSON.fromJson(call("GET", "/cosmetics", null, true), Cosmetics.class);
            if (c == null) c = new Cosmetics();
            if (c.ownedCapes == null) c.ownedCapes = new ArrayList<>();
            if (knownCatalog.isEmpty()) { // the account card can load before the Store page: fetch the catalog so names resolve
                try {
                    List<CapeItem> l = GSON.fromJson(call("GET", "/capes", null, false).get("capes"), new TypeToken<List<CapeItem>>() {}.getType());
                    if (l != null) knownCatalog = new ArrayList<>(l);
                } catch (Exception e) { AppLogger.get().warn(TAG, "Could not load the cape catalog for names: " + e.getMessage()); }
            }
            if (c.equippedCape != null) c.equippedCape.id = toCatalogId(c.equippedCape.id);
            for (Cape cp : c.ownedCapes) cp.id = toCatalogId(cp.id);
            if (c.equippedCape != null) applyCatalogInfo(c.equippedCape);
            for (Cape cp : c.ownedCapes) applyCatalogInfo(cp);
            if (c.equippedCape != null && (c.equippedCape.name == null || c.equippedCape.name.isBlank())) c.equippedCape.name = prettyName(c.equippedCape.id);
            for (Cape cp : c.ownedCapes) if (cp.name == null || cp.name.isBlank()) cp.name = prettyName(cp.id);
            return c;
        });
    }

    /** Pass {@code null} to take the cape off. */
    public CompletableFuture<Wardrobe> equip(String capeId) {
        if (isDemo()) {
            demoEquipped = capeId;
            return CompletableFuture.completedFuture(demoWardrobe());
        }
        return CompletableFuture.supplyAsync(() -> {
            if (capeId == null) return parseWardrobe(call("POST", "/capes/unequip", new JsonObject(), true));
            // Try the catalog id first (it is what GET /capes lists), then the id the server itself used for this
            // cape (never a different cape that merely looks similar). Only "unknown cape" answers move on.
            java.util.LinkedHashSet<String> tries = new java.util.LinkedHashSet<>();
            tries.add(capeId);
            String theirs = serverIdFor.get(capeId);
            if (theirs != null) tries.add(theirs);
            StoreException last = null;
            for (String id : tries) {
                JsonObject body = new JsonObject();
                body.addProperty("capeId", id);
                AppLogger.get().info(TAG, "Equipping cape, capeId=\"" + id + "\"");
                try {
                    return parseWardrobe(call("POST", "/capes/equip", body, true));
                } catch (StoreException e) {
                    String hay = ((e.code == null ? "" : e.code) + " " + (e.getMessage() == null ? "" : e.getMessage())).toLowerCase(java.util.Locale.ROOT);
                    if (!(hay.contains("unknown") || hay.contains("not_found") || hay.contains("not found") || hay.contains("owned"))) throw e;
                    last = e;
                }
            }
            throw last;
        });
    }

    public CompletableFuture<List<String>> entitlements() {
        if (isDemo()) return CompletableFuture.completedFuture(new ArrayList<>());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/entitlements", null, true);
            return GSON.fromJson(o.get("entitlements"), new TypeToken<List<String>>() {}.getType());
        });
    }

    /** Returns a hosted-checkout URL to open in the browser. */
    public CompletableFuture<String> checkoutUrl(String capeId) {
        if (isDemo()) {
            demoOwned.add(capeId); // demo only: "buying" just unlocks it locally
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("capeId", capeId);
            return call("POST", "/me/checkout", body, true).get("url").getAsString();
        });
    }

    /** Redeems a gift/promo code into the signed-in account's wardrobe. */
    public CompletableFuture<Wardrobe> redeem(String code) {
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("Codes need a store server (demo mode)."));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("code", code.trim());
            return parseWardrobe(call("POST", "/me/redeem", body, true));
        });
    }

    // -------------------------------------------------------- admin dashboard
    //
    // Server contract (every /admin route must require an admin account server-side
    // and answer 403 otherwise; the launcher's page gating is only a convenience):
    //   GET    /admin/stats                        -> AdminStats
    //   GET    /admin/users?q=&status=&page=&size= -> {users:[AdminUser], total}
    //   POST   /admin/users/{id}/set-disabled      {disabled}
    //   POST   /admin/users/{id}/revoke-sessions   {}
    //   POST   /admin/users/{id}/premium           {premium}
    //   POST   /admin/users/{id}/gift              {capeId}
    //   POST   /admin/users/{id}/codes             {capeId}        -> {code}
    //   POST   /admin/users/{id}/quests            {title, description, rewardAp, target}
    //   GET    /admin/notifications                -> {notifications:[SentNotification]}
    //   POST   /admin/notifications                {title, body, audience, userId?} -> SentNotification
    //   DELETE /admin/notifications/{id}
    //   GET    /admin/news                         -> {news:[NewsItem]}
    //   POST   /admin/news                         {title, description, imageUrl} -> NewsItem
    //   DELETE /admin/news/{id}
    //   GET    /news/latest                        -> NewsItem (404 while nothing is published)
    //   GET    /me/notifications                   -> {notifications:[UserNotification]} (unseen only)
    //   POST   /me/notifications/seen              {ids:[...]}

    private static StoreException demoAdmin() {
        return new StoreException("Admin tools need a store server (demo mode).");
    }

    private static String enc(String v) {
        return java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8);
    }

    public CompletableFuture<AdminStats> adminStats() {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() ->
                GSON.fromJson(call("GET", "/admin/stats", null, true), AdminStats.class));
    }

    public CompletableFuture<AdminUserPage> adminUsers(String query, String status, int page, int size) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            StringBuilder path = new StringBuilder("/admin/users?page=").append(page).append("&size=").append(size);
            if (status != null && !status.isBlank()) path.append("&status=").append(enc(status));
            if (query != null && !query.isBlank()) path.append("&q=").append(enc(query.trim()));
            JsonObject o = call("GET", path.toString(), null, true);
            AdminUserPage out = new AdminUserPage();
            if (o.has("users") && o.get("users").isJsonArray()) {
                List<AdminUser> users = GSON.fromJson(o.get("users"),
                        new TypeToken<List<AdminUser>>() {}.getType());
                if (users != null) out.users = users;
            }
            if (o.has("total")) out.total = o.get("total").getAsLong();
            return out;
        });
    }

    /** Suspends (true) or reinstates (false) an account: a suspended account cannot sign in or refresh. */
    public CompletableFuture<Void> adminSetDisabled(String userId, boolean disabled) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("disabled", disabled);
            call("POST", "/admin/users/" + userId + "/set-disabled", body, true);
            return null;
        });
    }

    /** Signs the account out everywhere: every refresh token is revoked. */
    public CompletableFuture<Void> adminRevokeSessions(String userId) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            call("POST", "/admin/users/" + userId + "/revoke-sessions", new JsonObject(), true);
            return null;
        });
    }

    public CompletableFuture<Void> adminSetPremium(String userId, boolean premium) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("premium", premium);
            call("POST", "/admin/users/" + userId + "/premium", body, true);
            return null;
        });
    }

    /** Gives the account a cosmetic for free. */
    public CompletableFuture<Void> adminGiftCape(String userId, String capeId) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("capeId", capeId);
            call("POST", "/admin/users/" + userId + "/gift", body, true);
            return null;
        });
    }

    /** Issues a one-time redeem code that grants the cosmetic to whoever redeems it. */
    public CompletableFuture<String> adminIssueCode(String userId, String capeId) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("capeId", capeId);
            return call("POST", "/admin/users/" + userId + "/codes", body, true).get("code").getAsString();
        });
    }

    /** Assigns a private quest to one player (bonus AP on completion). */
    public CompletableFuture<Void> adminAssignQuest(String userId, String title, String description,
                                                     int rewardAp, int target) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("title", title);
            body.addProperty("description", description == null ? "" : description);
            body.addProperty("rewardAp", rewardAp);
            body.addProperty("target", target);
            call("POST", "/admin/users/" + userId + "/quests", body, true);
            return null;
        });
    }

    public CompletableFuture<List<SentNotification>> adminNotifications() {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/admin/notifications", null, true);
            List<SentNotification> list = o.has("notifications")
                    ? GSON.fromJson(o.get("notifications"), new TypeToken<List<SentNotification>>() {}.getType())
                    : null;
            return list != null ? list : new ArrayList<>();
        });
    }

    /** audience: ALL (every player), PREMIUM (premium only) or USER (one player, needs userId). */
    public CompletableFuture<SentNotification> adminSendNotification(String title, String body,
                                                                      String audience, String userId) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("title", title);
            b.addProperty("body", body);
            b.addProperty("audience", audience);
            if (userId != null && !userId.isBlank()) b.addProperty("userId", userId);
            return GSON.fromJson(call("POST", "/admin/notifications", b, true), SentNotification.class);
        });
    }

    public CompletableFuture<Void> adminDeleteNotification(String id) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            call("DELETE", "/admin/notifications/" + id, null, true);
            return null;
        });
    }

    public CompletableFuture<List<NewsItem>> adminNews() {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/admin/news", null, true);
            List<NewsItem> list = o.has("news")
                    ? GSON.fromJson(o.get("news"), new TypeToken<List<NewsItem>>() {}.getType())
                    : null;
            return list != null ? list : new ArrayList<>();
        });
    }

    public CompletableFuture<NewsItem> adminPublishNews(String title, String description, String imageUrl) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("title", title);
            b.addProperty("description", description == null ? "" : description);
            if (imageUrl != null && !imageUrl.isBlank()) b.addProperty("imageUrl", imageUrl.trim());
            return GSON.fromJson(call("POST", "/admin/news", b, true), NewsItem.class);
        });
    }

    public CompletableFuture<Void> adminDeleteNews(String id) {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            call("DELETE", "/admin/news/" + id, null, true);
            return null;
        });
    }

    /** The newest published news post, or null when the server has none (404). Used by the Home card. */
    public CompletableFuture<NewsItem> latestNews() {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            try {
                return GSON.fromJson(call("GET", "/news/latest", null, true), NewsItem.class);
            } catch (StoreException e) {
                if (e.status == 404) return null;
                throw e;
            }
        });
    }

    /** Unseen notifications for the signed-in player (shown on first open after they were sent). */
    public CompletableFuture<List<UserNotification>> myNotifications() {
        if (isDemo()) return CompletableFuture.failedFuture(demoAdmin());
        return CompletableFuture.supplyAsync(() -> {
            JsonObject o = call("GET", "/me/notifications", null, true);
            List<UserNotification> list = o.has("notifications")
                    ? GSON.fromJson(o.get("notifications"), new TypeToken<List<UserNotification>>() {}.getType())
                    : null;
            return list != null ? list : new ArrayList<>();
        });
    }

    public CompletableFuture<Void> markNotificationsSeen(List<String> ids) {
        if (isDemo() || ids == null || ids.isEmpty()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (String id : ids) if (id != null) arr.add(id);
            b.add("ids", arr);
            call("POST", "/me/notifications/seen", b, true);
            return null;
        });
    }

    // -------------------------------------------------------- launch session

    /**
     * Requests a short-lived, scoped launch token for the in-game Astro cape agent. The token grants
     * {@code cosmetics:read} only — never a refresh token, never account or admin access.
     *
     * @param ttlSeconds how long the token should stay valid; the server clamps it to 1 minute..7 days.
     *                   Ask for long enough to cover the whole gaming session, because the agent only
     *                   fetches cosmetics when it starts.
     */
    public CompletableFuture<LaunchSession> launcherSession(long ttlSeconds) {
        return launcherSession(ttlSeconds, "cosmetics:read");
    }

    /** Same, with explicit scopes (the Astro client agent asks for "cosmetics:read" and "social"). */
    public CompletableFuture<LaunchSession> launcherSession(long ttlSeconds, String... scopes) {
        if (isDemo()) return CompletableFuture.failedFuture(new StoreException("Launch sessions need a store server (demo mode)."));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject();
            JsonArray scope = new JsonArray();
            for (String sc : scopes) scope.add(sc);
            body.add("scope", scope);
            if (ttlSeconds > 0) body.addProperty("ttlSeconds", ttlSeconds);
            LaunchSession s = GSON.fromJson(call("POST", "/launcher/session", body, true), LaunchSession.class);
            if (s == null || s.token == null) throw new StoreException("The Astro server did not issue a launch session.", "NETWORK");
            return s;
        });
    }

    public CompletableFuture<LaunchSession> launcherSession() {
        return launcherSession(0);
    }

    // -------------------------------------------------------- shared skins (offline names)

    /**
     * Publishes the skin worn by one of the signed-in Astro ID's linked offline names, so every player running
     * the Astro cape agent sees it. The server must check that {@code uuid} is linked to the caller.
     * See ASTRO_SKIN_SHARING.md for the server and agent side of this contract.
     *
     * @param variant "classic" or "slim"
     */
    public CompletableFuture<Void> publishSkin(String uuid, byte[] png, String variant) {
        if (skinsUrl() == null) return CompletableFuture.failedFuture(new StoreException("Sharing a skin needs the Astro server (demo mode).", "NETWORK"));
        return CompletableFuture.supplyAsync(() -> {
            JsonObject b = new JsonObject();
            b.addProperty("variant", "slim".equals(variant) ? "slim" : "classic");
            b.addProperty("png", java.util.Base64.getEncoder().encodeToString(png));
            call(skinsUrl(), "PUT", "/me/profiles/" + undash(uuid) + "/skin", b, true);
            return null;
        });
    }

    /** Takes the shared skin of a linked name away again (everyone sees the default skin once their cache expires). */
    public CompletableFuture<Void> removeSkin(String uuid) {
        if (skinsUrl() == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.supplyAsync(() -> {
            call(skinsUrl(), "DELETE", "/me/profiles/" + undash(uuid) + "/skin", null, true);
            return null;
        });
    }

    // ---------------------------------------------------------------- internals

    /** Builds/updates the in-memory session from an auth response and persists it. */
    private AstroSession adopt(JsonObject o, String email, String username) {
        AstroSession s = new AstroSession();
        s.accessToken = o.get("accessToken").getAsString();
        s.refreshToken = o.get("refreshToken").getAsString();
        long ttl = o.has("accessExpiresIn") ? o.get("accessExpiresIn").getAsLong() : 900L;
        s.accessExpiresAtMs = System.currentTimeMillis() + ttl * 1000;
        if (o.has("userId")) s.userId = o.get("userId").getAsString();
        if (o.has("sessionId")) s.sessionId = o.get("sessionId").getAsString();
        s.email = email;
        s.username = username;
        // Prefer the server's canonical identity so the username and email are never the same typed value.
        if (o.has("username") && !o.get("username").isJsonNull()) s.username = o.get("username").getAsString();
        if (o.has("email") && !o.get("email").isJsonNull()) s.email = o.get("email").getAsString();
        s.emailVerified = o.has("emailVerified") && o.get("emailVerified").getAsBoolean();
        s.mailSent = o.has("mailSent") && o.get("mailSent").getAsBoolean();
        if (sessionStore != null) sessionStore.persist(s);
        if (s.username == null || s.username.contains("@")) completeIdentity(s); // older servers: ask /me
        return s;
    }

    /** Fills in the real username/email from /me (used when the auth response didn't include them). */
    private void completeIdentity(AstroSession s) {
        try {
            AstroUser u = parseUser(call("GET", "/me", null, true));
            if (u.username != null && !u.username.isBlank()) s.username = u.username;
            if (u.email != null && !u.email.isBlank()) s.email = u.email;
            if (sessionStore != null) sessionStore.persist(s);
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not load account identity: " + e.getMessage());
            if (s.username != null && s.username.contains("@")) s.username = s.username.substring(0, s.username.indexOf('@'));
        }
    }

    private AstroUser parseUser(JsonObject o) {
        AstroUser u = GSON.fromJson(o, AstroUser.class);
        if (u == null) u = new AstroUser();
        if (u.profiles == null) u.profiles = new ArrayList<>();
        return u;
    }

    private List<LinkedProfile> parseProfiles(JsonElement e) {
        List<LinkedProfile> list = new ArrayList<>();
        if (e != null && e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                LinkedProfile p = GSON.fromJson(x, LinkedProfile.class);
                if (p != null) list.add(p);
            }
        }
        return list;
    }

    private List<LinkedProfile> demoLink(String uuid, String username) {
        demoProfiles.removeIf(p -> p.uuid.equals(uuid));
        LinkedProfile p = new LinkedProfile();
        p.uuid = uuid; p.username = username;
        demoProfiles.add(p);
        return new ArrayList<>(demoProfiles);
    }

    private Wardrobe parseWardrobe(JsonObject o) {
        Wardrobe w = new Wardrobe();
        if (o.has("owned") && o.get("owned").isJsonArray()) {
            o.getAsJsonArray("owned").forEach(e -> { String id = toCatalogId(e.getAsString()); if (!w.owned.contains(id)) w.owned.add(id); });
        }
        if (o.has("equipped") && !o.get("equipped").isJsonNull()) w.equipped = toCatalogId(o.get("equipped").getAsString());
        return w;
    }

    /**
     * Ensures the in-memory access token is fresh, refreshing (rotating) if needed.
     * Deliberately NOT synchronized: refreshing does network I/O, and holding this
     * object's monitor across it queues every other caller (including the UI thread)
     * behind a slow server for the whole round-trip. refreshBlocking() serializes the
     * actual rotation on refreshLock and re-checks validity once inside it.
     */
    private AstroSession ensureFreshAccess() {
        AstroSession s = sessionStore != null ? sessionStore.current() : null;
        if (s == null || !s.hasRefresh()) throw new StoreException("Sign in to your Astro account first.", "TOKEN_REVOKED");
        if (!s.accessValid()) return refreshBlocking();
        return s;
    }

    /**
     * Performs an API call. When {@code authed} is true, attaches the access token, refreshing it
     * first if it is near expiry, and on a 401 refreshes once and retries. Never logs tokens.
     */
    private JsonObject call(String method, String path, JsonObject body, boolean authed) {
        return call(baseUrl, method, path, body, authed);
    }

    /** Same, against another service of the Astro backend (e.g. the skins function) that accepts the same sign-in token. */
    private JsonObject call(String base, String method, String path, JsonObject body, boolean authed) {
        String token = null;
        if (authed) token = ensureFreshAccess().accessToken;
        try {
            HttpResponse<String> r = raw(base, method, path, body, token);
            if (authed && r.statusCode() == 401) {
                // Access token may have just expired server-side: rotate once and retry.
                try {
                    token = refreshBlocking().accessToken;
                    r = raw(base, method, path, body, token);
                } catch (StoreException refreshFailed) {
                    if (refreshFailed.isTransient()) {
                        // Server asleep / offline: keep the saved sign-in and let the caller retry later.
                        throw new StoreException("Couldn't reach the Astro server to refresh your session. "
                                + "You're still signed in \u2014 try again in a moment.", "NETWORK", refreshFailed, refreshFailed.status);
                    }
                    if (!refreshFailed.isSessionRejected()) {
                        // Unclear answer (gateway / unexpected status): keep the saved sign-in and retry later.
                        throw new StoreException("The Astro server gave an unexpected answer. You're still signed in "
                                + "\u2014 try again in a moment.", "NETWORK", refreshFailed, refreshFailed.status);
                    }
                    if (sessionStore != null) sessionStore.clear();
                    throw new StoreException("Your session expired. Sign in again.", "TOKEN_EXPIRED", refreshFailed);
                }
            }
            return parse(method, path, r);
        } catch (StoreException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new StoreException("The Astro server took too long to answer. Try again in a moment.", "NETWORK", e);
        } catch (java.net.ConnectException | java.nio.channels.UnresolvedAddressException e) {
            throw new StoreException("Couldn't reach the Astro server. Check your internet connection.", "NETWORK", e);
        } catch (Exception e) {
            if (isTlsFailure(e)) {
                // No cause attached on purpose: the UI shows the root cause, which would hide this explanation.
                AppLogger.get().warn(TAG, "TLS handshake failed: " + e + " | " + tlsEnvironment());
                throw new StoreException("Secure connection to the Astro server failed (TLS handshake). "
                        + "This usually means this build's bundled Java runtime lacks the crypto module "
                        + "(jdk.crypto.ec) or a proxy/antivirus is intercepting HTTPS. Reinstall the latest launcher "
                        + "or temporarily disable HTTPS scanning.", "TLS");
            }
            String m = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw new StoreException("Couldn't reach the Astro server: " + m, "NETWORK", e);
        }
    }

    private static boolean isTlsFailure(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof javax.net.ssl.SSLException) return true;
            String m = c.getMessage();
            if (m != null && m.contains("handshake_failure")) return true;
            if (c.getCause() == c) break;
        }
        return false;
    }

    /** One-line description of the JVM's TLS capabilities, for the log when a handshake fails. */
    private static String tlsEnvironment() {
        try {
            javax.net.ssl.SSLParameters p = javax.net.ssl.SSLContext.getDefault().getSupportedSSLParameters();
            long ec = java.util.Arrays.stream(p.getCipherSuites()).filter(c -> c.contains("ECDHE")).count();
            boolean ecProvider = java.security.Security.getProvider("SunEC") != null;
            return "java=" + System.getProperty("java.version") + " protocols=" + java.util.Arrays.toString(p.getProtocols())
                    + " ecdheSuites=" + ec + " SunEC=" + ecProvider
                    + " jdk.tls.client.protocols=" + System.getProperty("jdk.tls.client.protocols")
                    + " https.protocols=" + System.getProperty("https.protocols");
        } catch (Exception ex) {
            return "tls environment unavailable: " + ex;
        }
    }

    private HttpResponse<String> raw(String base, String method, String path, JsonObject body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(75)) // free hosts sleep when idle; the first request can take ~1 minute to wake them
                .header("Accept", "application/json");
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (body != null) {
            b.header("Content-Type", "application/json");
            b.method(method, HttpRequest.BodyPublishers.ofString(body.toString()));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonObject parse(String method, String path, HttpResponse<String> r) {
        JsonObject json = null;
        try {
            if (r.body() != null && !r.body().isBlank()) json = JsonParser.parseString(r.body()).getAsJsonObject();
        } catch (Exception ignored) { }
        if (r.statusCode() / 100 != 2) {
            String code = "INVALID_REQUEST";
            String msg = "Store server returned HTTP " + r.statusCode();
            if (json != null && json.has("error") && json.get("error").isJsonObject()) {
                JsonObject err = json.getAsJsonObject("error");
                if (err.has("code")) code = err.get("code").getAsString();
                if (err.has("message")) msg = err.get("message").getAsString();
            } else if (json != null && json.has("error") && json.get("error").isJsonPrimitive()) {
                msg = json.get("error").getAsString(); // tolerate the legacy {error:"msg"} shape
            }
            AppLogger.get().warn(TAG, method + " " + path + " -> " + r.statusCode() + " [" + code + "]");
            throw new StoreException(msg, code, null, r.statusCode());
        }
        return json != null ? json : new JsonObject();
    }

    private static String undash(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase();
    }

    // ------------------------------------------------------------------- demo

    private List<CapeItem> demoCatalog() {
        List<CapeItem> list = new ArrayList<>();
        list.add(cape("shadow", "Shadow", "Dark as the space between torches.", 299, false));
        list.add(cape("crimson", "Crimson", "Deep red with a royal trim.", 299, false));
        list.add(cape("moonveil", "Moonveil", "A pale veil woven from moonlight.", 399, false));
        list.add(cape("storm", "Storm", "Thunderclouds with a lightning edge.", 399, false));
        list.add(cape("frostfire", "Frostfire", "Ice and flame in one cape.", 499, true));
        list.add(cape("nightfall", "Nightfall", "The sky just after sunset.", 299, false));
        list.add(cape("silverwing", "Silverwing", "Polished silver feather pattern.", 399, false));
        list.add(cape("ember", "Ember", "Burning orange gradient, warm to the touch.", 299, false));
        list.add(cape("mystic", "Mystic", "Arcane runes on deep violet.", 399, false));
        list.add(cape("thunder", "Thunder", "Crackling gold on storm grey.", 399, false));
        list.add(cape("darkstar", "Darkstar", "A black sky full of tiny stars.", 499, true));
        list.add(cape("aurora", "Aurora", "Northern lights rippling down.", 499, false));
        list.add(cape("phantom", "Phantom", "Ghostly teal, barely there.", 399, false));
        list.add(cape("sunflare", "Sunflare", "A burst of solar light.", 299, false));
        list.add(cape("raven", "Raven", "Black feathers with a violet sheen.", 299, false));
        list.add(cape("celestial", "Celestial", "Gold and sky blue, heaven-bound.", 499, true));
        list.add(cape("bloodmoon", "Bloodmoon", "A red moon over a black night.", 499, true));
        list.add(cape("wildwind", "Wildwind", "Swirling green gusts.", 299, false));
        list.add(cape("starborn", "Starborn", "Born from a falling star.", 499, false));
        list.add(cape("eternal", "Eternal", "Gold and royal purple, timeless.", 599, true));
        list.add(cape("nebula", "Nebula", "Astro cosmetic cape", 499, false));
        list.add(cape("dragon_rider", "Dragon Rider", "Astro cosmetic cape", 499, false));
        list.add(cape("zenin", "Zenin", "Astro cosmetic cape", 499, false));
        list.add(cape("frozen", "Frozen", "Astro cosmetic cape", 499, false));
        list.add(cape("elder", "Elder", "Astro cosmetic cape", 499, false));
        list.add(cape("emeraldguardian", "Emerald Guardian", "Astro cosmetic cape", 499, false));
        list.add(cape("home", "Home", "Astro cosmetic cape", 499, false));
        list.add(cape("astro", "Astro", "Astro cosmetic cape", 499, false));
        return list;
    }

    /** Display name for a cape id (falls back to a prettified id). */
    private String demoName(String id) {
        for (CapeItem c : demoCatalog()) if (c.id.equals(id)) return c.name;
        return prettyName(id);
    }

    /** "dragon_rider" -> "Dragon Rider". */
    public static String prettyName(String id) {
        if (id == null || id.isBlank()) return "Cape";
        StringBuilder sb = new StringBuilder();
        for (String w : id.split("[_\\-]+")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private CapeItem cape(String id, String name, String desc, int cents, boolean limited) {
        CapeItem c = new CapeItem();
        c.id = id; c.name = name; c.description = desc; c.priceCents = cents; c.limited = limited;
        return c;
    }

    private Wardrobe demoWardrobe() {
        Wardrobe w = new Wardrobe();
        w.owned = new ArrayList<>(demoOwned);
        w.equipped = demoEquipped;
        return w;
    }
}