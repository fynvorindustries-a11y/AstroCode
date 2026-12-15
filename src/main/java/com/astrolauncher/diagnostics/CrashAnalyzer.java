package com.astrolauncher.diagnostics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Explains why a Minecraft launch failed, in plain language.
 *
 * <p>It matches well-known error signatures in the crash report, {@code latest.log} and the live game output.
 * It never claims certainty: a finding is {@link Confidence#LIKELY} when a very specific signature matched and
 * {@link Confidence#POSSIBLE} when the signature is only suggestive. When nothing matches it says so instead of
 * guessing. Everything it returns has already been passed through {@link Redactor}.
 */
public final class CrashAnalyzer {

    private CrashAnalyzer() {}

    public enum Confidence { LIKELY, POSSIBLE }

    public record Finding(String id, String title, String explanation, List<String> actions,
                          Confidence confidence, List<String> evidence, List<String> suspectedMods) {}

    /** Everything the analyzer may look at. Any text field can be null/empty. */
    public record Input(int exitCode, String versionId, String loader, Integer javaMajor, Integer requiredJavaMajor,
                        int maxRamMb, long systemRamMb, List<String> outputTail, String crashReportText,
                        String latestLogText, List<String> modFileNames) {}

    public record Report(Input input, List<Finding> findings, String crashDescription) {

        public boolean hasFindings() { return !findings.isEmpty(); }

        /** Plain-text report for copy/export. */
        public String toText() {
            StringBuilder sb = new StringBuilder();
            sb.append("AstroLauncher crash analysis\n============================\n");
            sb.append("Minecraft: ").append(nz(input.versionId())).append('\n');
            if (input.loader() != null && !input.loader().isBlank()) sb.append("Loader: ").append(input.loader()).append('\n');
            sb.append("Java: ").append(input.javaMajor() == null ? "unknown" : input.javaMajor())
                    .append(input.requiredJavaMajor() == null ? "" : " (version needs " + input.requiredJavaMajor() + ")").append('\n');
            sb.append("Memory: max ").append(input.maxRamMb()).append(" MB of ").append(input.systemRamMb() > 0 ? input.systemRamMb() + " MB" : "unknown").append('\n');
            sb.append("Exit code: ").append(input.exitCode()).append('\n');
            if (crashDescription != null && !crashDescription.isBlank()) sb.append("Crash description: ").append(crashDescription).append('\n');
            sb.append('\n');
            if (findings.isEmpty()) {
                sb.append("No known cause was recognised. This does not mean there is no problem; the details below may help someone diagnose it.\n");
            }
            int n = 1;
            for (Finding f : findings) {
                sb.append(n++).append(". ").append(f.title()).append("  [")
                        .append(f.confidence() == Confidence.LIKELY ? "likely" : "possible").append("]\n");
                sb.append("   ").append(f.explanation()).append('\n');
                if (!f.suspectedMods().isEmpty()) sb.append("   Mods involved: ").append(String.join(", ", f.suspectedMods())).append('\n');
                for (String a : f.actions()) sb.append("   - ").append(a).append('\n');
                for (String e : f.evidence()) sb.append("   > ").append(e).append('\n');
                sb.append('\n');
            }
            List<String> tail = input.outputTail();
            if (tail != null && !tail.isEmpty()) {
                sb.append("Last game output\n----------------\n");
                int from = Math.max(0, tail.size() - 40);
                for (int i = from; i < tail.size(); i++) sb.append(Redactor.redact(tail.get(i))).append('\n');
            }
            return sb.toString();
        }

        private static String nz(String s) { return s == null ? "unknown" : s; }
    }

    // ────────────────────────────────────────────────────────────────────────────

    private static final int MAX_EVIDENCE = 3;
    private static final int MAX_TEXT = 400_000;

    public static Report analyze(Input in) {
        String crash = cap(in.crashReportText());
        String log = cap(in.latestLogText());
        String out = in.outputTail() == null ? "" : String.join("\n", in.outputTail());
        String all = crash + "\n" + log + "\n" + out;

        Map<String, Finding> found = new LinkedHashMap<>();
        List<String> suspects = suspectedMods(crash);

        javaVersionTooOld(all, in, found);
        memory(all, in, found);
        missingDependency(all, found);
        duplicateMods(all, found);
        mixinFailure(all, suspects, found);
        wrongGameVersion(all, suspects, found);
        graphics(all, in, found);
        missingNatives(all, found);
        brokenInstall(all, found);
        loaderMissing(all, found);
        diskFull(all, found);
        fileLocked(all, found);
        worldProblem(all, found);
        nativeCrashExitCode(in, found);

        // The crash report names the culprit mods itself ("Suspected Mods"); show that even if no rule matched.
        if (found.isEmpty() && !suspects.isEmpty()) {
            found.put("suspected-mods", finding("suspected-mods", "The crash report points at specific mods",
                    "Minecraft's own crash report lists these mods as the likely source. Listing a mod there is a hint, not proof.",
                    List.of("Update these mods to versions made for " + nz(in.versionId()) + " and your loader.",
                            "If it keeps crashing, move them out of the mods folder one at a time to find the one responsible."),
                    Confidence.POSSIBLE, List.of(), suspects));
        }
        if (found.isEmpty() && in.exitCode() != 0) {
            found.put("unknown", finding("unknown", "The cause was not recognised",
                    "Minecraft stopped with exit code " + in.exitCode() + ", but nothing in the logs matched a known problem.",
                    List.of("Copy the report below and share it when asking for help.",
                            "Try launching with all mods removed to see whether a mod is involved.",
                            "Run Astro Health to check Java, memory and the installation."),
                    Confidence.POSSIBLE, List.of(), List.of()));
        }

        return new Report(in, new ArrayList<>(found.values()), crashDescription(crash));
    }

    // ── rules ───────────────────────────────────────────────────────────────────

    private static final Pattern CLASS_VERSION = Pattern.compile(
            "class file version (\\d+)(?:\\.\\d+)?.{0,80}?up to (?:class file version )?(\\d+)(?:\\.\\d+)?", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static void javaVersionTooOld(String all, Input in, Map<String, Finding> found) {
        if (!all.contains("UnsupportedClassVersionError") && !all.contains("has been compiled by a more recent version")) return;
        Integer needs = null;
        Integer has = in.javaMajor();
        Matcher m = CLASS_VERSION.matcher(all);
        if (m.find()) {
            needs = Integer.parseInt(m.group(1)) - 44;           // class file 65 = Java 21
            has = Integer.parseInt(m.group(2)) - 44;
        }
        String detail = needs != null
                ? "Minecraft or a mod needs Java " + needs + " or newer, but the game was started with Java " + has + "."
                : "Minecraft or a mod needs a newer Java than the one the game was started with.";
        found.put("java-too-old", finding("java-too-old", "Wrong Java version", detail,
                List.of(needs != null ? "Install Java " + needs + " and select it for this profile." : "Install a newer Java and select it for this profile.",
                        "In Settings, set Java to Auto-detect so the launcher picks a matching one."),
                Confidence.LIKELY, evidence(all, "UnsupportedClassVersionError", "has been compiled by a more recent version"), List.of()));
    }

    private static void memory(String all, Input in, Map<String, Finding> found) {
        boolean oom = all.contains("java.lang.OutOfMemoryError");
        boolean heapReserve = all.contains("Could not reserve enough space") || all.contains("There is insufficient memory for the Java Runtime Environment");
        boolean invalidHeap = all.contains("Invalid maximum heap size") || all.contains("Invalid initial heap size");
        if (invalidHeap) {
            found.put("memory-invalid", finding("memory-invalid", "Invalid memory setting",
                    "Java rejected the memory size that was requested (max " + in.maxRamMb() + " MB).",
                    List.of("Lower the maximum memory in Settings or in the profile.",
                            "A 32-bit Java cannot use more than about 1.5 GB; install a 64-bit Java."),
                    Confidence.LIKELY, evidence(all, "Invalid maximum heap size", "Invalid initial heap size"), List.of()));
        } else if (heapReserve) {
            found.put("memory-reserve", finding("memory-reserve", "Not enough free memory to start",
                    "Java could not reserve the memory it asked for (max " + in.maxRamMb() + " MB). Other programs may be using it.",
                    List.of("Close other programs and try again.", "Lower the maximum memory in Settings or in the profile."),
                    Confidence.LIKELY, evidence(all, "Could not reserve enough space", "insufficient memory"), List.of()));
        } else if (oom) {
            boolean low = in.maxRamMb() > 0 && in.maxRamMb() < 3072;
            found.put("memory-oom", finding("memory-oom", "Minecraft ran out of memory",
                    "Java reported an OutOfMemoryError" + (in.maxRamMb() > 0 ? " with a " + in.maxRamMb() + " MB limit" : "") + ".",
                    List.of(low ? "Raise the maximum memory (4 GB is a good start for modded play), if your PC has the RAM."
                                : "Lower render distance, remove heavy mods, or raise the limit if your PC has spare RAM.",
                            "Do not give Minecraft more than about 70% of your total RAM."),
                    Confidence.LIKELY, evidence(all, "java.lang.OutOfMemoryError"), List.of()));
        }
    }

    /** Fabric/Quilt: {@code Mod 'Sodium Extra' (sodium-extra) 0.5.4 requires ...}. Group 1 is the mod that has the unmet need. */
    private static final Pattern FABRIC_REQUIRES = Pattern.compile(
            "Mod '([^']+)' \\(([\\w.-]+)\\)[^\\n]*?\\brequires\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORGE_MISSING = Pattern.compile("Mod ID: '([\\w.-]+)'[^\\n]*?Requested by: '([\\w.-]+)'", Pattern.CASE_INSENSITIVE);

    private static void missingDependency(String all, Map<String, Finding> found) {
        boolean fabric = all.contains("Incompatible mods found") || all.contains("Unmet dependency") || all.contains("depends on mod");
        boolean forge = all.contains("Missing or unsupported mandatory dependencies") || all.contains("Missing mandatory dependencies");
        boolean quiltOrFabric = all.matches("(?s).*Mod '[^']+' \\([\\w.-]+\\) [^\\n]*requires.*");
        if (!(fabric || forge || quiltOrFabric)) return;

        Set<String> mods = new LinkedHashSet<>();
        Matcher m = FABRIC_REQUIRES.matcher(all);
        while (m.find() && mods.size() < 8) mods.add(m.group(1).trim());
        Matcher f = FORGE_MISSING.matcher(all);
        while (f.find() && mods.size() < 8) mods.add(f.group(2).trim());

        found.put("missing-dependency", finding("missing-dependency", "A mod is missing something it needs",
                "One or more mods need another mod (or a different version of Minecraft or the loader) that is not installed.",
                List.of("Read the lines below to see which mod is needed and install it.",
                        "Update the listed mods; many need a library mod such as Fabric API or Architectury.",
                        "Check each mod was made for " + "your Minecraft version and loader."),
                Confidence.LIKELY, evidence(all, "Incompatible mods found", "Unmet dependency", "Missing or unsupported mandatory dependencies",
                        "Missing mandatory dependencies", "depends on mod", "requires"), new ArrayList<>(mods)));
    }

    private static final Pattern DUPLICATE = Pattern.compile("(?i)duplicate mod[^\\n]*?['\"]?([\\w.-]+)['\"]?");

    private static void duplicateMods(String all, Map<String, Finding> found) {
        if (!(all.toLowerCase(Locale.ROOT).contains("duplicate mod") || all.toLowerCase(Locale.ROOT).contains("found duplicate"))) return;
        found.put("duplicate-mods", finding("duplicate-mods", "The same mod is installed twice",
                "The loader found two copies of a mod, often two versions of the same file.",
                List.of("Open the mods folder and delete the older copy of the duplicated mod."),
                Confidence.LIKELY, evidence(all, "uplicate mod", "found duplicate"), List.of()));
    }

    private static final Pattern MIXIN_JSON = Pattern.compile("([\\w.-]+)\\.mixins?\\.json|mixins\\.([\\w.-]+)\\.json");

    private static void mixinFailure(String all, List<String> suspects, Map<String, Finding> found) {
        if (!(all.contains("MixinApplyError") || all.contains("Mixin apply failed") || all.contains("InvalidMixinException")
                || all.contains("MixinTransformerError") || all.contains("Mixin transformation of"))) return;
        Set<String> mods = new LinkedHashSet<>(suspects);
        Matcher m = MIXIN_JSON.matcher(all);
        while (m.find() && mods.size() < 6) {
            String id = m.group(1) != null ? m.group(1) : m.group(2);
            if (id != null && !id.equalsIgnoreCase("minecraft")) mods.add(id);
        }
        found.put("mixin", finding("mixin", "A mod could not modify the game",
                "A mod failed while patching Minecraft's code. This usually means the mod does not match your Minecraft version, or two mods conflict.",
                List.of("Update the mods named below to versions made for your Minecraft version.",
                        "If you recently added or updated a mod, remove it and try again."),
                Confidence.POSSIBLE, evidence(all, "MixinApplyError", "Mixin apply failed", "InvalidMixinException", "Mixin transformation of"),
                new ArrayList<>(mods)));
    }

    private static void wrongGameVersion(String all, List<String> suspects, Map<String, Finding> found) {
        boolean sig = all.contains("NoSuchMethodError") || all.contains("NoSuchFieldError") || all.contains("AbstractMethodError")
                || all.matches("(?s).*ClassNotFoundException: net\\.minecraft\\.[^\\n]*.*");
        if (!sig || found.containsKey("mixin")) return;
        found.put("wrong-version", finding("wrong-version", "A mod may not match this Minecraft version",
                "The game hit code that does not exist in this version. This is typical when a mod (or the loader) was built for a different Minecraft version.",
                List.of("Check each mod's page and install the build for your exact Minecraft version and loader.",
                        "Update the loader to its newest build for this Minecraft version."),
                Confidence.POSSIBLE, evidence(all, "NoSuchMethodError", "NoSuchFieldError", "AbstractMethodError", "ClassNotFoundException: net.minecraft"),
                suspects));
    }

    private static void graphics(String all, Input in, Map<String, Finding> found) {
        boolean sig = all.contains("GLFW error") || all.contains("Pixel format not accelerated") || all.contains("Failed to initialize OpenGL")
                || all.contains("Failed to create window") || all.contains("OpenGL: ") && all.contains("error") && all.contains("GL_INVALID")
                || all.contains("Unable to create GL context") || all.contains("WGL: The driver does not appear to support OpenGL");
        if (!sig) return;
        found.put("graphics", finding("graphics", "A graphics problem stopped the game",
                "Minecraft could not set up OpenGL graphics. This is most often an outdated or missing graphics driver.",
                List.of("Update your graphics driver from NVIDIA, AMD or Intel.",
                        "On laptops with two GPUs, make sure Java runs on the dedicated GPU.",
                        "Remove shader or rendering mods temporarily to check whether one is responsible."),
                Confidence.LIKELY, evidence(all, "GLFW error", "Pixel format not accelerated", "Failed to initialize OpenGL", "Failed to create window",
                        "Unable to create GL context", "does not appear to support OpenGL"), List.of()));
    }

    private static void missingNatives(String all, Map<String, Finding> found) {
        if (!(all.contains("UnsatisfiedLinkError") || all.contains("Failed to locate library") || all.contains("no lwjgl"))) return;
        found.put("natives", finding("natives", "Game libraries could not be loaded",
                "A native library (such as LWJGL) could not be loaded. The installation may be incomplete, or antivirus may have blocked a file.",
                List.of("Run Astro Health and use the repair option, or reinstall this Minecraft version.",
                        "Check your antivirus did not quarantine files in the launcher folder."),
                Confidence.LIKELY, evidence(all, "UnsatisfiedLinkError", "Failed to locate library", "no lwjgl"), List.of()));
    }

    private static void brokenInstall(String all, Map<String, Finding> found) {
        boolean sig = all.contains("Could not find or load main class") || all.contains("Unable to access jarfile")
                || all.contains("Error: A JNI error has occurred") || all.contains("java.util.zip.ZipException")
                || all.contains("Invalid or corrupt jarfile") || all.contains("NoClassDefFoundError: com/mojang");
        if (!sig || found.containsKey("java-too-old")) return;
        found.put("broken-install", finding("broken-install", "The installation looks damaged",
                "A required game file is missing or unreadable.",
                List.of("Run Astro Health to check the installation.", "Reinstall this Minecraft version from the profile menu."),
                Confidence.LIKELY, evidence(all, "Could not find or load main class", "Unable to access jarfile", "A JNI error has occurred",
                        "ZipException", "Invalid or corrupt jarfile", "NoClassDefFoundError: com/mojang"), List.of()));
    }

    private static void loaderMissing(String all, Map<String, Finding> found) {
        if (!(all.contains("ClassNotFoundException: net.fabricmc.loader") || all.contains("ClassNotFoundException: net.minecraftforge.fml")
                || all.contains("ClassNotFoundException: cpw.mods") || all.contains("ClassNotFoundException: org.quiltmc.loader")
                || all.contains("ClassNotFoundException: net.neoforged"))) return;
        found.put("loader-missing", finding("loader-missing", "The mod loader is not installed correctly",
                "The game started without the mod loader that the profile expects.",
                List.of("Reinstall the loader for this profile.", "Make sure the profile uses the loader version, not the plain Minecraft version."),
                Confidence.LIKELY, evidence(all, "ClassNotFoundException: net.fabricmc.loader", "ClassNotFoundException: net.minecraftforge",
                        "ClassNotFoundException: cpw.mods", "ClassNotFoundException: org.quiltmc", "ClassNotFoundException: net.neoforged"), List.of()));
    }

    private static void diskFull(String all, Map<String, Finding> found) {
        if (!(all.contains("No space left on device") || all.contains("There is not enough space on the disk"))) return;
        found.put("disk-full", finding("disk-full", "The disk is full",
                "Windows or Java reported that there is no space left to write files.",
                List.of("Free some disk space and launch again.", "Move the game folder to a drive with more room (Settings > Game directory)."),
                Confidence.LIKELY, evidence(all, "No space left on device", "not enough space on the disk"), List.of()));
    }

    private static void fileLocked(String all, Map<String, Finding> found) {
        if (!(all.contains("being used by another process") || all.contains("AccessDeniedException") || all.contains("Access is denied"))) return;
        found.put("file-locked", finding("file-locked", "A file could not be opened",
                "Another program (often antivirus or a backup/sync tool) may be holding a game file, or the folder is protected.",
                List.of("Close other copies of Minecraft and try again.",
                        "Move the game folder out of OneDrive or other synced folders.",
                        "Add the game folder to your antivirus exclusions if it keeps happening."),
                Confidence.POSSIBLE, evidence(all, "being used by another process", "AccessDeniedException", "Access is denied"), List.of()));
    }

    private static void worldProblem(String all, Map<String, Finding> found) {
        if (!(all.contains("Failed to load level") || all.contains("Exception reading") && all.contains(".mca")
                || all.contains("Couldn't load chunk") || all.contains("Failed to read level.dat") || all.contains("Chunk file at") && all.contains("is in the wrong location"))) return;
        found.put("world", finding("world", "A world may be damaged",
                "The game had trouble reading world data.",
                List.of("Restore a recent backup of the world (Backups in Settings).",
                        "Make a copy of the world folder before trying any repair tool."),
                Confidence.POSSIBLE, evidence(all, "Failed to load level", "Couldn't load chunk", "Failed to read level.dat", "Exception reading"), List.of()));
    }

    private static void nativeCrashExitCode(Input in, Map<String, Finding> found) {
        // 0xC0000005 / 0xC0000409 on Windows: a crash in native code (drivers, overlays, antivirus hooks).
        boolean accessViolation = in.exitCode() == -1073741819;
        boolean stackBuffer = in.exitCode() == -1073740791;
        if (!(accessViolation || stackBuffer) || !found.isEmpty()) return;
        found.put("native-crash", finding("native-crash", "The game crashed outside Java",
                "Minecraft stopped with a Windows error code (" + in.exitCode() + ") that usually means a crash in a driver or another program injected into the game.",
                List.of("Update your graphics driver.", "Close overlays and capture tools (Overwolf, RivaTuner, screen recorders) and try again.",
                        "Try a different Java version for this profile."),
                Confidence.POSSIBLE, List.of(), List.of()));
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    private static Finding finding(String id, String title, String explanation, List<String> actions,
                                   Confidence c, List<String> evidence, List<String> mods) {
        return new Finding(id, title, explanation, actions, c, evidence, mods);
    }

    /** Up to three distinct log lines containing any of the needles, redacted and trimmed. */
    private static List<String> evidence(String all, String... needles) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String line : all.split("\\R")) {
            for (String n : needles) {
                if (line.contains(n)) {
                    String t = Redactor.redact(line.strip());
                    if (t.length() > 220) t = t.substring(0, 220) + "…";
                    if (!t.isEmpty() && seen.add(t)) out.add(t);
                    break;
                }
            }
            if (out.size() >= MAX_EVIDENCE) break;
        }
        return out;
    }

    private static final Pattern SUSPECTED = Pattern.compile("Suspected Mods?:\\s*(.+)");

    /** Mods the crash report itself names, e.g. {@code Suspected Mods: Sodium (sodium), Iris (iris)}. */
    static List<String> suspectedMods(String crash) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = SUSPECTED.matcher(crash);
        while (m.find()) {
            String line = m.group(1).trim();
            if (line.equalsIgnoreCase("None") || line.equalsIgnoreCase("Unknown") || line.startsWith("None")) continue;
            for (String part : line.split(",\\s*(?![^()]*\\))")) {
                String p = part.strip();
                if (!p.isEmpty() && out.size() < 8) out.add(Redactor.redact(p));
            }
        }
        return new ArrayList<>(out);
    }

    private static String crashDescription(String crash) {
        Matcher m = Pattern.compile("(?m)^Description:\\s*(.+)$").matcher(crash);
        return m.find() ? Redactor.redact(m.group(1).trim()) : null;
    }

    private static String cap(String s) {
        if (s == null) return "";
        return s.length() > MAX_TEXT ? s.substring(s.length() - MAX_TEXT) : s;
    }

    private static String nz(String s) { return s == null ? "your version" : s; }
}
