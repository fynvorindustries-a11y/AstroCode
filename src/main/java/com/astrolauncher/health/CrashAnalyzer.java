package com.astrolauncher.health;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.InstalledMod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Astro Crash Analyzer: looks at the tail of Minecraft's output (and/or a saved crash-report
 * file) and tries to explain, in plain language, why the game stopped.
 *
 * This is pattern matching against known error signatures, not a debugger attached to the
 * JVM - it can be wrong, and it says so (see {@link CrashFinding.Confidence}) rather than
 * asserting a cause it can't actually establish. When nothing matches, it says that plainly
 * instead of inventing an explanation.
 */
public class CrashAnalyzer {

    private static final String TAG = "CrashAnalyzer";
    private static final int MAX_EXCERPT_LINES = 400;

    /**
     * Finds the most recently modified {@code crash-<timestamp>-client.txt} under
     * {@code <gameDir>/crash-reports/}. Returns null if the folder or no report exists.
     */
    public Path findLatestCrashReport(Path gameDir) {
        if (gameDir == null) return null;
        Path dir = gameDir.resolve("crash-reports");
        if (!Files.isDirectory(dir)) return null;
        try (var stream = Files.list(dir)) {
            return stream.filter(p -> p.toString().endsWith(".txt"))
                    .max(Comparator.comparingLong(CrashAnalyzer::lastModifiedSafe))
                    .orElse(null);
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not list crash-reports: " + e.getMessage());
            return null;
        }
    }

