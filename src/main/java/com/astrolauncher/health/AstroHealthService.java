package com.astrolauncher.health;

import com.astrolauncher.javamgmt.JavaDetectionService;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.minecraft.RuleEvaluator;
import com.astrolauncher.model.InstalledMod;
import com.astrolauncher.model.JavaInstallation;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionDetail;
import com.astrolauncher.mods.ModManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Astro Health: a read-only diagnostic sweep over the current installation. Every check here
 * either measures something real on disk/JVM or explicitly says it couldn't (there is no
 * simulated or hard-coded "all good" result).
 *
 * This class never modifies anything - it only reports. Callers decide what, if anything, to
 * do with a FAIL/WARN (e.g. the Java management screens already require explicit user
 * confirmation before changing a Java configuration; this service does not bypass that).
 */
public class AstroHealthService {

    private static final String TAG = "AstroHealth";
    private static final long LOW_DISK_WARN_BYTES = 2L * 1024 * 1024 * 1024;   // 2 GB
    private static final long LOW_DISK_FAIL_BYTES = 300L * 1024 * 1024;        // 300 MB

    private final JavaDetectionService javaDetectionService;

    public AstroHealthService() {
        this(new JavaDetectionService());
    }

    public AstroHealthService(JavaDetectionService javaDetectionService) {
        this.javaDetectionService = javaDetectionService;
    }

    /**
     * Runs every check that doesn't require a specific selected version (settings file,
     * disk space, Java availability, mods folder sanity). Safe to call at any time, including
     * before anything has ever been launched.
     */
    public List<HealthCheckResult> runGeneralChecks(LauncherSettings settings) {
        List<HealthCheckResult> results = new ArrayList<>();
        results.add(checkSettings(settings));
        results.add(checkMinecraftDirectory(settings));
        results.add(checkDiskSpace(settings));
        results.add(checkJavaAvailable(settings));
        results.add(checkMods(settings));
        return results;
    }

    /**
     * Runs the checks that need a resolved version (installation integrity, libraries, Java
     * compatibility for that specific version). Pass the same {@link VersionDetail} that
     * {@code LaunchService}/{@code VersionManifestService} would use to launch it.
     */
    public List<HealthCheckResult> runVersionChecks(LauncherSettings settings, VersionDetail detail) {
        List<HealthCheckResult> results = new ArrayList<>();
        if (detail == null) {
            results.add(HealthCheckResult.info("version.selected", "Minecraft version",
                    "No version selected to check yet."));
            return results;
        }
        Path minecraftDir = safePath(settings.minecraftDirectory);
        results.add(checkVersionFiles(minecraftDir, detail));
        results.add(checkLibraries(minecraftDir, detail));
        results.add(checkJavaCompatibility(settings, detail));
        return results;
    }

    /** Convenience: both general and version-specific checks in one ordered list, worst-first. */
    public List<HealthCheckResult> runAll(LauncherSettings settings, VersionDetail detail) {
        List<HealthCheckResult> all = new ArrayList<>();
        all.addAll(runGeneralChecks(settings));
        all.addAll(runVersionChecks(settings, detail));
        all.sort((a, b) -> a.status.ordinal() - b.status.ordinal());
        return all;
    }

    // ───────────────────────────── individual checks ─────────────────────────────

    private HealthCheckResult checkSettings(LauncherSettings settings) {
        if (settings == null) {
            return HealthCheckResult.fail("config.load", "Configuration",
                    "Settings could not be loaded.",
                    "Restart Astro Launcher. If this keeps happening, your settings.json may be corrupted "
                            + "and may need to be reset from the Settings page.");
        }
        if (settings.minecraftDirectory == null || settings.minecraftDirectory.isBlank()) {
            return HealthCheckResult.fail("config.gamedir", "Configuration",
                    "No game directory is configured.",
                    "Open Settings and set a game directory, or restart the launcher to let it pick a default one.");
        }
        return HealthCheckResult.pass("config.load", "Configuration", "Settings loaded and look valid.");
    }

    private HealthCheckResult checkMinecraftDirectory(LauncherSettings settings) {
        Path dir = safePath(settings.minecraftDirectory);
        if (dir == null) {
            return HealthCheckResult.info("install.directory", "Game directory", "Not configured yet.");
        }
        if (!Files.isDirectory(dir)) {
            return HealthCheckResult.warn("install.directory", "Game directory",
                    "The configured game directory doesn't exist yet: " + dir,
                    "It will be created automatically the next time you install or launch a version. "
                            + "If you expected existing files here, double-check the path in Settings.");
        }
        if (!Files.isWritable(dir)) {
            return HealthCheckResult.fail("install.directory", "Game directory",
                    "The game directory exists but isn't writable: " + dir,
                    "Fix the folder's permissions, or choose a different game directory in Settings.");
        }
        return HealthCheckResult.pass("install.directory", "Game directory", "Found and writable: " + dir);
    }

