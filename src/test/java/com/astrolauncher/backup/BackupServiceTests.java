package com.astrolauncher.backup;

import static org.junit.jupiter.api.Assertions.*;

import com.astrolauncher.model.LauncherSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupServiceTests {

    @TempDir
    Path tempDir;

    private final Executor directExecutor = Runnable::run; // deterministic, synchronous for tests
    private BackupService service;
    private LauncherSettings settings;
    private Path worldFolder;

    @BeforeEach
    void setUp() throws IOException {
        service = new BackupService(directExecutor);
        settings = new LauncherSettings();
        settings.backupDirectory = tempDir.resolve("backups").toString();

        worldFolder = tempDir.resolve("saves").resolve("MyWorld");
        Files.createDirectories(worldFolder.resolve("region"));
        Files.writeString(worldFolder.resolve("level.dat"), "fake level data");
        Files.writeString(worldFolder.resolve("region").resolve("r.0.0.mca"), "fake region data");
    }

    @Test
    void createBackupProducesAZipWithRecoverableContent() throws Exception {
        BackupInfo info = service.createBackup(settings, worldFolder, "MyWorld").get();
        assertTrue(Files.isRegularFile(info.zipFile));
        assertTrue(info.sizeBytes > 0);
        assertNotNull(info.sha256);
        assertEquals("MyWorld", info.worldName);
    }

    @Test
    void listBackupsFindsWhatWasCreated() throws Exception {
        service.createBackup(settings, worldFolder, "MyWorld").get();
        List<BackupInfo> backups = service.listBackups(settings);
        assertEquals(1, backups.size());
        assertEquals("MyWorld", backups.get(0).worldName);
    }

    @Test
    void restoreRefusesToOverwriteWithoutExplicitConfirmation() throws Exception {
        BackupInfo info = service.createBackup(settings, worldFolder, "MyWorld").get();
        // worldFolder already exists (it's the source) - restoring onto it without overwrite=true must refuse.
        Exception ex = assertThrows(Exception.class,
                () -> service.restoreBackup(info, worldFolder, false).get());
        assertTrue(ex.getCause() instanceof IllegalStateException);
    }

    @Test
    void restoreWithConfirmationRecreatesTheWorldContent() throws Exception {
        BackupInfo info = service.createBackup(settings, worldFolder, "MyWorld").get();
        Path restoreTarget = tempDir.resolve("restored-world");
        service.restoreBackup(info, restoreTarget, true).get();

        assertTrue(Files.isRegularFile(restoreTarget.resolve("level.dat")));
        assertEquals("fake level data", Files.readString(restoreTarget.resolve("level.dat")));
        assertTrue(Files.isRegularFile(restoreTarget.resolve("region").resolve("r.0.0.mca")));
    }

    @Test
    void verifyIntegrityDetectsTampering() throws Exception {
        BackupInfo info = service.createBackup(settings, worldFolder, "MyWorld").get();
        assertTrue(service.verifyIntegrity(info));

        // Corrupt the zip after the fact.
        Files.write(info.zipFile, new byte[]{0, 1, 2, 3});
        assertFalse(service.verifyIntegrity(info));
    }

    @Test
    void checksumSurvivesBeingReloadedFromDisk() throws Exception {
        service.createBackup(settings, worldFolder, "MyWorld").get();
        // Simulate a fresh app start: a brand-new BackupService instance, re-listing from disk.
        BackupInfo reloaded = new BackupService(directExecutor).listBackups(settings).get(0);
        assertNotNull(reloaded.sha256, "checksum should be persisted in a sidecar file, not just in memory");
        assertTrue(service.verifyIntegrity(reloaded));
    }

    @Test
    void pruneKeepsOnlyTheNewestBackupsPerWorld() throws Exception {
        settings.maxBackupsPerWorld = 2;
        for (int i = 0; i < 4; i++) {
            service.createBackup(settings, worldFolder, "MyWorld").get();
            Thread.sleep(5); // ensure distinct epoch-millis timestamps in the file names
        }
        List<BackupInfo> remaining = service.listBackups(settings, "MyWorld");
        assertEquals(2, remaining.size());
    }

    @Test
    void deleteBackupRemovesBothZipAndSidecar() throws Exception {
        BackupInfo info = service.createBackup(settings, worldFolder, "MyWorld").get();
        Path sidecar = info.zipFile.resolveSibling(info.zipFile.getFileName().toString() + ".sha256");
        assertTrue(Files.exists(sidecar));

        assertTrue(service.deleteBackup(info));
        assertFalse(Files.exists(info.zipFile));
        assertFalse(Files.exists(sidecar));
    }
}
