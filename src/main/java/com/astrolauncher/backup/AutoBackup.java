package com.astrolauncher.backup;

import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.SettingsRepository;

import java.nio.file.Path;

/** Runs the automatic world backup at launch time, when it is turned on and due. Blocking: call from a background thread. */
public final class AutoBackup {

    private AutoBackup() {}

    private static final String TAG = "AutoBackup";
    private static final Object LOCK = new Object();

    /** @return the result, or null when nothing was due or backups are off */
    public static BackupService.BatchResult runIfDue(LauncherSettings s, SettingsRepository repo) {
        if (!s.autoBackupWorlds) return null;
        synchronized (LOCK) { // two launches in a row must not back up the same worlds at the same time
            long now = System.currentTimeMillis();
            if (!BackupService.isDue(s.lastAutoBackupAt, s.backupIntervalHours, now)) return null;
            Path saves = DiagnosticsSupport.savesDir(s);
            if (saves == null) return null;
            try {
                BackupService svc = new BackupService(DiagnosticsSupport.backupRoot(s));
                long max = s.autoBackupMaxWorldMb > 0 ? s.autoBackupMaxWorldMb * 1024L * 1024L : 0;
                BackupService.BatchResult r = svc.backupAll(saves, Math.max(1, s.backupKeepCount), true, max, null);
                s.lastAutoBackupAt = now; // even after a partial failure: do not retry on every launch
                try { repo.save(s); } catch (RuntimeException e) { AppLogger.get().warn(TAG, "Could not save settings: " + e.getMessage()); }
                AppLogger.get().info(TAG, "Automatic backup: " + r.backedUp().size() + " backed up, " + r.skipped().size() + " skipped, " + r.failed().size() + " failed");
                r.failed().forEach((w, why) -> AppLogger.get().warn(TAG, "Backup of '" + w + "' failed: " + why));
                return r;
            } catch (RuntimeException e) {
                AppLogger.get().warn(TAG, "Automatic backup failed: " + e);
                return null;
            }
        }
    }
}
