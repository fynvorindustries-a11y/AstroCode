package com.astrolauncher.diagnostics;

<<<<<<< HEAD
import com.astrolauncher.model.JavaInstallation;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionDetail;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.util.MemoryAdvisor;
=======
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionDetail;
>>>>>>> origin/main
import com.astrolauncher.util.PathResolver;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Small lookups shared by crash analysis, Astro Health and backups. Read-only. */
public final class DiagnosticsSupport {

    private DiagnosticsSupport() {}

    private static final Gson GSON = new Gson();

    public static Path minecraftDir(LauncherSettings s) {
        return s.minecraftDirectory == null || s.minecraftDirectory.isBlank() ? null : Path.of(s.minecraftDirectory);
    }

    public static Path savesDir(LauncherSettings s) {
        Path mc = minecraftDir(s);
        return mc == null ? null : mc.resolve("saves");
    }

    public static Path backupRoot(LauncherSettings s) {
        if (s.backupDirectory != null && !s.backupDirectory.isBlank()) return Path.of(s.backupDirectory);
        return PathResolver.launcherDataDir().resolve("backups");
    }

<<<<<<< HEAD
    /**
     * Runs Astro Health exactly the way Settings does: same Java-detection fallback, same inputs. Callers that
     * show the result in a different shell (Labs' own panel, for instance) should use this instead of
     * rebuilding the {@link AstroHealth.Input} themselves, so the two places can never silently disagree about
     * what "healthy" means. Safe to call off the UI thread; does not touch the UI itself.
     */
    public static List<AstroHealth.Check> runHealthCheck(AppContext ctx) {
        LauncherSettings settings = ctx.settings;
        Path mc = minecraftDir(settings);
        String versionId = settings.defaultVersionId;
        Integer required = requiredJava(mc, versionId);
        // Prefer a Java that satisfies the version; if there is none, still report the best one that exists
        // so the result says "Java 17 is installed but this needs 21" instead of "no Java".
        JavaInstallation j = ctx.launchService.findJava(settings, required == null ? 8 : required);
        if (j == null) j = ctx.launchService.findJava(settings, 1);
        return AstroHealth.run(new AstroHealth.Input(mc, mc, versionId, j == null ? null : j.majorVersion, required,
                0, settings.maxRamMb, MemoryAdvisor.totalSystemMb(), backupRoot(settings)));
    }

=======
>>>>>>> origin/main
    /** Java major version the version file asks for (follows inheritsFrom, e.g. Fabric -> vanilla), or null if unknown. */
    public static Integer requiredJava(Path minecraftDir, String versionId) {
        String id = versionId;
        for (int hop = 0; hop < 3 && id != null && minecraftDir != null; hop++) {
            Path json = minecraftDir.resolve("versions").resolve(id).resolve(id + ".json");
            if (!Files.isRegularFile(json)) return null;
            try {
                VersionDetail d = GSON.fromJson(Files.readString(json, StandardCharsets.UTF_8), VersionDetail.class);
                if (d == null) return null;
                if (d.javaVersion != null && d.javaVersion.majorVersion > 0) return d.javaVersion.majorVersion;
                id = d.inheritsFrom;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    /** "fabric", "forge", "neoforge", "quilt" or "vanilla", guessed from the version id. */
    public static String loaderOf(String versionId) {
        if (versionId == null) return "vanilla";
        String v = versionId.toLowerCase(Locale.ROOT);
        if (v.contains("neoforge")) return "neoforge";
        if (v.contains("fabric")) return "fabric";
        if (v.contains("quilt")) return "quilt";
        if (v.contains("forge")) return "forge";
        return "vanilla";
    }

<<<<<<< HEAD
    /** Version ids with a real {@code <id>/<id>.json} in {@code <minecraftDir>/versions} \u2014 stray or
     *  half-installed folders without that file are not counted as installed. */
    public static List<String> installedVersionIds(Path minecraftDir) {
        List<String> out = new ArrayList<>();
        if (minecraftDir == null) return out;
        Path versions = minecraftDir.resolve("versions");
        if (!Files.isDirectory(versions)) return out;
        try (Stream<Path> s = Files.list(versions)) {
            for (Path dir : s.filter(Files::isDirectory).toList()) {
                String id = dir.getFileName().toString();
                if (Files.isRegularFile(dir.resolve(id + ".json"))) out.add(id);
            }
        } catch (IOException ignored) { }
        return out;
    }

    /** How many screenshots are in {@code <minecraftDir>/screenshots}. */
    public static int screenshotCount(Path minecraftDir) {
        if (minecraftDir == null) return 0;
        Path dir = minecraftDir.resolve("screenshots");
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> s = Files.list(dir)) {
            return (int) s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return Files.isRegularFile(p) && (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"));
            }).count();
        } catch (IOException e) {
            return 0;
        }
    }

=======
>>>>>>> origin/main
    /** File names in the mods folder (for crash reports). */
    public static List<String> modFiles(Path gameDir) {
        List<String> out = new ArrayList<>();
        if (gameDir == null) return out;
        Path mods = gameDir.resolve("mods");
        if (!Files.isDirectory(mods)) return out;
        try (Stream<Path> s = Files.list(mods)) {
            s.map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".jar")).sorted().forEach(out::add);
        } catch (IOException ignored) { }
        return out;
    }
}
