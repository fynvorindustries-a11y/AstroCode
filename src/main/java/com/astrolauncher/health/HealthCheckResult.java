package com.astrolauncher.health;

/**
 * The outcome of one Astro Health check: what was checked, how it came out, and - for
 * anything other than PASS - a plain-language explanation plus an actionable next step.
 *
 * {@code recommendation} is deliberately a separate field from {@code message} so the UI can
 * show "what's wrong" and "what to do about it" on two lines instead of one run-on sentence.
 */
public final class HealthCheckResult {

    public final String id;             // stable key, e.g. "java.compatible" - usable for filtering/tests
    public final String title;          // short label, e.g. "Java compatibility"
    public final HealthStatus status;
    public final String message;        // what was found, in plain language
    public final String recommendation; // what to do about it; null/empty for PASS with nothing to add

    public HealthCheckResult(String id, String title, HealthStatus status, String message, String recommendation) {
        this.id = id;
        this.title = title;
        this.status = status;
        this.message = message;
        this.recommendation = recommendation;
    }

    public static HealthCheckResult pass(String id, String title, String message) {
        return new HealthCheckResult(id, title, HealthStatus.PASS, message, null);
    }

    public static HealthCheckResult warn(String id, String title, String message, String recommendation) {
        return new HealthCheckResult(id, title, HealthStatus.WARN, message, recommendation);
    }

    public static HealthCheckResult fail(String id, String title, String message, String recommendation) {
        return new HealthCheckResult(id, title, HealthStatus.FAIL, message, recommendation);
    }

    public static HealthCheckResult info(String id, String title, String message) {
        return new HealthCheckResult(id, title, HealthStatus.INFO, message, null);
    }

    @Override
    public String toString() {
        String head = "[" + status + "] " + title + " - " + message;
        return (recommendation == null || recommendation.isBlank()) ? head : head + "\n    -> " + recommendation;
    }
}