    /** Reads a crash report file and analyzes it. Returns null if the file can't be read. */
    public CrashAnalysisResult analyzeFile(Path crashReportFile, List<InstalledMod> installedMods) {
        if (crashReportFile == null) return null;
        try {
            List<String> lines = Files.readAllLines(crashReportFile, StandardCharsets.UTF_8);
            return analyze(lines, null, null, installedMods, crashReportFile.toString());
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not read crash report " + crashReportFile + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Analyzes a captured tail of live game output (what {@code MinecraftLauncher}'s
     * {@code onOutputLine} callback collected) after a non-zero exit.
     */
    public CrashAnalysisResult analyzeExitFailure(List<String> capturedOutput, String versionId, Integer exitCode,
                                                   List<InstalledMod> installedMods) {
        return analyze(capturedOutput, versionId, exitCode, installedMods, "live game output");
    }

    private CrashAnalysisResult analyze(List<String> allLines, String versionId, Integer exitCode,
                                         List<InstalledMod> installedMods, String sourceDescription) {
        List<String> lines = allLines == null ? List.of() : allLines;
        List<String> excerpt = lines.size() > MAX_EXCERPT_LINES
                ? lines.subList(lines.size() - MAX_EXCERPT_LINES, lines.size())
                : lines;

        List<CrashFinding> findings = new ArrayList<>();
        Set<String> suspectedMods = new LinkedHashSet<>();

        for (String rawLine : excerpt) {
            String line = rawLine == null ? "" : rawLine;
            matchSignatures(line, findings);
            if (installedMods != null) matchMods(line, installedMods, suspectedMods);
        }

        dedupeByCause(findings);
        findings.sort(Comparator.comparing((CrashFinding f) -> f.confidence == CrashFinding.Confidence.LIKELY ? 0 : 1));

        return new CrashAnalysisResult(versionId, exitCode, findings, new ArrayList<>(suspectedMods),
                sourceDescription, excerpt);
    }

    // ───────────────────────────── signature library ─────────────────────────────
    // Each pattern below corresponds to an error signature that's common enough in Minecraft/JVM
    // crash output to be worth naming specifically. This list is deliberately not exhaustive;
    // anything not covered here simply produces no finding rather than a guess.

    private static final Pattern OOM = Pattern.compile("java\\.lang\\.OutOfMemoryError");
    private static final Pattern HEAP_RESERVE = Pattern.compile("Could not reserve enough space for.*object heap", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLASS_VERSION = Pattern.compile(
            "UnsupportedClassVersionError.*class file version (\\d+)\\.");
    private static final Pattern JNI_ERROR = Pattern.compile("A JNI error has occurred");
    private static final Pattern NO_CLASS_DEF = Pattern.compile("NoClassDefFoundError:\\s*(\\S+)");
    private static final Pattern CLASS_NOT_FOUND = Pattern.compile("ClassNotFoundException:\\s*(\\S+)");
    private static final Pattern MIXIN_APPLY_FAILED = Pattern.compile("Mixin apply (for mod )?(\\S+) (to \\S+ )?failed|MixinApplicatorStandard", Pattern.CASE_INSENSITIVE);
    private static final Pattern MIXIN_TARGET = Pattern.compile("targets?\\s+([\\w./$]+)\\s+but");
    private static final Pattern MOD_DUPLICATE = Pattern.compile("Duplicate mod(s)? (found|detected)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MOD_RESOLUTION = Pattern.compile("Incompatible mod set|mod resolution failed|requires \\{([^}]+)\\}", Pattern.CASE_INSENSITIVE);
    // Deliberately NOT just "LWJGL" - that name appears in ordinary startup logging
    // ("Backend library: LWJGL version ...") on every successful launch, not just failures.
    private static final Pattern GL_ERROR = Pattern.compile(
            "OpenGL (error|Error)|GLException|LWJGL.*(?:Exception|Error|failed to)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CORRUPT_JAR = Pattern.compile("ZipException|zip file is corrupt|invalid (LOC|CEN) header");
    private static final Pattern ADDRESS_IN_USE = Pattern.compile("Address already in use");
    private static final Pattern STACK_OVERFLOW = Pattern.compile("java\\.lang\\.StackOverflowError");
    private static final Pattern CRASH_HEADER = Pattern.compile("^---- Minecraft Crash Report ----");

    private void matchSignatures(String line, List<CrashFinding> findings) {
        Matcher m;

        if (OOM.matcher(line).find()) {
            findings.add(new CrashFinding("Out of memory",
                    "The JVM ran out of heap memory while the game was running.",
                    "Increase the instance's allocated RAM in its Java settings, or reduce mods/render "
                            + "distance/resource pack size.",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if (HEAP_RESERVE.matcher(line).find()) {
            findings.add(new CrashFinding("Requested memory too high for this system",
                    "Java couldn't reserve the requested heap size at startup - the configured max RAM is "
                            + "likely higher than what this system can give it right now.",
                    "Lower the max memory allocation in Settings or this instance's Java settings, or close "
                            + "other applications to free RAM.",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if ((m = CLASS_VERSION.matcher(line)).find()) {
            int cf = Integer.parseInt(m.group(1));
            int required = cf - 44; // class file major version 44 == Java 1.0; offset gives the JDK major version
            findings.add(new CrashFinding("Java version too old",
                    "Something on the classpath was compiled for a newer Java than the one being used "
                            + "(needs roughly Java " + required + "+).",
                    "In this instance's Java settings, switch to a Java " + required + "+ installation "
                            + "(Astro Health's Java compatibility check can confirm what's installed).",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if (JNI_ERROR.matcher(line).find()) {
            findings.add(new CrashFinding("Java/native mismatch",
                    "A JNI error usually means a 32-bit/64-bit mismatch between Java and a native "
                            + "library, or a corrupted native library extraction.",
                    "Make sure the selected Java matches your system's architecture, then try reinstalling "
                            + "this version so natives are re-extracted.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if ((m = NO_CLASS_DEF.matcher(line)).find()) {
            findings.add(new CrashFinding("Missing class/library: " + m.group(1),
                    "Code tried to use a class that isn't on the classpath - usually a missing library, "
                            + "a missing mod dependency, or a mismatched mod-loader version.",
                    "Reinstall this version to restore missing libraries, or check that this mod's "
                            + "required dependencies are also installed.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if ((m = CLASS_NOT_FOUND.matcher(line)).find()) {
            findings.add(new CrashFinding("Missing class: " + m.group(1),
                    "A class could not be found at runtime, which usually points to a missing or "
                            + "incompatible dependency.",
                    "Check that all required mods/libraries for this modpack are installed and match the "
                            + "mod loader version.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if (MIXIN_APPLY_FAILED.matcher(line).find()) {
            String target = null;
            Matcher tm = MIXIN_TARGET.matcher(line);
            if (tm.find()) target = tm.group(1);
            findings.add(new CrashFinding("Mod conflict (mixin failure)" + (target != null ? " near " + target : ""),
                    "A mod's code-injection (mixin) failed to apply, almost always because another mod "
                            + "changed the same part of the game, or a mod is built for a different "
                            + "Minecraft/loader version.",
                    "Try removing or updating the most recently added mod, or check the mod's page for "
                            + "the correct Minecraft version.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if (MOD_DUPLICATE.matcher(line).find()) {
            findings.add(new CrashFinding("Duplicate mod files",
                    "The mod loader found more than one copy of the same mod (e.g. two versions of the "
                            + "same jar in the mods folder).",
                    "Open the Mods page and remove the duplicate/older version.",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if ((m = MOD_RESOLUTION.matcher(line)).find()) {
            String req = m.groupCount() >= 1 ? m.group(1) : null;
            findings.add(new CrashFinding("Mod dependency problem",
                    req != null ? "A mod requires " + req + ", which doesn't appear to be satisfied."
                            : "The mod loader could not resolve a compatible set of installed mods.",
                    "Check the Mods page for missing or mismatched dependencies and install what's missing.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if (GL_ERROR.matcher(line).find()) {
            findings.add(new CrashFinding("Graphics/driver issue",
                    "An OpenGL/LWJGL error suggests a graphics driver problem or a shader/resource pack "
                            + "incompatibility, rather than something Astro Launcher controls directly.",
                    "Update your graphics drivers, and if the issue started after adding a shader pack or "
                            + "resource pack, try removing it.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        if (CORRUPT_JAR.matcher(line).find()) {
            findings.add(new CrashFinding("Corrupted file",
                    "A jar/zip file on disk appears to be corrupted or incompletely downloaded.",
                    "Reinstall the affected version or mod so it's re-downloaded and re-verified.",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if (ADDRESS_IN_USE.matcher(line).find()) {
            findings.add(new CrashFinding("Port already in use",
                    "Something else (possibly another running instance of Minecraft) is already using "
                            + "the port this instance needs.",
                    "Close any other running Minecraft instances/servers and try again.",
                    CrashFinding.Confidence.LIKELY, line));
        }
        if (STACK_OVERFLOW.matcher(line).find()) {
            findings.add(new CrashFinding("Stack overflow",
                    "Usually caused by a mod recursing into itself, or - rarely - two mods repeatedly "
                            + "triggering each other's event handlers.",
                    "If this started after adding a mod, try removing the most recently added one.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
        // Presence of a real crash report header increases confidence that whatever else matched is
        // a genuine game crash rather than an unrelated line of ordinary log output.
        if (CRASH_HEADER.matcher(line).find() && findings.isEmpty()) {
            findings.add(new CrashFinding("Game crashed",
                    "Minecraft produced a crash report, but none of Astro's known error signatures matched "
                            + "its contents.",
                    "Check the exported report's log excerpt below, or search the exact error message online.",
                    CrashFinding.Confidence.POSSIBLE, line));
        }
    }

    /** Flags installed mods whose file name (minus extension) is literally mentioned in a log line. */
    private void matchMods(String line, List<InstalledMod> installedMods, Set<String> suspectedMods) {
        String lower = line.toLowerCase(Locale.ROOT);
        for (InstalledMod mod : installedMods) {
            String name = mod.displayName();
            if (name == null || name.length() < 4) continue; // too short to match meaningfully
            if (lower.contains(name.toLowerCase(Locale.ROOT))) {
                suspectedMods.add(name);
            }
        }
    }

    /** Keeps only the first (highest-confidence, since findings are pre-sorted by discovery order) finding per cause. */
    private void dedupeByCause(List<CrashFinding> findings) {
        Set<String> seen = new LinkedHashSet<>();
        findings.removeIf(f -> !seen.add(f.cause));
    }

    private static long lastModifiedSafe(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }
}
