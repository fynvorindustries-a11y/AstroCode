package com.astrolauncher.backup;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.util.PathResolver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * World backups: zip a save folder, verify it, restore it, and prune old ones. Every operation
 * here is real file I/O against the real backups folder - there is no simulated backup.
 *
 * Restoring NEVER overwrites an existing world folder unless the caller explicitly passes
 * {@code overwrite = true}; the UI is responsible for getting that confirmation from the user
 * first (see the "Backup and Data Protection" requirement: never overwrite without confirmation).
 */
public class BackupService {

    private static final String TAG = "BackupService";
    // "<worldName>__<epochMillis>.zip" - epochMillis also gives us the "when" without a sidecar file.
    private static final Pattern BACKUP_FILE_NAME = Pattern.compile("^(.+)__(\\d+)\\.zip$");

    private final Executor backgroundExecutor;

    public BackupService(Executor backgroundExecutor) {
        this.backgroundExecutor = backgroundExecutor;
    }

    /** Where backup zips are stored: the configured override, or launcherDataDir()/backups by default. */
    public Path backupsDir(LauncherSettings settings) {
        if (settings != null && settings.backupDirectory != null && !settings.backupDirectory.isBlank()) {
            return Path.of(settings.backupDirectory);
        }
        return PathResolver.launcherDataDir().resolve("backups");
    }

    /**
     * Zips {@code worldFolder} into the backups directory. Fails (future completes
     * exceptionally) if the folder doesn't exist or isn't readable - never produces an empty
     * or partial backup silently.
     */
    public CompletableFuture<BackupInfo> createBackup(LauncherSettings settings, Path worldFolder, String worldName) {
        return CompletableFuture.supplyAsync(() -> {
            if (!Files.isDirectory(worldFolder)) {
                throw new IllegalArgumentException("World folder does not exist: " + worldFolder);
            }
            try {
                Path dir = backupsDir(settings);
                Files.createDirectories(dir);
                long millis = Instant.now().toEpochMilli();
                String safeName = sanitize(worldName);
                Path zipFile = dir.resolve(safeName + "__" + millis + ".zip");

                MessageDigest digest = newSha256();
                try (var fos = Files.newOutputStream(zipFile);
                     var digestOut = digest != null ? new java.security.DigestOutputStream(fos, digest) : null;
                     ZipOutputStream zos = new ZipOutputStream(digestOut != null ? digestOut : fos)) {
                    zipDirectory(worldFolder, worldFolder, zos);
                }

                long size = Files.size(zipFile);
                String sha256 = digest != null ? toHex(digest.digest()) : null;
                if (sha256 != null) {
                    Files.writeString(sidecarFor(zipFile), sha256);
                }
                AppLogger.get().info(TAG, "Backed up " + worldName + " to " + zipFile + " (" + size + " bytes)");
                pruneOldBackups(settings, worldName);
                return new BackupInfo(worldName, zipFile, Instant.ofEpochMilli(millis), size, sha256);
            } catch (IOException e) {
                throw new RuntimeException("Backup failed: " + e.getMessage(), e);
            }
        }, backgroundExecutor);
    }

    /** All backups found on disk, newest first. Never throws for a missing/empty backups folder. */
    public List<BackupInfo> listBackups(LauncherSettings settings) {
        Path dir = backupsDir(settings);
        List<BackupInfo> result = new ArrayList<>();
        if (!Files.isDirectory(dir)) return result;
        try (var stream = Files.list(dir)) {
            stream.filter(p -> p.toString().endsWith(".zip")).forEach(p -> {
                BackupInfo info = parse(p);
                if (info != null) result.add(info);
            });
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not list backups in " + dir + ": " + e.getMessage());
        }
        result.sort(Comparator.comparing((BackupInfo b) -> b.createdAt).reversed());
        return result;
    }

    /** Only the backups for one world, newest first. */
    public List<BackupInfo> listBackups(LauncherSettings settings, String worldName) {
        return listBackups(settings).stream().filter(b -> b.worldName.equals(worldName)).toList();
    }

    /**
     * Restores a backup into {@code destinationWorldFolder}. If the destination already exists
     * and {@code overwrite} is false, this throws rather than touching anything - callers must
     * get explicit confirmation from the user and pass {@code overwrite = true} themselves.
     */
    public CompletableFuture<Void> restoreBackup(BackupInfo backup, Path destinationWorldFolder, boolean overwrite) {
        return CompletableFuture.runAsync(() -> {
            if (Files.exists(destinationWorldFolder) && !overwrite) {
                throw new IllegalStateException(
                        "Restoring would overwrite the existing world at " + destinationWorldFolder
                                + ". Pass overwrite=true only after the user has explicitly confirmed this.");
            }
            try {
                if (Files.exists(destinationWorldFolder)) {
                    deleteRecursively(destinationWorldFolder);
                }
                Files.createDirectories(destinationWorldFolder);
                extractZip(backup.zipFile, destinationWorldFolder);
                AppLogger.get().info(TAG, "Restored " + backup.worldName + " from " + backup.zipFile
                        + " into " + destinationWorldFolder);
            } catch (IOException e) {
                throw new RuntimeException("Restore failed: " + e.getMessage(), e);
            }
        }, backgroundExecutor);
    }

