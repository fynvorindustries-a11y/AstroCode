package com.astrolauncher.diagnostics;

import com.astrolauncher.backup.BackupService;
import com.astrolauncher.diagnostics.AstroHealth.Check;
import com.astrolauncher.diagnostics.AstroHealth.Input;
import com.astrolauncher.diagnostics.AstroHealth.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AstroHealthTest {

    @TempDir Path mc;

    @BeforeEach void setUp() throws IOException { Files.createDirectories(mc); }

    private Input input(String version, Integer java, int min, int max, long sys) {
        return new Input(mc, mc, version, java, null, min, max, sys, mc.resolve("backups"));
    }

    private static Check get(List<Check> cs, String id) {
        return cs.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private void installVersion(String id, int javaMajor, String libsJson) throws IOException {
        Path v = Files.createDirectories(mc.resolve("versions").resolve(id));
        Files.writeString(v.resolve(id + ".json"),
                "{\"id\":\"" + id + "\",\"assets\":\"12\",\"javaVersion\":{\"component\":\"x\",\"majorVersion\":" + javaMajor + "},\"libraries\":" + libsJson + "}");
        Files.writeString(v.resolve(id + ".jar"), "jar");
    }

    @Test void javaTooOldFails() throws IOException {
        installVersion("1.21.1", 21, "[]");
        Check c = get(AstroHealth.run(input("1.21.1", 17, 1024, 4096, 16384)), "java");
        assertEquals(Status.FAIL, c.status());
        assertTrue(c.detail().contains("21") && c.detail().contains("17"));
        assertTrue(c.recommendation().contains("21"));
    }

    @Test void javaOkAndMissingJava() throws IOException {
        installVersion("1.21.1", 21, "[]");
        assertEquals(Status.OK, get(AstroHealth.run(input("1.21.1", 21, 1024, 4096, 16384)), "java").status());
        assertEquals(Status.FAIL, get(AstroHealth.run(input("1.21.1", null, 1024, 4096, 16384)), "java").status());
    }

    @Test void newJavaForOldVersionIsOnlyAWarning() throws IOException {
        installVersion("1.12.2", 8, "[]");
        assertEquals(Status.WARN, get(AstroHealth.run(input("1.12.2", 21, 1024, 4096, 16384)), "java").status());
    }

    @Test void notInstalledIsAWarningNotAnError() {
        Check c = get(AstroHealth.run(input("1.99", 21, 1024, 4096, 16384)), "install");
        assertEquals(Status.WARN, c.status());
    }

    @Test void missingLibrariesAreCountedAndPresentOnesPass() throws IOException {
        String libs = "[{\"name\":\"a:b:1\",\"downloads\":{\"artifact\":{\"path\":\"a/b/1/b-1.jar\"}}},"
                + "{\"name\":\"c:d:2\",\"downloads\":{\"artifact\":{\"path\":\"c/d/2/d-2.jar\"}}}]";
        installVersion("1.20.1", 17, libs);
        Check c = get(AstroHealth.run(input("1.20.1", 17, 1024, 4096, 16384)), "install");
        assertEquals(Status.WARN, c.status());
        assertTrue(c.detail().contains("2 of 2"), c.detail());

        for (String p : new String[] { "a/b/1/b-1.jar", "c/d/2/d-2.jar" }) {
            Path f = mc.resolve("libraries").resolve(p);
            Files.createDirectories(f.getParent());
            Files.writeString(f, "x");
        }
        assertEquals(Status.OK, get(AstroHealth.run(input("1.20.1", 17, 1024, 4096, 16384)), "install").status());
    }

    @Test void fabricStyleLibrariesWithoutDownloadBlockUseMavenPaths() throws IOException {
        installVersion("fabric-loader-0.15-1.20.1", 17, "[{\"name\":\"net.fabricmc:fabric-loader:0.15.0\",\"url\":\"https://maven.fabricmc.net/\"}]");
        Check c = get(AstroHealth.run(input("fabric-loader-0.15-1.20.1", 17, 1024, 4096, 16384)), "install");
        assertTrue(c.detail().contains("1 of 1"), c.detail());
        Path f = mc.resolve("libraries/net/fabricmc/fabric-loader/0.15.0/fabric-loader-0.15.0.jar");
        Files.createDirectories(f.getParent());
        Files.writeString(f, "x");
        assertEquals(Status.OK, get(AstroHealth.run(input("fabric-loader-0.15-1.20.1", 17, 1024, 4096, 16384)), "install").status());
    }

    @Test void corruptVersionFileFails() throws IOException {
        Path v = Files.createDirectories(mc.resolve("versions/1.20.1"));
        Files.writeString(v.resolve("1.20.1.json"), "{ this is not json");
        assertEquals(Status.FAIL, get(AstroHealth.run(input("1.20.1", 17, 1024, 4096, 16384)), "install").status());
    }

    @Test void memoryChecks() {
        assertEquals(Status.FAIL, get(AstroHealth.run(input("v", 17, 4096, 2048, 16384)), "memory").status());
        assertEquals(Status.WARN, get(AstroHealth.run(input("v", 17, 1024, 15000, 16384)), "memory").status());
        assertEquals(Status.WARN, get(AstroHealth.run(input("v", 17, 256, 512, 16384)), "memory").status());
        assertEquals(Status.OK, get(AstroHealth.run(input("v", 17, 1024, 4096, 16384)), "memory").status());
    }

    @Test void modsProblemsAreFound() throws IOException {
        Path mods = Files.createDirectories(mc.resolve("mods"));
        Files.writeString(mods.resolve("sodium-0.5.8.jar"), "x");
        Files.writeString(mods.resolve("sodium-0.5.3.jar"), "x");
        Files.createFile(mods.resolve("broken.jar"));
        Check c = get(AstroHealth.run(input("fabric-loader-0.15-1.20.1", 17, 1024, 4096, 16384)), "mods");
        assertEquals(Status.FAIL, c.status());
        assertTrue(c.detail().contains("broken.jar"));
        assertTrue(c.detail().contains("duplicates"));
    }

    @Test void modsWithoutALoaderAreFlagged() throws IOException {
        Path mods = Files.createDirectories(mc.resolve("mods"));
        Files.writeString(mods.resolve("lithium.jar"), "x");
        Check c = get(AstroHealth.run(input("1.20.1", 17, 1024, 4096, 16384)), "mods");
        assertEquals(Status.WARN, c.status());
        assertTrue(c.detail().contains("no mod loader"));
    }

    @Test void backupStatus() throws IOException {
        Path world = Files.createDirectories(mc.resolve("saves/W"));
        Files.writeString(world.resolve("level.dat"), "x");
        assertEquals(Status.WARN, get(AstroHealth.run(input("v", 17, 1024, 4096, 16384)), "backups").status());
        new BackupService(mc.resolve("backups")).backupWorld(world, null);
        assertEquals(Status.OK, get(AstroHealth.run(input("v", 17, 1024, 4096, 16384)), "backups").status());
    }

    @Test void overallIsTheWorstResult() {
        assertEquals(Status.OK, AstroHealth.overall(List.of(new Check("a", "", Status.OK, "", ""))));
        assertEquals(Status.WARN, AstroHealth.overall(List.of(new Check("a", "", Status.OK, "", ""), new Check("b", "", Status.WARN, "", ""))));
        assertEquals(Status.FAIL, AstroHealth.overall(List.of(new Check("a", "", Status.WARN, "", ""), new Check("b", "", Status.FAIL, "", ""))));
    }

    @Test void healthCheckNeverChangesTheInstallation() throws IOException {
        installVersion("1.21.1", 21, "[]");
        long before = Files.walk(mc).count();
        AstroHealth.run(input("1.21.1", 21, 1024, 4096, 16384));
        assertEquals(before, Files.walk(mc).count());
    }
}
