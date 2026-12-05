package com.astrolauncher.backup;

import java.nio.file.Path;
import java.time.Instant;

/**
 * One backup archive on disk: a zipped snapshot of a single world/save folder at a point in
 * time, plus the metadata {@link BackupService} needs to list, verify and restore it without
 * having to re-read the whole archive.
 */
public final class BackupInfo {

    public final String worldName;
    public final Path zipFile;
    public final Instant createdAt;
    public final long sizeBytes;
    /** SHA-256 of the zip file at creation time, as lowercase hex. Null if it couldn't be computed. */
    public final String sha256;

    public BackupInfo(String worldName, Path zipFile, Instant createdAt, long sizeBytes, String sha256) {
        this.worldName = worldName;
        this.zipFile = zipFile;
        this.createdAt = createdAt;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
    }

    public String displayName() {
        return worldName + " \u2014 " + createdAt;
    }
}
