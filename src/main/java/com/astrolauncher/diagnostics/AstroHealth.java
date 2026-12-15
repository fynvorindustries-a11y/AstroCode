package com.astrolauncher.diagnostics;

import com.astrolauncher.backup.BackupService;
import com.astrolauncher.minecraft.RuleEvaluator;
import com.astrolauncher.model.manifest.VersionDetail;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Astro Health: checks an installation and explains each result with something the player can do about it.
 * It only reads; it never changes the installation, the Java setting or any file.
 */
public final class AstroHealth {

    private AstroHealth() {}

    public enum Status { OK, WARN, FAIL }

    public record Check(String id, String title, Status status, String detail, String recommendation) {}

    /**
     * @param selectedJavaMajor the Java the launcher would use for this profile (null = none found)
     * @param requiredJavaMajor override for the version's Java requirement; null = read it from the version file
     * @param backups           where backups are stored (null = skip the backup check)
     */
    public record Input(Path minecraftDir, Path gameDir, String versionId, Integer selectedJavaMajor, Integer requiredJavaMajor,
                        int minRamMb, int maxRamMb, long systemRamMb, Path backups) {}

    public static final long DISK_FAIL_BYTES = 500L * 1024 * 1024;
    public static final long DISK_WARN_BYTES = 3L * 1024 * 1024 * 1024;
    private static final Gson GSON = new Gson();

    public static List<Check> run(Input in) {
        List<Check> out = new ArrayList<>();
        VersionDetail detail = null;
        String jsonProblem = null;
        if (in.versionId() != null && in.minecraftDir() != null) {
            Path json = in.minecraftDir().resolve("versions").resolve(in.versionId()).resolve(in.versionId() + ".json");
            if (Files.isRegularFile(json)) {
                try {
                    detail = GSON.fromJson(Files.readString(json, StandardCharsets.UTF_8), VersionDetail.class);
                    if (detail == null) jsonProblem = "The version file is empty.";
                } catch (IOException | RuntimeException e) {
                    jsonProblem = "The version file could not be read: " + e.getMessage();
                }
            }
        }
        out.add(java(in, detail));
        out.add(installation(in, detail, jsonProblem));
        out.add(assets(in, detail));
        out.add(disk(in));
        out.add(memory(in));
        out.add(writable(in));
        out.add(mods(in));
        out.add(backups(in));
        return out;
    }

    /** Worst status of the list (FAIL > WARN > OK). */
    public static Status overall(List<Check> checks) {
        Status s = Status.OK;
        for (Check c : checks) {
            if (c.status() == Status.FAIL) return Status.FAIL;
            if (c.status() == Status.WARN) s = Status.WARN;
        }
        return s;
    }

    public static String toText(List<Check> checks) {
        StringBuilder sb = new StringBuilder("Astro Health report\n===================\n");
        for (Check c : checks) {
            sb.append('[').append(c.status()).append("] ").append(c.title()).append('\n').append("    ").append(c.detail()).append('\n');
            if (c.recommendation() != null && !c.recommendation().isBlank()) sb.append("    What to do: ").append(c.recommendation()).append('\n');
        }
        return Redactor.hidePersonalPaths(sb.toString());
    }

    // ── checks ──────────────────────────────────────────────────────────────────

    private static Check java(Input in, VersionDetail detail) {
        Integer required = in.requiredJavaMajor() != null ? in.requiredJavaMajor()
                : (detail != null && detail.javaVersion != null && detail.javaVersion.majorVersion > 0 ? detail.javaVersion.majorVersion : null);
        Integer sel = in.selectedJavaMajor();
        if (sel == null) {
            return new Check("java", "Java", Status.FAIL, "No Java installation was found for this profile.",
                    required != null ? "Install Java " + required + " (for example from adoptium.net), then reopen the launcher."
                            : "Install a current Java (adoptium.net), then reopen the launcher.");
        }
        if (required == null) {
            return new Check("java", "Java", Status.OK, "Java " + sel + " will be used. The launcher can't tell which version this Minecraft needs until it is installed.", "");
        }
        if (sel < required) {
            return new Check("java", "Java", Status.FAIL, "This version needs Java " + required + " or newer, but Java " + sel + " is selected.",
                    "Install Java " + required + " and select it for this profile, or set Java to Auto-detect.");
        }
        if (required <= 8 && sel >= 17) {
            return new Check("java", "Java", Status.WARN, "This version was made for Java 8; Java " + sel + " is selected. Vanilla usually runs, but older mod loaders and mods often don't.",
                    "If the game fails to start, install Java 8 and select it for this profile.");
        }
        return new Check("java", "Java", Status.OK, "Java " + sel + " is compatible (the version needs Java " + required + " or newer).", "");
    }