    private HealthCheckResult checkDiskSpace(LauncherSettings settings) {
        Path dir = safePath(settings.minecraftDirectory);
        Path probe = (dir != null && Files.exists(dir)) ? dir : Path.of(System.getProperty("user.home", "."));
        try {
            long usable = Files.getFileStore(probe).getUsableSpace();
            String human = humanBytes(usable);
            if (usable < LOW_DISK_FAIL_BYTES) {
                return HealthCheckResult.fail("disk.space", "Disk space",
                        "Only " + human + " free. Installs and updates will likely fail.",
                        "Free up space on this drive, or point the game directory (Settings) at a drive with more room.");
            }
            if (usable < LOW_DISK_WARN_BYTES) {
                return HealthCheckResult.warn("disk.space", "Disk space",
                        "Only " + human + " free. Large modpacks or updates may not fit.",
                        "Consider freeing up space before installing anything large.");
            }
            return HealthCheckResult.pass("disk.space", "Disk space", human + " free.");
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not read free disk space for " + probe + ": " + e.getMessage());
            return HealthCheckResult.info("disk.space", "Disk space", "Could not be determined (" + e.getMessage() + ").");
        }
    }

    private HealthCheckResult checkJavaAvailable(LauncherSettings settings) {
        List<JavaInstallation> installs;
        try {
            installs = javaDetectionService.detectAll();
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Java detection threw: " + e.getMessage());
            return HealthCheckResult.fail("java.detected", "Java installations",
                    "Java detection failed: " + e.getMessage(),
                    "Try again, or set a Java path manually in Settings.");
        }
        if (installs.isEmpty()) {
            return HealthCheckResult.fail("java.detected", "Java installations",
                    "No Java installation was found on this system.",
                    "Install a JDK (Java 21 is required for current Minecraft versions; older versions "
                            + "may need Java 8 or 17) and relaunch Astro Launcher.");
        }
        if (settings.javaPath != null && !settings.javaPath.isBlank()) {
            boolean stillExists = installs.stream().anyMatch(j -> j.path.equals(settings.javaPath));
            if (!stillExists) {
                return HealthCheckResult.warn("java.detected", "Java installations",
                        "Your configured Java path no longer matches a detected installation: " + settings.javaPath,
                        "Pick a Java installation again in Settings, or clear the override to let Astro auto-select one.");
            }
        }
        return HealthCheckResult.pass("java.detected", "Java installations",
                installs.size() + " Java installation(s) detected.");
    }

    private HealthCheckResult checkMods(LauncherSettings settings) {
        Path modsDir = safePath(settings.minecraftDirectory);
        if (modsDir == null) {
            return HealthCheckResult.info("mods.folder", "Mods", "No game directory configured yet.");
        }
        Path mods = modsDir.resolve("mods");
        if (!Files.isDirectory(mods)) {
            return HealthCheckResult.info("mods.folder", "Mods", "No mods folder yet (no mods installed).");
        }
        try {
            List<InstalledMod> scanned = new ArrayList<>();
            try (var stream = Files.list(mods)) {
                stream.filter(p -> p.toString().endsWith(".jar") || p.toString().endsWith(".jar.disabled"))
                        .forEach(p -> scanned.add(new InstalledMod(p.getFileName().toString(), p,
                                !p.toString().endsWith(".disabled"), p.toFile().length())));
            }
            long zeroByte = scanned.stream().filter(m -> m.fileSizeBytes == 0).count();
            if (zeroByte > 0) {
                return HealthCheckResult.warn("mods.folder", "Mods",
                        zeroByte + " of " + scanned.size() + " mod file(s) are 0 bytes (likely a failed or interrupted download).",
                        "Remove or re-download the affected mod(s) from the Mods page.");
            }
            long disabled = scanned.stream().filter(m -> !m.enabled).count();
            return HealthCheckResult.pass("mods.folder", "Mods",
                    scanned.size() + " mod file(s) found" + (disabled > 0 ? " (" + disabled + " disabled)." : "."));
        } catch (IOException e) {
            return HealthCheckResult.info("mods.folder", "Mods", "Could not scan mods folder: " + e.getMessage());
        }
    }

