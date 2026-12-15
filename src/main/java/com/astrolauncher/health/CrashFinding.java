package com.astrolauncher.health;

/**
 * One candidate explanation the Crash Analyzer extracted from a log/crash report.
 *
 * {@code confidence} is intentionally explicit: the analyzer pattern-matches known error
 * signatures, it does not run the game or a debugger, so it can be wrong or miss the real
 * cause entirely. LIKELY is reserved for signatures that are essentially unambiguous
 * (e.g. an UnsupportedClassVersionError naming the exact class file version); POSSIBLE covers
 * everything inferred more loosely (e.g. "a mod touching rendering crashed near a render call").
 */
public final class CrashFinding {

    public enum Confidence { LIKELY, POSSIBLE }

    public final String cause;          // short label, e.g. "Out of memory"
    public final String explanation;    // plain-language explanation of what this means
    public final String recommendation; // concrete next step
    public final Confidence confidence;
    public final String evidenceLine;   // the log line that triggered this finding, for transparency

    public CrashFinding(String cause, String explanation, String recommendation, Confidence confidence, String evidenceLine) {
        this.cause = cause;
        this.explanation = explanation;
        this.recommendation = recommendation;
        this.confidence = confidence;
        this.evidenceLine = evidenceLine;
    }

    @Override
    public String toString() {
        return "[" + confidence + "] " + cause + " - " + explanation
                + (recommendation != null ? "\n    -> " + recommendation : "")
                + (evidenceLine != null ? "\n    (from: " + truncate(evidenceLine) + ")" : "");
    }

    private static String truncate(String s) {
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }
}