    private static Check installation(Input in, VersionDetail detail, String jsonProblem) {
        if (in.versionId() == null || in.minecraftDir() == null) {
            return new Check("install", "Minecraft installation", Status.WARN, "No version is selected.", "Pick a version in the profile.");
        }
        Path vdir = in.minecraftDir().resolve("versions").resolve(in.versionId());
        if (jsonProblem != null) {
            return new Check("install", "Minecraft installation", Status.FAIL, jsonProblem, "Reinstall this version from the profile menu.");
        }
        if (detail == null) {
            return new Check("install", "Minecraft installation", Status.WARN, "Version " + in.versionId() + " is not installed yet.",
                    "It will be downloaded the first time you launch it.");
        }

        List<String> problems = new ArrayList<>();
        VersionDetail parent = loadParent(in, detail);
        Path jar = vdir.resolve(in.versionId() + ".jar");
        boolean jarOk = Files.isRegularFile(jar) && sizeOf(jar) > 0;
        if (!jarOk && detail.inheritsFrom != null) {
            Path pj = in.minecraftDir().resolve("versions").resolve(detail.inheritsFrom).resolve(detail.inheritsFrom + ".jar");
            jarOk = Files.isRegularFile(pj) && sizeOf(pj) > 0;
        }
        if (!jarOk && detail.downloads != null) problems.add("the game jar is missing");

        List<String> missing = new ArrayList<>();
        int total = 0;
        for (VersionDetail d : parent == null ? List.of(detail) : List.of(detail, parent)) {
            if (d.libraries == null) continue;
            for (VersionDetail.Library lib : d.libraries) {
                if (lib.rules != null && !RuleEvaluator.librariesRulesAllow(lib.rules)) continue;
                String rel = libraryPath(lib);
                if (rel == null) continue;
                total++;
                Path p = in.minecraftDir().resolve("libraries").resolve(rel);
                if (!Files.isRegularFile(p) || sizeOf(p) == 0) missing.add(lib.name != null ? lib.name : rel);
            }
        }
        if (!missing.isEmpty()) {
            problems.add(missing.size() + " of " + total + " libraries are missing (" + String.join(", ", missing.subList(0, Math.min(3, missing.size()))) + (missing.size() > 3 ? ", …" : "") + ")");
        }
        if (problems.isEmpty()) {
            return new Check("install", "Minecraft installation", Status.OK, "Version " + in.versionId() + " is installed and its " + total + " libraries are present.", "");
        }
        return new Check("install", "Minecraft installation", Status.WARN, "Version " + in.versionId() + ": " + String.join("; ", problems) + ".",
                "Launch once with an internet connection; missing files are downloaded automatically. If it keeps happening, reinstall the version.");
    }

    private static Check assets(Input in, VersionDetail detail) {
        if (detail == null || in.minecraftDir() == null) return new Check("assets", "Game assets", Status.OK, "Checked after the version is installed.", "");
        String id = detail.assets != null ? detail.assets : (detail.assetIndex != null ? detail.assetIndex.id : null);
        if (id == null) {
            VersionDetail parent = loadParent(in, detail);
            if (parent != null) id = parent.assets != null ? parent.assets : (parent.assetIndex != null ? parent.assetIndex.id : null);
        }
        if (id == null) return new Check("assets", "Game assets", Status.OK, "This version does not list assets.", "");
        Path idx = in.minecraftDir().resolve("assets").resolve("indexes").resolve(id + ".json");
        if (Files.isRegularFile(idx) && sizeOf(idx) > 0) return new Check("assets", "Game assets", Status.OK, "The asset index (" + id + ") is present.", "");
        return new Check("assets", "Game assets", Status.WARN, "The asset index (" + id + ") has not been downloaded yet.",
                "It is downloaded on the first launch; make sure you are online.");
    }

