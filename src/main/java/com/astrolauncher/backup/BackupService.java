package com.astrolauncher.backup;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * World backups as verified zip files.
 *
 * <ul>
 *   <li>A backup is written to a {@code .partial} file and only renamed into place once complete, so an
 *       interrupted backup never looks like a valid one.</li>
 *   <li>Every backup carries a manifest with the SHA-256 and size of each file; {@link #verify} re-reads the zip
 *       and checks them.</li>
 *   <li>{@link #restore} verifies first, never deletes anything, and never overwrites a world unless the caller
 *       explicitly allows it, and even then the old world is renamed, not removed.</li>
 * </ul>
 */
public final class BackupService {

    public static final String MANIFEST_NAME = "astro-backup.json";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Info(String world, Path file, Instant created, long sizeBytes) {}

    public interface Progress { void update(long bytesDone, long bytesTotal, String currentFile); }

    public record VerifyResult(boolean ok, List<String> problems) {}

    /** Thrown by {@link #restore} when the target world exists and replacing was not allowed. */
    public static final class TargetExistsException extends IOException {
        private final Path target;
        public TargetExistsException(Path target) {
            super("A world named '" + target.getFileName() + "' already exists");
            this.target = target;
        }
        public Path target() { return target; }
    }

    public record BatchResult(List<Info> backedUp, Map<String, String> skipped, Map<String, String> failed) {}

    private static final class Manifest {
        int format = 1;
        String world;
        String created;
        List<Entry> files = new ArrayList<>();
    }
    private static final class Entry {
        String path;
        long size;
        String sha256;
    }

    private final Path root;

    public BackupService(Path backupRoot) {
        this.root = backupRoot;
    }

    public Path root() { return root; }

    // ── create ──────────────────────────────────────────────────────────────────

    public Info backupWorld(Path worldDir, Progress progress) throws IOException {
        if (worldDir == null || !Files.isDirectory(worldDir)) throw new NoSuchFileException(String.valueOf(worldDir), null, "world folder not found");
        String world = worldDir.getFileName().toString();
        Path dir = root.resolve(safeName(world));
        Files.createDirectories(dir);

        Instant now = Instant.now();
        String base = safeName(world) + "-" + STAMP.format(LocalDateTime.ofInstant(now, ZoneId.systemDefault()));
        Path dest = dir.resolve(base + ".zip");
        for (int i = 2; Files.exists(dest); i++) dest = dir.resolve(base + "-" + i + ".zip");
        Path partial = dir.resolve(dest.getFileName() + ".partial");

        long total = totalSize(worldDir);
        long[] done = {0};
        Manifest manifest = new Manifest();
        manifest.world = world;
        manifest.created = now.toString();

        try {
            try (OutputStream os = Files.newOutputStream(partial);
                 ZipOutputStream zip = new ZipOutputStream(os)) {
                zip.setLevel(6);
                List<Path> files = listFiles(worldDir);
                for (Path f : files) {
                    String rel = world + "/" + worldDir.relativize(f).toString().replace('\\', '/');
                    MessageDigest md = sha256();
                    long size = 0;
                    try (InputStream in = Files.newInputStream(f)) {
                        zip.putNextEntry(new ZipEntry(rel));
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            zip.write(buf, 0, n);
                            md.update(buf, 0, n);
                            size += n;
                            done[0] += n;
                        }
                        zip.closeEntry();
                    } catch (NoSuchFileException vanished) {
                        // A file removed while we were reading (the game was running): drop the half-written entry.
                        throw new IOException("A world file changed during backup (is the game running?): " + f.getFileName(), vanished);
                    }
                    Entry e = new Entry();
                    e.path = rel;
                    e.size = size;
                    e.sha256 = HexFormat.of().formatHex(md.digest());
                    manifest.files.add(e);
                    if (progress != null) progress.update(done[0], total, f.getFileName().toString());
                }
                zip.putNextEntry(new ZipEntry(MANIFEST_NAME));
                zip.write(GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            move(partial, dest);
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(partial); } catch (IOException ignored) { }
            throw e;
        }
        return new Info(world, dest, now, Files.size(dest));
    }

<<<<<<< HEAD
    // ── import ──────────────────────────────────────────────────────────────────

    /**
     * Imports a backup made by the old (pre-manifest) Labs backup code: re-reads every entry from
     * {@code legacyZip} and writes a new backup carrying a proper manifest, so it can be verified and restored
     * like any other. The legacy file is never modified or deleted; the caller decides what, if anything, to
     * do with it afterward.
     *
     * @param createdAt when the legacy backup was made (its own file's last-modified time is a reasonable
     *                  default), used only for sorting/display; it does not have to be exact.
     */
    public Info importLegacy(Path legacyZip, String world, Instant createdAt) throws IOException {
        Path dir = root.resolve(safeName(world));
        Files.createDirectories(dir);
        String base = safeName(world) + "-" + STAMP.format(LocalDateTime.ofInstant(createdAt, ZoneId.systemDefault())) + "-imported";
        Path dest = dir.resolve(base + ".zip");
        for (int i = 2; Files.exists(dest); i++) dest = dir.resolve(base + "-" + i + ".zip");
        Path partial = dir.resolve(dest.getFileName() + ".partial");

        Manifest manifest = new Manifest();
        manifest.world = world;
        manifest.created = createdAt.toString();

        try {
            try (ZipFile in = new ZipFile(legacyZip.toFile());
                 OutputStream os = Files.newOutputStream(partial);
                 ZipOutputStream zip = new ZipOutputStream(os)) {
                zip.setLevel(6);
                var entries = in.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (ze.isDirectory()) continue;
                    MessageDigest md = sha256();
                    long size = 0;
                    zip.putNextEntry(new ZipEntry(ze.getName()));
                    try (InputStream es = in.getInputStream(ze)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = es.read(buf)) > 0) {
                            zip.write(buf, 0, n);
                            md.update(buf, 0, n);
                            size += n;
                        }
                    }
                    zip.closeEntry();
                    Entry e = new Entry();
                    e.path = ze.getName();
                    e.size = size;
                    e.sha256 = HexFormat.of().formatHex(md.digest());
                    manifest.files.add(e);
                }
                zip.putNextEntry(new ZipEntry(MANIFEST_NAME));
                zip.write(GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            move(partial, dest);
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(partial); } catch (IOException ignored) { }
            throw e;
        }
        return new Info(world, dest, createdAt, Files.size(dest));
    }

=======
>>>>>>> origin/main
    // ── verify ──────────────────────────────────────────────────────────────────

    public VerifyResult verify(Path backupFile) {
        List<String> problems = new ArrayList<>();
        try (ZipFile zf = new ZipFile(backupFile.toFile())) {
            ZipEntry me = zf.getEntry(MANIFEST_NAME);
            if (me == null) return new VerifyResult(false, List.of("This file is not an Astro backup (no manifest)."));
            Manifest m;
            try (InputStream in = zf.getInputStream(me)) {
                m = GSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), Manifest.class);
            }
            if (m == null || m.files == null) return new VerifyResult(false, List.of("The backup manifest is unreadable."));
            Map<String, Entry> expected = new HashMap<>();
            for (Entry e : m.files) expected.put(e.path, e);

            for (Entry e : m.files) {
                ZipEntry ze = zf.getEntry(e.path);
                if (ze == null) { problems.add("Missing from the backup: " + e.path); continue; }
                MessageDigest md = sha256();
                long size = 0;
                try (InputStream in = zf.getInputStream(ze)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) { md.update(buf, 0, n); size += n; }
                } catch (IOException ex) {
                    problems.add("Unreadable: " + e.path + " (" + ex.getMessage() + ")");
                    continue;
                }
                if (size != e.size) problems.add("Wrong size: " + e.path);
                else if (!HexFormat.of().formatHex(md.digest()).equalsIgnoreCase(e.sha256)) problems.add("Damaged: " + e.path);
                if (problems.size() >= 20) { problems.add("…and possibly more."); break; }
            }
            var entries = zf.entries();
            while (entries.hasMoreElements() && problems.size() < 20) {
                ZipEntry ze = entries.nextElement();
                if (!ze.isDirectory() && !ze.getName().equals(MANIFEST_NAME) && !expected.containsKey(ze.getName())) {
                    problems.add("Unexpected file in the backup: " + ze.getName());
                }
            }
        } catch (IOException | RuntimeException e) {
            return new VerifyResult(false, List.of("Could not read the backup: " + e.getMessage()));
        }
        return new VerifyResult(problems.isEmpty(), problems);
    }

    // ── restore ─────────────────────────────────────────────────────────────────

    /**
     * Restores a backup into {@code savesDir}.
     *
     * @param targetName      folder name for the restored world, or null to use the original name
     * @param replaceExisting false: fail with {@link TargetExistsException} if the target exists.
     *                        true: the existing world is renamed to {@code <name>-before-restore-<time>} first.
     * @return the restored world's folder
     */
    public Path restore(Path backupFile, Path savesDir, String targetName, boolean replaceExisting) throws IOException {
        VerifyResult v = verify(backupFile);
        if (!v.ok()) throw new IOException("The backup failed its integrity check, nothing was restored. " + String.join("; ", v.problems()));

        String world;
        try (ZipFile zf = new ZipFile(backupFile.toFile())) {
            try (InputStream in = zf.getInputStream(zf.getEntry(MANIFEST_NAME))) {
                world = GSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), Manifest.class).world;
            }
        }
        String name = (targetName == null || targetName.isBlank()) ? world : targetName.strip();
        if (name.contains("/") || name.contains("\\") || name.equals("..") || name.equals(".")) throw new IOException("Invalid world name: " + name);

        Files.createDirectories(savesDir);
        Path target = savesDir.resolve(name).normalize();
        if (!target.startsWith(savesDir.normalize())) throw new IOException("Invalid world name: " + name);
        if (Files.exists(target) && !replaceExisting) throw new TargetExistsException(target);

        Path tmp = savesDir.resolve(".astro-restore-" + System.nanoTime());
        Files.createDirectories(tmp);
        try {
            try (ZipFile zf = new ZipFile(backupFile.toFile())) {
                var entries = zf.entries();
                Path extractRoot = tmp.normalize();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (ze.getName().equals(MANIFEST_NAME)) continue;
                    Path out = extractRoot.resolve(ze.getName()).normalize();
                    if (!out.startsWith(extractRoot)) throw new IOException("Unsafe path in backup: " + ze.getName()); // zip-slip
                    if (ze.isDirectory()) { Files.createDirectories(out); continue; }
                    Files.createDirectories(out.getParent());
                    try (InputStream in = zf.getInputStream(ze)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
                }
            }
            Path extractedWorld = tmp.resolve(world);
            if (!Files.isDirectory(extractedWorld)) throw new IOException("The backup does not contain the world folder.");

            if (Files.exists(target)) {
                String stamp = STAMP.format(LocalDateTime.now());
                Path aside = savesDir.resolve(name + "-before-restore-" + stamp);
                for (int i = 2; Files.exists(aside); i++) aside = savesDir.resolve(name + "-before-restore-" + stamp + "-" + i);
                Files.move(target, aside); // never deleted: the player can still open or remove it themselves
            }
            Files.move(extractedWorld, target);
        } finally {
            deleteTree(tmp);
        }
        return target;
    }

    // ── list / prune ────────────────────────────────────────────────────────────

    /** All backups of one world, newest first. */
    public List<Info> list(String world) {
        List<Info> out = new ArrayList<>();
        Path dir = root.resolve(safeName(world));
        if (Files.isDirectory(dir)) out.addAll(scan(dir, world));
        out.sort(Comparator.comparing(Info::created).reversed());
        return out;
    }

    /** All backups of every world, newest first. */
    public List<Info> listAll() {
        List<Info> out = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try (Stream<Path> dirs = Files.list(root)) {
                dirs.filter(Files::isDirectory).forEach(d -> out.addAll(scan(d, d.getFileName().toString())));
            } catch (IOException ignored) { }
        }
        out.sort(Comparator.comparing(Info::created).reversed());
        return out;
    }

    public Info latest() {
        List<Info> all = listAll();
        return all.isEmpty() ? null : all.get(0);
    }

    private List<Info> scan(Path dir, String world) {
        List<Info> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().endsWith(".zip")).forEach(p -> {
                try {
                    out.add(new Info(world, p, Files.getLastModifiedTime(p).toInstant(), Files.size(p)));
                } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
        return out;
    }

    /** Keeps the newest {@code keep} backups of the world and deletes the older ones. Returns how many were removed. */
    public int prune(String world, int keep) {
        if (keep < 1) return 0;
        List<Info> all = list(world);
        int removed = 0;
        for (int i = keep; i < all.size(); i++) {
            try { Files.deleteIfExists(all.get(i).file()); removed++; } catch (IOException ignored) { }
        }
        return removed;
    }

    public boolean delete(Info info) {
        try { return Files.deleteIfExists(info.file()); } catch (IOException e) { return false; }
    }

    // ── batch (automatic backups) ───────────────────────────────────────────────

    /**
     * Backs up every world in {@code savesDir}.
     *
     * @param skipUnchanged   skip a world that has not been modified since its newest backup
     * @param maxWorldBytes   skip worlds larger than this (0 = no limit); they can still be backed up manually
     */
    public BatchResult backupAll(Path savesDir, int keep, boolean skipUnchanged, long maxWorldBytes, Progress progress) {
        List<Info> done = new ArrayList<>();
        Map<String, String> skipped = new LinkedHashMap<>();
        Map<String, String> failed = new LinkedHashMap<>();
        if (savesDir == null || !Files.isDirectory(savesDir)) return new BatchResult(done, skipped, failed);

        List<Path> worlds = new ArrayList<>();
        try (Stream<Path> s = Files.list(savesDir)) {
            s.filter(p -> Files.isDirectory(p) && Files.isRegularFile(p.resolve("level.dat"))).sorted().forEach(worlds::add);
        } catch (IOException e) {
            return new BatchResult(done, skipped, failed);
        }
        for (Path w : worlds) {
            String name = w.getFileName().toString();
            try {
                if (maxWorldBytes > 0 && totalSize(w) > maxWorldBytes) { skipped.put(name, "larger than the automatic backup limit"); continue; }
                if (skipUnchanged) {
                    List<Info> existing = list(name);
                    if (!existing.isEmpty() && newestModified(w) <= existing.get(0).created().toEpochMilli()) {
                        skipped.put(name, "unchanged since the last backup");
                        continue;
                    }
                }
                done.add(backupWorld(w, progress));
                prune(name, keep);
            } catch (IOException | RuntimeException e) {
                failed.put(name, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }
        return new BatchResult(done, skipped, failed);
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    /** Whether an automatic backup should run now. */
    public static boolean isDue(long lastRunEpochMs, int intervalHours, long nowEpochMs) {
        if (intervalHours <= 0) return true;
        return lastRunEpochMs <= 0 || nowEpochMs - lastRunEpochMs >= intervalHours * 3_600_000L;
    }

    private static List<Path> listFiles(Path worldDir) throws IOException {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(worldDir)) {
            s.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().equals("session.lock"))
                    .sorted()
                    .forEach(out::add);
        }
        return out;
    }

    private static long totalSize(Path dir) throws IOException {
        long t = 0;
        for (Path p : listFiles(dir)) {
            try { t += Files.size(p); } catch (IOException ignored) { }
        }
        return t;
    }

    static long newestModified(Path dir) {
        long newest = 0;
        try {
            for (Path p : listFiles(dir)) newest = Math.max(newest, Files.getLastModifiedTime(p).toMillis());
        } catch (IOException ignored) { }
        return newest;
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    private static void deleteTree(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) { } });
        } catch (IOException ignored) { }
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** A world folder name made safe to use as a backup folder name. */
    static String safeName(String name) {
        String s = name.replaceAll("[\\\\/:*?\"<>|]", "_").strip();
        return s.isEmpty() ? "world" : s;
    }
}