    private HealthCheckResult checkVersionFiles(Path minecraftDir, VersionDetail detail) {
        if (minecraftDir == null) {
            return HealthCheckResult.info("install.integrity", "Installation integrity", "No game directory configured yet.");
        }
        Path versionDir = minecraftDir.resolve("versions").resolve(detail.id);
        Path json = versionDir.resolve(detail.id + ".json");
        Path jar = versionDir.resolve(detail.id + ".jar");
        boolean hasServerJarOnly = detail.downloads == null || detail.downloads.client == null;
        List<String> missing = new ArrayList<>();
        if (!Files.isRegularFile(json)) missing.add(json.getFileName().toString());
        if (!hasServerJarOnly && (!Files.isRegularFile(jar) || sizeOf(jar) == 0)) missing.add(jar.getFileName().toString());
        if (!missing.isEmpty()) {
            return HealthCheckResult.fail("install.integrity", "Installation integrity",
                    "Minecraft " + detail.id + " is missing or incomplete: " + String.join(", ", missing),
                    "Reinstall this version from the Play page; Astro will re-download whatever's missing.");
        }
        return HealthCheckResult.pass("install.integrity", "Installation integrity",
                "Minecraft " + detail.id + "'s core files are present.");
    }

    private HealthCheckResult checkLibraries(Path minecraftDir, VersionDetail detail) {
        if (minecraftDir == null || detail.libraries == null) {
            return HealthCheckResult.info("install.libraries", "Libraries", "Nothing to check yet.");
        }
        Path librariesDir = minecraftDir.resolve("libraries");
        int expected = 0, present = 0;
        List<String> missingNames = new ArrayList<>();
        for (VersionDetail.Library lib : detail.libraries) {
            if (lib.rules != null && !RuleEvaluator.librariesRulesAllow(lib.rules)) continue; // not needed on this OS
            if (lib.downloads == null || lib.downloads.artifact == null || lib.downloads.artifact.path == null) continue;
            expected++;
            Path libPath = librariesDir.resolve(lib.downloads.artifact.path);
            if (Files.isRegularFile(libPath) && sizeOf(libPath) > 0) {
                present++;
            } else if (missingNames.size() < 5) {
                missingNames.add(lib.name != null ? lib.name : lib.downloads.artifact.path);
            }
        }
        if (expected == 0) {
            return HealthCheckResult.info("install.libraries", "Libraries", "This version lists no standard libraries to check.");
        }
        int missingCount = expected - present;
        if (missingCount == 0) {
            return HealthCheckResult.pass("install.libraries", "Libraries", "All " + expected + " required libraries are present.");
        }
        String sample = String.join(", ", missingNames) + (missingCount > missingNames.size() ? ", ..." : "");
        HealthStatus status = missingCount > expected / 2 ? HealthStatus.FAIL : HealthStatus.WARN;
        return new HealthCheckResult("install.libraries", "Libraries", status,
                missingCount + " of " + expected + " required libraries are missing (e.g. " + sample + ").",
                "Reinstall or repair this version from the Play page to re-download the missing libraries.");
    }

    private HealthCheckResult checkJavaCompatibility(LauncherSettings settings, VersionDetail detail) {
        int required = (detail.javaVersion != null && detail.javaVersion.majorVersion > 0)
                ? detail.javaVersion.majorVersion : 8;
        List<JavaInstallation> installs;
        try {
            installs = javaDetectionService.detectAll();
        } catch (Exception e) {
            return HealthCheckResult.info("java.compatible", "Java compatibility", "Could not be checked: " + e.getMessage());
        }
        JavaInstallation chosen = null;
        if (settings.javaPath != null && !settings.javaPath.isBlank()) {
            chosen = installs.stream().filter(j -> j.path.equals(settings.javaPath)).findFirst().orElse(null);
        }
        if (chosen == null) {
            chosen = javaDetectionService.selectBestFor(required, installs);
        }
        if (chosen == null) {
            return HealthCheckResult.fail("java.compatible", "Java compatibility",
                    "Minecraft " + detail.id + " needs Java " + required + "+, and no suitable Java was found.",
                    "Install a Java " + required + " or newer JDK/JRE.");
        }
        if (chosen.majorVersion < required) {
            return HealthCheckResult.fail("java.compatible", "Java compatibility",
                    "The selected Java (" + chosen.version + ") is older than the Java " + required
                            + " that Minecraft " + detail.id + " requires.",
                    "Choose a Java " + required + "+ installation in Settings, or install one.");
        }
        return HealthCheckResult.pass("java.compatible", "Java compatibility",
                "Java " + chosen.version + " satisfies Minecraft " + detail.id + "'s Java " + required + "+ requirement.");
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private static Path safePath(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Path.of(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    private static String humanBytes(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1.0) return String.format(Locale.ROOT, "%.1f GB", gb);
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.ROOT, "%.0f MB", mb);
    }
}
