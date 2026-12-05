package com.astrolauncher.health;

/**
 * Severity of a single {@link HealthCheckResult}. Ordered worst-first so a list of
 * results can be sorted to surface problems before informational items.
 */
public enum HealthStatus {
    FAIL,   // the launcher or a launch will very likely be broken until this is fixed
    WARN,   // works today but is a likely source of problems (low disk, stale backup, etc.)
    PASS,   // checked and fine
    INFO    // nothing to check against (e.g. no instance selected yet) - not a problem
}
