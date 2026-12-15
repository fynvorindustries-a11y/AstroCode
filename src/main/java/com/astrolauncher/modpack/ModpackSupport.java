package com.astrolauncher.modpack;

import com.astrolauncher.download.DownloadManager;
import com.astrolauncher.loaders.LoaderService;
import com.astrolauncher.loaders.LoaderVersion;
import com.astrolauncher.loaders.ModLoader;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.DownloadTask;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.service.LaunchService;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Makes a modpack actually launchable: reads which Minecraft version and mod loader it needs, builds
 * a private game folder with its mods, and makes sure the loader is installed.
 * <p>
 * Before this, "Play" on a modpack launched plain vanilla Minecraft (no loader), so the pack's mods
 * were never loaded.
 */
public final class ModpackSupport {

    private static final String TAG = "ModpackSupport";
    private static final String MARKER = ".astro-pack";

    private ModpackSupport() { }

    /** What a pack needs. {@code loader} is null for a vanilla pack. */
    public record PackInfo(String mcVersion, ModLoader loader, String loaderVersion) {
        public String describe() {
            if (loader == null) return mcVersion;
            return mcVersion + "  \u00B7  " + loader.displayName() + (loaderVersion == null ? "" : " " + loaderVersion);
        }
    }

    /** What to launch: the game folder and the version id (loader version when the pack has one). */
    public record Prepared(Path gameDir, String versionId, boolean modded, String warning) { }

    // ─────────────────────────────────────────────────────────────────────────
    // Reading the pack
    // ─────────────────────────────────────────────────────────────────────────

    /** Reads the Minecraft version and loader from a .mrpack / .zip / folder pack, or null if it has no index. */
    public static PackInfo read(Path pack, String type) {
        try {
            JsonObject root = null;
            if ("folder".equals(type)) {
                Path mr = pack.resolve("modrinth.index.json");
                Path cf = pack.resolve("manifest.json");
                if (Files.isRegularFile(mr)) root = JsonParser.parseString(Files.readString(mr, StandardCharsets.UTF_8)).getAsJsonObject();
                else if (Files.isRegularFile(cf)) root = JsonParser.parseString(Files.readString(cf, StandardCharsets.UTF_8)).getAsJsonObject();
            } else {
                try (ZipFile zf = new ZipFile(pack.toFile())) {
                    root = readJson(zf, "modrinth.index.json");
                    if (root == null) root = readJson(zf, "manifest.json");
                }
            }
            return root == null ? null : parseInfo(root);
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not read modpack info from " + pack + ": " + e.getMessage());
            return null;
        }
    }

    static PackInfo parseInfo(JsonObject root) {
        if (root.has("dependencies") && root.get("dependencies").isJsonObject()) {          // Modrinth .mrpack
            JsonObject deps = root.getAsJsonObject("dependencies");
            String mc = deps.has("minecraft") ? deps.get("minecraft").getAsString() : null;
            if (mc == null) return null;
            String[][] keys = { {"fabric-loader", "FABRIC"}, {"quilt-loader", "QUILT"},
                    {"neoforge", "NEOFORGE"}, {"forge", "FORGE"} };
            for (String[] k : keys) {
                if (deps.has(k[0])) return new PackInfo(mc, ModLoader.valueOf(k[1]), deps.get(k[0]).getAsString());
            }
            return new PackInfo(mc, null, null);
        }
        if (root.has("minecraft") && root.get("minecraft").isJsonObject()) {                // CurseForge manifest.json
            JsonObject m = root.getAsJsonObject("minecraft");
            String mc = m.has("version") ? m.get("version").getAsString() : null;
            if (mc == null) return null;
            if (m.has("modLoaders") && m.get("modLoaders").isJsonArray()) {
                String chosen = null;
                for (JsonElement el : m.getAsJsonArray("modLoaders")) {
                    JsonObject o = el.getAsJsonObject();
                    if (!o.has("id")) continue;
                    if (chosen == null || (o.has("primary") && o.get("primary").getAsBoolean())) chosen = o.get("id").getAsString();
                }
                if (chosen != null) {
                    int dash = chosen.indexOf('-');
                    if (dash > 0) {
                        String name = chosen.substring(0, dash).toLowerCase();
                        String ver = chosen.substring(dash + 1);
                        ModLoader l = switch (name) {
                            case "fabric" -> ModLoader.FABRIC;
                            case "quilt" -> ModLoader.QUILT;
                            case "neoforge" -> ModLoader.NEOFORGE;
                            case "forge" -> ModLoader.FORGE;
                            default -> null;
                        };
                        if (l != null) return new PackInfo(mc, l, ver);
                    }
                }
            }
            return new PackInfo(mc, null, null);
        }
        return null;
    }