    private static Check disk(Input in) {
        Path dir = in.minecraftDir() != null ? in.minecraftDir() : in.gameDir();
        if (dir == null) return new Check("disk", "Disk space", Status.WARN, "No game folder is set.", "Choose a game folder in Settings.");
        try {
            Path probe = dir;
            while (probe != null && !Files.exists(probe)) probe = probe.getParent();
            if (probe == null) return new Check("disk", "Disk space", Status.WARN, "The drive could not be checked.", "");
            long free = Files.getFileStore(probe).getUsableSpace();
            String gb = String.format(Locale.ROOT, "%.1f GB", free / 1024.0 / 1024 / 1024);
            if (free < DISK_FAIL_BYTES) return new Check("disk", "Disk space", Status.FAIL, "Only " + gb + " is free on the game drive.", "Free some space or move the game folder to another drive (Settings).");
            if (free < DISK_WARN_BYTES) return new Check("disk", "Disk space", Status.WARN, "Only " + gb + " is free on the game drive.", "Modpacks and worlds can need several GB; free up some space soon.");
            return new Check("disk", "Disk space", Status.OK, gb + " free on the game drive.", "");
        } catch (IOException e) {
            return new Check("disk", "Disk space", Status.WARN, "The free space could not be read.", "");
        }
    }

    private static Check memory(Input in) {
        int min = in.minRamMb(), max = in.maxRamMb();
        if (max <= 0) return new Check("memory", "Memory", Status.OK, "Memory is chosen automatically.", "");
        if (min > max) return new Check("memory", "Memory", Status.FAIL, "The minimum memory (" + min + " MB) is higher than the maximum (" + max + " MB).", "Lower the minimum or raise the maximum in Settings or the profile.");
        long sys = in.systemRamMb();
        if (sys > 0 && max > sys * 85 / 100) {
            return new Check("memory", "Memory", Status.WARN, "Minecraft may use " + max + " MB of your " + sys + " MB RAM, which leaves little for Windows and other programs.",
                    "Keep it at about 70% of your RAM or less (" + (sys * 70 / 100) + " MB).");
        }
        if (max < 1024) return new Check("memory", "Memory", Status.WARN, "Only " + max + " MB is allowed, which is too little for most versions.", "Raise it to at least 2048 MB.");
        return new Check("memory", "Memory", Status.OK, max + " MB maximum" + (sys > 0 ? " of " + sys + " MB total" : "") + ".", "");
    }

    private static Check writable(Input in) {
        List<String> bad = new ArrayList<>();
        for (Path p : new Path[] { in.minecraftDir(), in.gameDir() }) {
            if (p == null) continue;
            Path probe = p;
            while (probe != null && !Files.exists(probe)) probe = probe.getParent();
            if (probe == null || !Files.isWritable(probe)) bad.add(p.toString());
        }
        if (bad.isEmpty()) return new Check("writable", "Folder permissions", Status.OK, "The game folders can be written to.", "");
        return new Check("writable", "Folder permissions", Status.FAIL, "The launcher can't write to: " + String.join(", ", bad) + ".",
                "Choose a folder you own (not Program Files), or fix the folder's permissions.");
    }

    private static final Pattern VERSION_SUFFIX = Pattern.compile("^(.+?)[-_+ ]v?\\d.*$");

    private static Check mods(Input in) {
        Path gd = in.gameDir() != null ? in.gameDir() : in.minecraftDir();
        if (gd == null) return new Check("mods", "Mods", Status.OK, "No game folder is set.", "");
        Path mods = gd.resolve("mods");
        if (!Files.isDirectory(mods)) return new Check("mods", "Mods", Status.OK, "No mods folder (vanilla).", "");
        List<Path> jars = new ArrayList<>();
        int disabled = 0;
        try (Stream<Path> s = Files.list(mods)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (n.endsWith(".jar")) jars.add(p);
                else if (n.endsWith(".jar.disabled")) disabled++;
            }
        } catch (IOException e) {
            return new Check("mods", "Mods", Status.WARN, "The mods folder could not be read.", "");
        }
        if (jars.isEmpty()) return new Check("mods", "Mods", Status.OK, "No mods installed" + (disabled > 0 ? " (" + disabled + " disabled)" : "") + ".", "");

