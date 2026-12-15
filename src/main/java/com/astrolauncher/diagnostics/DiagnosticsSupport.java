package com.astrolauncher.diagnostics;

import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionDetail;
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