    /** Recomputes the zip's SHA-256 and compares it to what was recorded at backup time. */
    public boolean verifyIntegrity(BackupInfo backup) {
        if (backup.sha256 == null) return true; // nothing recorded to check against (older/unknown backup)
        try {
            MessageDigest digest = newSha256();
            if (digest == null) return true;
            try (InputStream in = Files.newInputStream(backup.zipFile)) {
                byte[] buf = new byte[8192];
                int read;
                while ((read = in.read(buf)) != -1) digest.update(buf, 0, read);
            }
            return toHex(digest.digest()).equals(backup.sha256);
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not verify backup " + backup.zipFile + ": " + e.getMessage());
            return false;
        }
    }

    public boolean deleteBackup(BackupInfo backup) {
        try {
            Files.deleteIfExists(sidecarFor(backup.zipFile));
            return Files.deleteIfExists(backup.zipFile);
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not delete backup " + backup.zipFile + ": " + e.getMessage());
            return false;
        }
    }

    private static Path sidecarFor(Path zipFile) {
        return zipFile.resolveSibling(zipFile.getFileName().toString() + ".sha256");
    }

    /** Keeps only the newest {@code settings.maxBackupsPerWorld} backups for a world; 0 = keep all. */
    public void pruneOldBackups(LauncherSettings settings, String worldName) {
        int keep = settings != null ? settings.maxBackupsPerWorld : 10;
        if (keep <= 0) return;
        List<BackupInfo> existing = listBackups(settings, worldName); // newest first
        for (int i = keep; i < existing.size(); i++) {
            deleteBackup(existing.get(i));
        }
    }

    /**
     * Starts a recurring automatic backup of {@code worldFolder} every {@code interval}. Returns
     * the {@link ScheduledFuture} so the caller can cancel it (e.g. when the user turns the
     * setting off or closes the instance). {@code onBackup}/{@code onError} are invoked on
     * whatever thread the scheduler uses - callers touching JavaFX nodes must hop back to the FX
     * thread themselves.
     */
    public ScheduledFuture<?> scheduleAutoBackup(ScheduledExecutorService scheduler, LauncherSettings settings,
                                                  Path worldFolder, String worldName, long interval, TimeUnit unit,
                                                  java.util.function.Consumer<BackupInfo> onBackup,
                                                  java.util.function.Consumer<Throwable> onError) {
        return scheduler.scheduleWithFixedDelay(() -> {
            try {
                BackupInfo info = createBackup(settings, worldFolder, worldName).join();
                if (onBackup != null) onBackup.accept(info);
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Scheduled backup of " + worldName + " failed: " + e.getMessage());
                if (onError != null) onError.accept(e);
            }
        }, interval, interval, unit);
    }

    // ───────────────────────────── internals ─────────────────────────────

    private static void zipDirectory(Path root, Path current, ZipOutputStream zos) throws IOException {
        try (var entries = Files.list(current)) {
            for (Path p : (Iterable<Path>) entries::iterator) {
                String relative = root.relativize(p).toString().replace('\\', '/');
                if (Files.isDirectory(p)) {
                    zos.putNextEntry(new ZipEntry(relative + "/"));
                    zos.closeEntry();
                    zipDirectory(root, p, zos);
                } else {
                    zos.putNextEntry(new ZipEntry(relative));
                    Files.copy(p, zos);
                    zos.closeEntry();
                }
            }
        }
    }

    /** Extracts a zip, rejecting any entry whose path would land outside {@code destDir} ("zip slip"). */
    private static void extractZip(Path zipFile, Path destDir) throws IOException {
        Path normalizedDest = destDir.normalize().toAbsolutePath();
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path target = normalizedDest.resolve(entry.getName()).normalize();
                if (!target.startsWith(normalizedDest)) {
                    throw new IOException("Refusing to extract entry outside the destination folder: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(zis, target, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.delete(p); } catch (IOException ignored) { /* best effort */ }
            });
        }
    }

    private static BackupInfo parse(Path zipFile) {
        Matcher m = BACKUP_FILE_NAME.matcher(zipFile.getFileName().toString());
        if (!m.matches()) return null;
        String worldName = m.group(1);
        long millis;
        try {
            millis = Long.parseLong(m.group(2));
        } catch (NumberFormatException e) {
            return null;
        }
        long size;
        try {
            size = Files.size(zipFile);
        } catch (IOException e) {
            size = 0;
        }
        String sha256 = null;
        Path sidecar = sidecarFor(zipFile);
        if (Files.isRegularFile(sidecar)) {
            try {
                sha256 = Files.readString(sidecar).strip();
            } catch (IOException ignored) {
                // no recorded checksum - verifyIntegrity() treats null as "nothing to check"
            }
        }
        return new BackupInfo(worldName, zipFile, Instant.ofEpochMilli(millis), size, sha256);
    }

    private static String sanitize(String name) {
        String cleaned = name == null ? "world" : name.replaceAll("[^a-zA-Z0-9._-]", "_");
        return cleaned.isBlank() ? "world" : cleaned;
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            return null; // every standard JVM has SHA-256; this is just defensive
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
