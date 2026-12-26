package com.astrolauncher.util;

import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.SettingsRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * The tiny persisted "recent activity" feed shown on Home (launches, mod installs, rank-ups).
 * Entries are stored as {@code epochMs|kind|title|sub} strings in {@link LauncherSettings#recentActivity},
 * newest first, capped so the settings file stays small. Recording is best-effort: it must never
 * break the thing being recorded (a launch, an install, a rank-up).
 */
public final class ActivityLog {

    private ActivityLog() {}

    public record Entry(long at, String kind, String title, String sub) {}

    private static final int MAX = 12;

    private static String clean(String v) {
        return v == null ? "" : v.replace('|', '/').replace('\n', ' ').trim();
    }

    /** Prepends an entry and saves. Safe to call from any thread. */
    public static synchronized void record(LauncherSettings settings, SettingsRepository repo,
                                           String kind, String title, String sub) {
        if (settings == null) return;
        List<String> list = settings.recentActivity;
        if (list == null) {
            list = new ArrayList<>();
            settings.recentActivity = list;
        }
        list.add(0, System.currentTimeMillis() + "|" + clean(kind) + "|" + clean(title) + "|" + clean(sub));
        while (list.size() > MAX) list.remove(list.size() - 1);
        if (repo != null) {
            try { repo.save(settings); } catch (RuntimeException ignored) { }
        }
    }

    /** Newest-first parsed entries (malformed stored strings are skipped, never thrown on). */
    public static List<Entry> entries(LauncherSettings settings) {
        List<Entry> out = new ArrayList<>();
        if (settings == null || settings.recentActivity == null) return out;
        for (String raw : settings.recentActivity) {
            if (raw == null) continue;
            String[] parts = raw.split("\\|", -1);
            if (parts.length < 4) continue;
            long at;
            try { at = Long.parseLong(parts[0]); } catch (NumberFormatException e) { continue; }
            out.add(new Entry(at, parts[1], parts[2], parts[3]));
        }
        return out;
    }
}
