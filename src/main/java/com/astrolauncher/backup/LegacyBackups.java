package com.astrolauncher.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finds backups made by the launcher's original, pre-{@link BackupService} backup code (plain zips under
 * {@code <minecraftDir>/astro-backups/<world>/}, checksummed with an external {@code .sha256} sidecar instead
 * of an embedded manifest). Read-only: nothing here modifies or deletes those files. {@link BackupService#importLegacy}
 * does the actual import once the player asks for it.
 */
public final class LegacyBackups {

    private LegacyBackups() {}

    public record Found(Path zip, String world, Instant createdAt, long sizeBytes) {}

    public static List<Found> scan(Path minecraftDir) {
        List<Found> out = new ArrayList<>();
        if (minecraftDir == null) return out;
        Path root = minecraftDir.resolve("astro-backups");
        if (!Files.isDirectory(root)) return out;
        try (Stream<Path> worlds = Files.list(root)) {
            for (Path worldDir : worlds.filter(Files::isDirectory).toList()) {
                try (Stream<Path> zips = Files.list(worldDir)) {
                    for (Path z : zips.filter(p -> p.getFileName().toString().endsWith(".zip")).toList()) {
                        out.add(new Found(z, worldDir.getFileName().toString(), modified(z), sizeOf(z)));
                    }
                } catch (IOException ignored) { }
            }
        } catch (IOException ignored) { }
        return out;
    }

    /** {@code found} minus anything whose path is already in {@code alreadyImported}. */
    public static List<Found> notYetImported(List<Found> found, List<String> alreadyImported) {
        List<Found> out = new ArrayList<>();
        for (Found f : found) {
            if (!alreadyImported.contains(f.zip().toAbsolutePath().toString())) out.add(f);
        }
        return out;
    }

    private static Instant modified(Path p) {
        try { return Files.getLastModifiedTime(p).toInstant(); } catch (IOException e) { return Instant.now(); }
    }

    private static long sizeOf(Path p) {
        try { return Files.size(p); } catch (IOException e) { return 0; }
    }
}
