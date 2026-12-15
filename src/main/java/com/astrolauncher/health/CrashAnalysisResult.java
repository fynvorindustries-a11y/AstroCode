package com.astrolauncher.health;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * The full output of one {@link CrashAnalyzer} run: a plain-language summary, zero or more
 * {@link CrashFinding}s, the mods flagged as possibly involved, and enough context to export
 * as a standalone report the user can paste into a bug report or support thread.
 */
public final class CrashAnalysisResult {

    public final Instant analyzedAt = Instant.now();
    public final String versionId;             // e.g. "1.21.1", null if unknown
    public final Integer exitCode;              // null if not known (e.g. analyzing a saved crash report file)
    public final List<CrashFinding> findings;   // may be empty - see hasCertainCause()
    public final List<String> suspectedMods;    // installed mod display names mentioned near the error
    public final String sourceDescription;      // e.g. "crash-reports/crash-2026-...-client.txt" or "live game output"
    public final List<String> logExcerpt;       // the lines the analysis was based on (for the export)

    public CrashAnalysisResult(String versionId, Integer exitCode, List<CrashFinding> findings,
                                List<String> suspectedMods, String sourceDescription, List<String> logExcerpt) {
        this.versionId = versionId;
        this.exitCode = exitCode;
        this.findings = findings;
        this.suspectedMods = suspectedMods;
        this.sourceDescription = sourceDescription;
        this.logExcerpt = logExcerpt;
    }

    public boolean hasCertainCause() {
        return findings.stream().anyMatch(f -> f.confidence == CrashFinding.Confidence.LIKELY);
    }

    /** One line suitable for a notification toast or status bar. */
    public String shortSummary() {
        if (findings.isEmpty()) {
            return "Minecraft stopped" + (exitCode != null ? " (exit code " + exitCode + ")" : "")
                    + ", but no specific cause could be identified from the log.";
        }
        CrashFinding top = findings.get(0);
        String prefix = top.confidence == CrashFinding.Confidence.LIKELY ? "Likely cause: " : "Possible cause: ";
        return prefix + top.cause;
    }

    /** Full, human-readable report suitable for copying or exporting to a file. */
    public String toReportText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Astro Crash Analyzer report\n");
        sb.append("Generated: ").append(DateTimeFormatter.ISO_INSTANT.format(analyzedAt)).append('\n');
        if (versionId != null) sb.append("Minecraft version: ").append(versionId).append('\n');
        if (exitCode != null) sb.append("Exit code: ").append(exitCode).append('\n');
        sb.append("Source: ").append(sourceDescription == null ? "unknown" : sourceDescription).append('\n');
        sb.append('\n');
        if (findings.isEmpty()) {
            sb.append("No specific cause could be identified from the available log output.\n");
            sb.append("This does not mean nothing is wrong - it means the analyzer's known error patterns\n");
            sb.append("didn't match anything in what was captured. Check the full log below.\n\n");
        } else {
            sb.append("Findings (most confident first):\n");
            for (int i = 0; i < findings.size(); i++) {
                CrashFinding f = findings.get(i);
                sb.append(i + 1).append(". [").append(f.confidence).append("] ").append(f.cause).append('\n');
                sb.append("   ").append(f.explanation).append('\n');
                if (f.recommendation != null && !f.recommendation.isBlank()) {
                    sb.append("   Suggested action: ").append(f.recommendation).append('\n');
                }
                if (f.evidenceLine != null && !f.evidenceLine.isBlank()) {
                    sb.append("   Evidence: ").append(f.evidenceLine.strip()).append('\n');
                }
                sb.append('\n');
            }
        }
        if (suspectedMods != null && !suspectedMods.isEmpty()) {
            sb.append("Mods mentioned near the error (not necessarily the cause):\n");
            for (String m : suspectedMods) sb.append(" - ").append(m).append('\n');
            sb.append('\n');
        }
        if (logExcerpt != null && !logExcerpt.isEmpty()) {
            sb.append("Log excerpt analyzed:\n");
            sb.append("----------------------------------------\n");
            for (String line : logExcerpt) sb.append(line).append('\n');
            sb.append("----------------------------------------\n");
        }
        return sb.toString();
    }
}
