package com.astrolauncher.backup;

import com.astrolauncher.backup.BackupService.BatchResult;
import com.astrolauncher.backup.BackupService.Info;
import com.astrolauncher.backup.BackupService.TargetExistsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BackupServiceTest {

    @TempDir Path tmp;
    Path saves, backups;
    BackupService svc;

    @BeforeEach void setUp() throws IOException {
        saves = Files.createDirectories(tmp.resolve("saves"));
        backups = tmp.resolve("backups");
        svc = new BackupService(backups);
    }

    private Path world(String name, String content) throws IOException {
        Path w = Files.createDirectories(saves.resolve(name));
        Files.writeString(w.resolve("level.dat"), content);
        Files.createDirectories(w.resolve("region"));
        Files.writeString(w.resolve("region/r.0.0.mca"), content + "-region");
        Files.writeString(w.resolve("session.lock"), "locked");
        return w;
    }

    @Test void backupThenVerifyPasses() throws IOException {
        Path w = world("My World", "v1");
        Info info = svc.backupWorld(w, null);
        assertTrue(Files.isRegularFile(info.file()));
        assertTrue(svc.verify(info.file()).ok());
        try (ZipFile zf = new ZipFile(info.file().toFile())) {
            assertNull(zf.getEntry("My World/session.lock"), "session.lock must not be backed up");
            assertNotNull(zf.getEntry("My World/region/r.0.0.mca"));
        }
    }

    @Test void damagedBackupIsDetectedAndNotRestored() throws IOException {
        Info info = svc.backupWorld(world("W", "important data"), null);
        // flip bytes in the middle of the zip
        byte[] b = Files.readAllBytes(info.file());
        for (int i = 40; i < Math.min(80, b.length - 40); i++) b[i] ^= 0x5A;
        Files.write(info.file(), b);
        assertFalse(svc.verify(info.file()).ok());
        assertThrows(IOException.class, () -> svc.restore(info.file(), saves, "Restored", false));
        assertFalse(Files.exists(saves.resolve("Restored")), "nothing may be restored from a damaged backup");
    }

    @Test void restoreNeverOverwritesWithoutPermission() throws IOException {
        Path w = world("W", "original");
        Info info = svc.backupWorld(w, null);
        Files.writeString(w.resolve("level.dat"), "changed after backup");

        TargetExistsException ex = assertThrows(TargetExistsException.class, () -> svc.restore(info.file(), saves, null, false));
        assertEquals("changed after backup", Files.readString(w.resolve("level.dat")), "existing world must be untouched");
        assertEquals(saves.resolve("W").normalize(), ex.target().normalize());
    }

    @Test void restoreAsNewNameKeepsBothWorlds() throws IOException {
        Path w = world("W", "original");
        Info info = svc.backupWorld(w, null);
        Files.writeString(w.resolve("level.dat"), "newer");
        Path restored = svc.restore(info.file(), saves, "W (restored)", false);
        assertEquals("original", Files.readString(restored.resolve("level.dat")));
        assertEquals("newer", Files.readString(w.resolve("level.dat")));
    }

    @Test void replaceMovesTheOldWorldAsideInsteadOfDeletingIt() throws IOException {
        Path w = world("W", "original");
        Info info = svc.backupWorld(w, null);
        Files.writeString(w.resolve("level.dat"), "newer");
        Path restored = svc.restore(info.file(), saves, null, true);
        assertEquals("original", Files.readString(restored.resolve("level.dat")));
        try (Stream<Path> s = Files.list(saves)) {
            List<Path> aside = s.filter(p -> p.getFileName().toString().startsWith("W-before-restore-")).toList();
            assertEquals(1, aside.size());
            assertEquals("newer", Files.readString(aside.get(0).resolve("level.dat")));
        }
        try (Stream<Path> s = Files.list(saves)) {
            assertTrue(s.noneMatch(p -> p.getFileName().toString().startsWith(".astro-restore")), "temp folder must be cleaned up");
        }
    }

    @Test void maliciousZipCannotWriteOutsideTheSavesFolder() throws IOException {
        Path evil = Files.createDirectories(backups.resolve("Evil")).resolve("evil.zip");
        try (OutputStream os = Files.newOutputStream(evil); ZipOutputStream z = new ZipOutputStream(os)) {
            z.putNextEntry(new ZipEntry("../../escaped.txt"));
            z.write("pwned".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(BackupService.MANIFEST_NAME));
            z.write("{\"format\":1,\"world\":\"Evil\",\"files\":[{\"path\":\"../../escaped.txt\",\"size\":5,\"sha256\":\"x\"}]}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThrows(IOException.class, () -> svc.restore(evil, saves, null, false));
        assertFalse(Files.exists(tmp.resolve("escaped.txt")));
        assertFalse(Files.exists(saves.getParent().resolve("escaped.txt")));
    }

    @Test void interruptedBackupIsNeverListed() throws IOException {
        Path dir = Files.createDirectories(backups.resolve("W"));
        Files.writeString(dir.resolve("W-20260101-000000.zip.partial"), "half a backup");
        assertTrue(svc.list("W").isEmpty());
        assertNull(svc.latest());
    }

    @Test void pruneKeepsTheNewest() throws IOException {
        Path w = world("W", "x");
        for (int i = 0; i < 4; i++) {
            Info info = svc.backupWorld(w, null);
            Files.setLastModifiedTime(info.file(), FileTime.fromMillis(1_700_000_000_000L + i * 1000L));
        }
        assertEquals(4, svc.list("W").size());
        assertEquals(2, svc.prune("W", 2));
        List<Info> left = svc.list("W");
        assertEquals(2, left.size());
        assertTrue(left.get(0).created().isAfter(left.get(1).created()));
    }

    @Test void automaticBackupSkipsUnchangedWorldsAndSeesChanges() throws IOException {
        Path a = world("A", "a");
        world("B", "b");
        BatchResult first = svc.backupAll(saves, 3, true, 0, null);
        assertEquals(2, first.backedUp().size());

        BatchResult second = svc.backupAll(saves, 3, true, 0, null);
        assertEquals(0, second.backedUp().size());
        assertEquals(2, second.skipped().size());

        Files.writeString(a.resolve("level.dat"), "a changed");
        Files.setLastModifiedTime(a.resolve("level.dat"), FileTime.fromMillis(System.currentTimeMillis() + 60_000));
        BatchResult third = svc.backupAll(saves, 3, true, 0, null);
        assertEquals(1, third.backedUp().size());
        assertEquals("A", third.backedUp().get(0).world());
    }

    @Test void automaticBackupSkipsHugeWorlds() throws IOException {
        world("Big", "x".repeat(5000));
        BatchResult r = svc.backupAll(saves, 3, false, 1000, null);
        assertTrue(r.backedUp().isEmpty());
        assertTrue(r.skipped().containsKey("Big"));
    }

    @Test void foldersWithoutLevelDatAreNotWorlds() throws IOException {
        Files.createDirectories(saves.resolve("not-a-world"));
        assertTrue(svc.backupAll(saves, 3, true, 0, null).backedUp().isEmpty());
    }

    @Test void progressIsReported() throws IOException {
        long[] last = {0, 0};
        svc.backupWorld(world("W", "data"), (done, total, file) -> { last[0] = done; last[1] = total; });
        assertTrue(last[1] > 0);
        assertEquals(last[1], last[0]);
    }

    @Test void schedule() {
        long h = 3_600_000L;
        assertTrue(BackupService.isDue(0, 24, 1000));
        assertFalse(BackupService.isDue(1000, 24, 1000 + 23 * h));
        assertTrue(BackupService.isDue(1000, 24, 1000 + 24 * h));
    }
}