        List<String> issues = new ArrayList<>();
        List<String> empty = new ArrayList<>();
        Map<String, List<String>> byBase = new HashMap<>();
        for (Path j : jars) {
            String file = j.getFileName().toString();
            if (sizeOf(j) == 0) empty.add(file);
            Matcher m = VERSION_SUFFIX.matcher(file.substring(0, file.length() - 4));
            String base = (m.matches() ? m.group(1) : file.substring(0, file.length() - 4)).toLowerCase(Locale.ROOT);
            byBase.computeIfAbsent(base, k -> new ArrayList<>()).add(file);
        }
        Status st = Status.OK;
        if (!empty.isEmpty()) { issues.add("empty (broken) files: " + String.join(", ", empty)); st = Status.FAIL; }
        for (List<String> group : byBase.values()) {
            if (group.size() > 1) { issues.add("possible duplicates: " + String.join(" and ", group)); if (st == Status.OK) st = Status.WARN; }
        }
        String vid = in.versionId() == null ? "" : in.versionId().toLowerCase(Locale.ROOT);
        boolean hasLoader = vid.contains("fabric") || vid.contains("forge") || vid.contains("quilt") || vid.contains("neoforge") || vid.contains("liteloader");
        if (!hasLoader && in.versionId() != null) {
            issues.add("this profile has no mod loader, so the " + jars.size() + " mods will be ignored");
            if (st == Status.OK) st = Status.WARN;
        }
        if (issues.isEmpty()) return new Check("mods", "Mods", Status.OK, jars.size() + " mods found" + (disabled > 0 ? ", " + disabled + " disabled" : "") + ".", "");
        String rec = !hasLoader ? "Install Fabric, Forge, Quilt or NeoForge for this version, or remove the mods."
                : !empty.isEmpty() ? "Delete the empty files and download those mods again."
                : "Keep only the newest copy of each mod.";
        return new Check("mods", "Mods", st, String.join("; ", issues) + ".", rec);
    }

    private static Check backups(Input in) {
        Path gd = in.gameDir() != null ? in.gameDir() : in.minecraftDir();
        if (gd == null || in.backups() == null) return new Check("backups", "World backups", Status.OK, "Backups are not set up.", "");
        Path saves = gd.resolve("saves");
        int worlds = 0;
        if (Files.isDirectory(saves)) {
            try (Stream<Path> s = Files.list(saves)) {
                worlds = (int) s.filter(p -> Files.isRegularFile(p.resolve("level.dat"))).count();
            } catch (IOException ignored) { }
        }
        if (worlds == 0) return new Check("backups", "World backups", Status.OK, "No worlds to back up yet.", "");
        BackupService.Info last = new BackupService(in.backups()).latest();
        if (last == null) return new Check("backups", "World backups", Status.WARN, worlds + " world" + (worlds == 1 ? " has" : "s have") + " never been backed up.",
                "Turn on automatic backups in Settings, or use Back up now.");
        long days = Duration.between(last.created(), Instant.now()).toDays();
        if (days >= 14) return new Check("backups", "World backups", Status.WARN, "The newest backup is " + days + " days old.", "Back up now, or turn on automatic backups in Settings.");
        return new Check("backups", "World backups", Status.OK, "Newest backup: " + (days == 0 ? "today" : days + " day" + (days == 1 ? "" : "s") + " ago") + ".", "");
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    private static VersionDetail loadParent(Input in, VersionDetail d) {
        if (d == null || d.inheritsFrom == null || in.minecraftDir() == null) return null;
        Path pj = in.minecraftDir().resolve("versions").resolve(d.inheritsFrom).resolve(d.inheritsFrom + ".json");
        try {
            return Files.isRegularFile(pj) ? GSON.fromJson(Files.readString(pj, StandardCharsets.UTF_8), VersionDetail.class) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Where a library jar lives under libraries/, or null for entries that have no downloadable jar (native-only). */
    static String libraryPath(VersionDetail.Library lib) {
        if (lib.downloads != null && lib.downloads.artifact != null && lib.downloads.artifact.path != null) return lib.downloads.artifact.path;
        if (lib.downloads != null && lib.downloads.artifact == null && lib.downloads.classifiers != null) return null; // natives only
        if (lib.name == null) return null;
        String[] p = lib.name.split(":");
        if (p.length < 3) return null;
        String classifier = p.length > 3 ? "-" + p[3] : "";
        String ext = "jar";
        String ver = p[2];
        if (ver.contains("@")) { ext = ver.substring(ver.indexOf('@') + 1); ver = ver.substring(0, ver.indexOf('@')); }
        return p[0].replace('.', '/') + "/" + p[1] + "/" + ver + "/" + p[1] + "-" + ver + classifier + "." + ext;
    }

    private static long sizeOf(Path p) {
        try { return Files.size(p); } catch (IOException e) { return -1; }
    }
}
