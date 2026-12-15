package com.astrolauncher.health;

import static org.junit.jupiter.api.Assertions.*;

import com.astrolauncher.model.InstalledMod;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.model.manifest.VersionDetail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Covers the parts of Astro Health / Crash Analyzer that don't need a live JVM or network:
 * disk/config/mods checks against a real temp directory, library-presence checks against a
 * synthetic VersionDetail, and signature matching in the crash analyzer.
 */
class AstroHealthAndCrashAnalyzerTests {

    @TempDir
    Path tempDir;

    private LauncherSettings settings;

    @BeforeEach
    void setUp() {
        settings = new LauncherSettings();
        settings.minecraftDirectory = tempDir.toString();
    }

    // ───────────────────────────── AstroHealthService ─────────────────────────────

    @Test
    void missingGameDirectoryIsReportedAsFailConfig() {
        LauncherSettings broken = new LauncherSettings();
        broken.minecraftDirectory = "";
        List<HealthCheckResult> results = new AstroHealthService().runGeneralChecks(broken);
        assertTrue(results.stream().anyMatch(r -> r.id.equals("config.gamedir") && r.status == HealthStatus.FAIL));
    }

    @Test
    void existingWritableDirectoryPasses() {
        List<HealthCheckResult> results = new AstroHealthService().runGeneralChecks(settings);
        assertTrue(results.stream().anyMatch(r -> r.id.equals("install.directory") && r.status == HealthStatus.PASS));
        assertTrue(results.stream().anyMatch(r -> r.id.equals("disk.space")));
    }

    @Test
    void zeroByteModFileIsFlaggedAsWarn() throws IOException {
        Path mods = tempDir.resolve("mods");
        Files.createDirectories(mods);
        Files.createFile(mods.resolve("broken-mod.jar")); // 0 bytes
        List<HealthCheckResult> results = new AstroHealthService().runGeneralChecks(settings);
        HealthCheckResult modsResult = results.stream().filter(r -> r.id.equals("mods.folder")).findFirst().orElseThrow();
        assertEquals(HealthStatus.WARN, modsResult.status);
    }

    @Test
    void missingVersionFilesFailIntegrityCheck() {
        VersionDetail detail = new VersionDetail();
        detail.id = "1.21.1";
        detail.downloads = new VersionDetail.Downloads();
        detail.downloads.client = new VersionDetail.DownloadArtifact();
        List<HealthCheckResult> results = new AstroHealthService().runVersionChecks(settings, detail);
        assertTrue(results.stream().anyMatch(r -> r.id.equals("install.integrity") && r.status == HealthStatus.FAIL));
    }

    @Test
    void presentVersionFilesPassIntegrityCheck() throws IOException {
        VersionDetail detail = new VersionDetail();
        detail.id = "1.21.1";
        detail.downloads = new VersionDetail.Downloads();
        detail.downloads.client = new VersionDetail.DownloadArtifact();
        Path versionDir = tempDir.resolve("versions").resolve("1.21.1");
        Files.createDirectories(versionDir);
        Files.writeString(versionDir.resolve("1.21.1.json"), "{}");
        Files.write(versionDir.resolve("1.21.1.jar"), new byte[]{1, 2, 3});
        List<HealthCheckResult> results = new AstroHealthService().runVersionChecks(settings, detail);
        assertTrue(results.stream().anyMatch(r -> r.id.equals("install.integrity") && r.status == HealthStatus.PASS));
    }

    @Test
    void libraryCheckSkipsEntriesExcludedByOsRules() {
        VersionDetail detail = new VersionDetail();
        detail.id = "1.21.1";
        VersionDetail.Library lib = new VersionDetail.Library();
        lib.name = "some:other-os-only:1.0";
        VersionDetail.Rule rule = new VersionDetail.Rule();
        rule.action = "allow";
        rule.os = new VersionDetail.OsRule();
        rule.os.name = "this-os-does-not-exist";
        lib.rules = List.of(rule);
        detail.libraries = List.of(lib);
        List<HealthCheckResult> results = new AstroHealthService().runVersionChecks(settings, detail);
        HealthCheckResult libResult = results.stream().filter(r -> r.id.equals("install.libraries")).findFirst().orElseThrow();
        // the only library is excluded on this OS, so there's nothing left to check
        assertEquals(HealthStatus.INFO, libResult.status);
    }

    // ───────────────────────────── CrashAnalyzer ─────────────────────────────

    @Test
    void outOfMemoryIsDetectedWithHighConfidence() {
        List<String> lines = List.of(
                "[12:00:01] [Render thread/INFO]: Starting game",
                "Exception in thread \"main\" java.lang.OutOfMemoryError: Java heap space",
                "    at net.minecraft.client.Minecraft.run(Minecraft.java:123)"
        );
        CrashAnalysisResult result = new CrashAnalyzer().analyzeExitFailure(lines, "1.21.1", 1, List.of());
        assertFalse(result.findings.isEmpty());
        assertEquals("Out of memory", result.findings.get(0).cause);
        assertEquals(CrashFinding.Confidence.LIKELY, result.findings.get(0).confidence);
        assertTrue(result.shortSummary().toLowerCase().contains("out of memory"));
    }

    @Test
    void unsupportedClassVersionReportsRequiredJavaMajor() {
        // class file version 65 = Java 21 (65 - 44 = 21)
        List<String> lines = List.of(
                "java.lang.UnsupportedClassVersionError: some/Mod has been compiled by a more recent version "
                        + "of the Java Runtime (class file version 65.0), this version only recognizes class file versions up to 52.0"
        );
        CrashAnalysisResult result = new CrashAnalyzer().analyzeExitFailure(lines, "1.21.1", 1, List.of());
        assertTrue(result.findings.stream().anyMatch(f -> f.cause.equals("Java version too old")));
        assertTrue(result.findings.get(0).recommendation.contains("Java 21"));
    }

    @Test
    void noMatchingSignatureProducesNoFindingsNotAGuess() {
        List<String> lines = List.of("[INFO]: Setting user: Player123", "[INFO]: Backend library: LWJGL version 3.3.3");
        CrashAnalysisResult result = new CrashAnalyzer().analyzeExitFailure(lines, "1.21.1", 1, List.of());
        assertTrue(result.findings.isEmpty());
        assertFalse(result.hasCertainCause());
        assertTrue(result.shortSummary().toLowerCase().contains("no specific cause"));
    }

    @Test
    void installedModMentionedInLogIsSuspected() {
        InstalledMod mod = new InstalledMod("SuperShaders.jar", tempDir.resolve("SuperShaders.jar"), true, 1024);
        List<String> lines = List.of("Caused by: java.lang.RuntimeException: SuperShaders failed to initialize renderer");
        CrashAnalysisResult result = new CrashAnalyzer().analyzeExitFailure(lines, "1.21.1", 1, List.of(mod));
        assertTrue(result.suspectedMods.contains("SuperShaders"));
    }

    @Test
    void reportTextIncludesSourceAndFindings() {
        List<String> lines = List.of("java.lang.OutOfMemoryError: Java heap space");
        CrashAnalysisResult result = new CrashAnalyzer().analyzeExitFailure(lines, "1.21.1", 1, List.of());
        String text = result.toReportText();
        assertTrue(text.contains("Astro Crash Analyzer report"));
        assertTrue(text.contains("Out of memory"));
        assertTrue(text.contains("live game output"));
    }

    @AfterEach
    void noop() {
        // tempDir is cleaned up automatically by JUnit's @TempDir
    }
}