    private static JsonObject readJson(ZipFile zf, String name) throws IOException {
        ZipEntry e = zf.getEntry(name);
        if (e == null) return null;
        try (InputStream in = zf.getInputStream(e)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Preparing the instance
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Blocking. Builds the pack's game folder, downloads its mods, installs its loader if needed and
     * returns what to launch. Call from a background thread.
     */
    public static Prepared prepare(Path pack, String type, String displayName, PackInfo info,
                                   LauncherSettings settings, LoaderService loaders, LaunchService launch,
                                   Consumer<String> status, Consumer<String> log, Consumer<DownloadTask> onTask)
            throws IOException {
        Path mcDir = Path.of(settings.minecraftDirectory);
        Path gameDir = "folder".equals(type) ? pack : mcDir.resolve("instances").resolve(safeName(displayName));
        Files.createDirectories(gameDir);

        String warning = null;
        if (!"folder".equals(type)) {
            warning = buildInstance(pack, gameDir, launch.getDownloadManager(), settings.concurrentDownloads, status, onTask);
        }

        if (info == null || info.loader() == null) {
            // Vanilla pack: no loader, nothing else to install.
            return new Prepared(gameDir, info == null ? null : info.mcVersion(), false, warning);
        }

        String id = findInstalledId(info, mcDir);
        if (id == null) {
            say(status, "Installing " + info.loader().displayName() + " for " + info.mcVersion());
            LoaderVersion lv = resolveLoaderVersion(info, loaders);
            id = loaders.install(info.loader(), info.mcVersion(), lv, settings, status, log, onTask).join();
        }
        return new Prepared(gameDir, id, true, warning);
    }

    /** The loader's version id if it is already installed under versions/, else null. */
    static String findInstalledId(PackInfo info, Path mcDir) throws IOException {
        Path versions = mcDir.resolve("versions");
        if (!Files.isDirectory(versions)) return null;
        String lv = info.loaderVersion();
        List<String> candidates = new ArrayList<>();
        switch (info.loader()) {
            case FABRIC -> candidates.add("fabric-loader-" + lv + "-" + info.mcVersion());
            case QUILT -> candidates.add("quilt-loader-" + lv + "-" + info.mcVersion());
            case NEOFORGE -> candidates.add("neoforge-" + lv);
            case FORGE -> { candidates.add(info.mcVersion() + "-forge-" + lv); candidates.add("forge-" + info.mcVersion() + "-" + lv); }
        }
        for (String c : candidates) {
            if (Files.isRegularFile(versions.resolve(c).resolve(c + ".json"))) return c;
        }
        return null;
    }

    private static LoaderVersion resolveLoaderVersion(PackInfo info, LoaderService loaders) {
        String v = info.loaderVersion();
        String id = info.loader() == ModLoader.FORGE && !v.startsWith(info.mcVersion() + "-") ? info.mcVersion() + "-" + v : v;
        return new LoaderVersion(id, v, false);
    }

    /** Extracts the pack's overrides and downloads its mods into {@code gameDir}. Returns a warning or null. */
    private static String buildInstance(Path pack, Path gameDir, DownloadManager dm, int concurrency,
                                        Consumer<String> status, Consumer<DownloadTask> onTask) throws IOException {
        String stamp = pack.toFile().lastModified() + ":" + Files.size(pack);
        Path marker = gameDir.resolve(MARKER);
        if (Files.isRegularFile(marker) && stamp.equals(Files.readString(marker, StandardCharsets.UTF_8).trim())
                && Files.isDirectory(gameDir.resolve("mods"))) {
            return null;   // already built from this exact pack file
        }

        String warning = null;
        try (ZipFile zf = new ZipFile(pack.toFile())) {
            JsonObject mr = readJson(zf, "modrinth.index.json");
            JsonObject cf = mr == null ? readJson(zf, "manifest.json") : null;

            say(status, "Unpacking " + pack.getFileName());
            String[] prefixes = mr != null ? new String[]{"overrides/", "client-overrides/"}
                    : new String[]{(cf != null && cf.has("overrides") ? cf.get("overrides").getAsString() : "overrides") + "/"};
            extractOverrides(zf, gameDir, prefixes);

            if (mr != null) {
                List<DownloadManager.PendingDownload> pending = new ArrayList<>();
                JsonArray files = mr.has("files") ? mr.getAsJsonArray("files") : new JsonArray();
                for (JsonElement el : files) {
                    JsonObject f = el.getAsJsonObject();
                    if (f.has("env") && f.get("env").isJsonObject()) {
                        JsonObject env = f.getAsJsonObject("env");
                        if (env.has("client") && "unsupported".equals(env.get("client").getAsString())) continue;
                    }
                    if (!f.has("path") || !f.has("downloads") || f.getAsJsonArray("downloads").isEmpty()) continue;
                    Path target = safeResolve(gameDir, f.get("path").getAsString());
                    if (target == null) continue;   // path tried to escape the game folder
                    String sha1 = f.has("hashes") && f.getAsJsonObject("hashes").has("sha1")
                            ? f.getAsJsonObject("hashes").get("sha1").getAsString() : null;
                    long size = f.has("fileSize") ? f.get("fileSize").getAsLong() : 0L;
                    Files.createDirectories(target.getParent());
                    pending.add(new DownloadManager.PendingDownload(target.getFileName().toString(),
                            f.getAsJsonArray("downloads").get(0).getAsString(), target, sha1, size));
                }
                if (!pending.isEmpty()) {
                    say(status, "Downloading " + pending.size() + " pack files");
                    List<DownloadTask> tasks = new CopyOnWriteArrayList<>();
                    dm.downloadAll(pending, Math.max(1, concurrency), t -> { tasks.add(t); if (onTask != null) onTask.accept(t); }).join();
                    int failed = 0;
                    String firstError = null;
                    for (DownloadTask t : tasks) {
                        if (t.getStatus() == DownloadTask.Status.FAILED) {
                            failed++;
                            if (firstError == null) firstError = t.getErrorMessage();
                        }
                    }
                    if (failed > 0) {
                        throw new IOException(failed + " of " + pending.size() + " pack files failed to download"
                                + (firstError != null ? ": " + firstError : "") + ". Check your connection and try again.");
                    }
                }
            } else if (cf != null && cf.has("files") && !cf.getAsJsonArray("files").isEmpty()) {
                warning = "This CurseForge pack lists " + cf.getAsJsonArray("files").size()
                        + " mods that the launcher cannot download by itself. Use a Modrinth (.mrpack) export, "
                        + "or an extracted pack folder that already contains its mods.";
            }
        }
        Files.writeString(marker, stamp, StandardCharsets.UTF_8);
        return warning;
    }

    private static void extractOverrides(ZipFile zf, Path gameDir, String[] prefixes) throws IOException {
        Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (e.isDirectory()) continue;
            String name = e.getName().replace('\\', '/');
            for (String p : prefixes) {
                if (!name.startsWith(p)) continue;
                Path target = safeResolve(gameDir, name.substring(p.length()));
                if (target == null) break;
                Files.createDirectories(target.getParent());
                try (InputStream in = zf.getInputStream(e)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                break;
            }
        }
    }

    /** Resolves a pack-supplied relative path inside {@code root}; null if it would leave it. */
    static Path safeResolve(Path root, String relative) {
        if (relative == null || relative.isBlank()) return null;
        Path base = root.toAbsolutePath().normalize();
        Path p = base.resolve(relative).normalize();
        return p.startsWith(base) && !p.equals(base) ? p : null;
    }

    static String safeName(String s) {
        String n = s.replaceAll("[^A-Za-z0-9._\\- ]", "_").trim();
        return n.isEmpty() ? "pack" : n;
    }

    private static void say(Consumer<String> status, String msg) {
        AppLogger.get().info(TAG, msg);
        if (status != null) status.accept(msg);
    }
}
