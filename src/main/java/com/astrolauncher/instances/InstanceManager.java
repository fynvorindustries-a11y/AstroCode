package com.astrolauncher.instances;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.model.LauncherSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.io.BufferedInputStream;
import java.nio.charset.StandardCharsets;
import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Folder-level operations for launcher instances: isolated game folders under
 * {@code <minecraft>/instances/<slug>}, folder scaffolding mirroring what the game/modpack
 * pipeline expects, duplication, and discovery of pre-existing modpack instance folders
 * (created by {@code ModpackSupport.prepare}) so they can be adopted into the manager.
 * Pure filesystem work — callers run the heavier operations off the FX thread.
 */
public final class InstanceManager {

    private static final String TAG = "InstanceManager";

    /** Subfolders every instance gets up-front so first launch feels complete. */
    private static final String[] SCAFFOLD = {"mods", "saves", "resourcepacks", "shaderpacks", "screenshots", "config"};

    private InstanceManager() {
    }

    /** Root folder holding all instance game directories. */
    public static Path instancesRoot(LauncherSettings settings) {
        return Path.of(settings.minecraftDirectory).resolve("instances");
    }

    /** Filesystem-safe slug for an instance name ("My Pack!" -> "my-pack"). */
    public static String slugify(String name) {
        String base = name == null ? "" : name.toLowerCase(Locale.ROOT).trim().replaceAll("[^a-z0-9]+", "-");
        base = base.replaceAll("^-+|-+$", "");
        return base.isEmpty() ? "instance" : base;
    }

    /** A slug that does not collide with an existing folder or a registered instance directory. */
    public static String uniqueSlug(LauncherSettings settings, String name, List<LauncherInstance> existing) {
        Set<String> taken = new HashSet<>();
        Path root = instancesRoot(settings);
        if (Files.isDirectory(root)) {
            try (Stream<Path> dirs = Files.list(root)) {
                dirs.filter(Files::isDirectory).forEach(d -> taken.add(d.getFileName().toString()));
            } catch (IOException e) {
                AppLogger.get().warn(TAG, "Could not list instances folder: " + e.getMessage());
            }
        }
        if (existing != null) {
            for (LauncherInstance inst : existing) {
                if (inst.gameDirectory != null) {
                    Path p = Path.of(inst.gameDirectory).getFileName();
                    if (p != null) taken.add(p.toString());
                }
            }
        }
        String base = slugify(name);
        String candidate = base;
        int n = 2;
        while (taken.contains(candidate)) {
            candidate = base + "-" + (n++);
        }
        return candidate;
    }

    /** Creates a fresh instance entry + its folder scaffold. Does not persist; the caller saves. */
    public static LauncherInstance create(LauncherSettings settings, String name, String versionId,
                                          List<LauncherInstance> existing) throws IOException {
        Path dir = instancesRoot(settings).resolve(uniqueSlug(settings, name, existing));
        LauncherInstance inst = new LauncherInstance(UUID.randomUUID().toString(), name.trim(), versionId, dir.toString());
        inst.createdAtMs = System.currentTimeMillis();
        ensureFolder(inst);
        return inst;
    }

    /** Creates the instance folder and its standard subfolders if missing. Safe to call repeatedly. */
    public static void ensureFolder(LauncherInstance inst) throws IOException {
        Path dir = Path.of(inst.gameDirectory);
        Files.createDirectories(dir);
        for (String sub : SCAFFOLD) {
            Files.createDirectories(dir.resolve(sub));
        }
    }

    /**
     * Copies an instance: new entry (caller persists it) plus a full recursive copy of the folder.
     * Playtime/history reset; per-instance settings carry over.
     */
    public static LauncherInstance duplicate(LauncherSettings settings, LauncherInstance src,
                                             List<LauncherInstance> existing) throws IOException {
        String newName = (src.name == null || src.name.isBlank() ? "Instance" : src.name) + " copy";
        Path dir = instancesRoot(settings).resolve(uniqueSlug(settings, newName, existing));
        copyTree(Path.of(src.gameDirectory), dir);
        LauncherInstance copy = new LauncherInstance(UUID.randomUUID().toString(), newName, src.versionId, dir.toString());
        copy.ramMbOverride = src.ramMbOverride;
        copy.jvmArgsExtra = src.jvmArgsExtra;
        copy.windowWidth = src.windowWidth;
        copy.windowHeight = src.windowHeight;
        copy.fullscreen = src.fullscreen;
        copy.serverAddressAutoJoin = src.serverAddressAutoJoin;
        copy.accountId = src.accountId;
        copy.notes = src.notes;
        copy.tags = src.tags == null ? null : new ArrayList<>(src.tags);
        copy.pinned = false; // a copy starts unpinned so the original keeps its top spot
        if (src.iconPath != null && !src.iconPath.isBlank()) {
            try {
                Path rel = Path.of(src.gameDirectory).relativize(Path.of(src.iconPath));
                Path copiedIcon = dir.resolve(rel);
                if (Files.isRegularFile(copiedIcon)) copy.iconPath = copiedIcon.toString();
            } catch (Exception ignored) {
                // icon path outside the folder: the copy just uses the automatic tile
            }
        }
        copy.createdAtMs = System.currentTimeMillis();
        copy.imported = src.imported;
        ensureFolder(copy);
        return copy;
    }

    /**
     * Finds modpack instance folders already on disk (under {@code instances/}) that are not
     * registered yet and adopts them as entries. Version is unknown from the folder alone, so the
     * caller supplies the current default version; the player can correct it in Edit.
     */
    public static List<LauncherInstance> discoverUnregistered(LauncherSettings settings,
                                                              List<LauncherInstance> existing,
                                                              String fallbackVersionId) throws IOException {
        Path root = instancesRoot(settings);
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        Set<String> known = new HashSet<>();
        if (existing != null) {
            for (LauncherInstance inst : existing) {
                if (inst.gameDirectory != null) known.add(Path.of(inst.gameDirectory).toAbsolutePath().normalize().toString());
            }
        }
        try (Stream<Path> dirs = Files.list(root)) {
            return dirs.filter(Files::isDirectory)
                    .filter(d -> !known.contains(d.toAbsolutePath().normalize().toString()))
                    .sorted(Comparator.comparing(d -> d.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .map(d -> {
                        LauncherInstance inst = new LauncherInstance(
                                UUID.randomUUID().toString(), d.getFileName().toString(), fallbackVersionId, d.toString());
                        inst.createdAtMs = System.currentTimeMillis();
                        inst.imported = true;
                        return inst;
                    })
                    .collect(Collectors.toList());
        }
    }

    /** Number of entries in the instance's mods folder (jars etc.), for the card subtitle. */
    public static int modCount(LauncherInstance inst) {
        Path mods = Path.of(inst.gameDirectory).resolve("mods");
        if (!Files.isDirectory(mods)) return 0;
        try (Stream<Path> entries = Files.list(mods)) {
            return (int) entries.filter(Files::isRegularFile).count();
        } catch (IOException e) {
            return 0;
        }
    }

    /** All mod files in the instance's mods folder (enabled and disabled), name-sorted. */
    public static List<Path> modFiles(LauncherInstance inst) {
        Path mods = Path.of(inst.gameDirectory).resolve("mods");
        if (!Files.isDirectory(mods)) return List.of();
        try (Stream<Path> entries = Files.list(mods)) {
            return entries.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** A mod is enabled when its file does not end in .disabled (the standard launcher convention). */
    public static boolean isModEnabled(Path modFile) {
        return !modFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".disabled");
    }

    /** Enables/disables a mod by renaming .jar <-> .jar.disabled. No-op if already in that state. */
    public static void setModEnabled(Path modFile, boolean enabled) throws IOException {
        String name = modFile.getFileName().toString();
        boolean disabled = name.toLowerCase(Locale.ROOT).endsWith(".disabled");
        if (enabled == !disabled) return;
        Path target = enabled
                ? modFile.resolveSibling(name.substring(0, name.length() - ".disabled".length()))
                : modFile.resolveSibling(name + ".disabled");
        if (Files.exists(target)) {
            throw new IOException("A file named " + target.getFileName() + " already exists");
        }
        Files.move(modFile, target);
    }

    /**
     * Zips a folder tree (entry names use '/'). The instance's own {@code .astro/backups}
     * folder is skipped so backups never contain snapshots of themselves. Blocking — run
     * off the FX thread.
     */
    public static void zipFolder(Path sourceDir, Path zipFile) throws IOException {
        Path backupsDir = sourceDir.resolve(".astro").resolve("backups");
        if (zipFile.getParent() != null) Files.createDirectories(zipFile.getParent());
        try (OutputStream fos = Files.newOutputStream(zipFile);
             BufferedOutputStream bos = new BufferedOutputStream(fos);
             ZipOutputStream zos = new ZipOutputStream(bos);
             Stream<Path> walk = Files.walk(sourceDir)) {
            for (Path entry : walk.toList()) {
                if (entry.startsWith(backupsDir)) continue;
                if (entry.equals(zipFile)) continue;
                String name = sourceDir.relativize(entry).toString().replace('\\', '/');
                if (name.isEmpty()) continue;
                if (Files.isDirectory(entry)) {
                    zos.putNextEntry(new ZipEntry(name + "/"));
                } else {
                    zos.putNextEntry(new ZipEntry(name));
                    try (BufferedInputStream in = new BufferedInputStream(Files.newInputStream(entry))) {
                        in.transferTo(zos);
                    }
                }
                zos.closeEntry();
            }
        }
    }

    /**
     * Unzips into {@code destDir} (created if needed), refusing any entry that would escape
     * the destination (zip-slip). Blocking — run off the FX thread.
     */
    public static void unzipFolder(Path zipFile, Path destDir) throws IOException {
        Files.createDirectories(destDir);
        Path root = destDir.toAbsolutePath().normalize();
        try (ZipFile zf = new ZipFile(zipFile.toFile())) {
            var entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root)) {
                    throw new IOException("Blocked unsafe zip entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    if (target.getParent() != null) Files.createDirectories(target.getParent());
                    try (BufferedInputStream in = new BufferedInputStream(zf.getInputStream(entry))) {
                        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        }
    }

    /**
     * Zips only the named subfolders of a tree (entry names keep their relative paths),
     * plus one text entry at the root when {@code manifestJson} is given. Used for Time
     * Machine snapshots (mods/saves/config) so pre-launch snapshots stay small. Blocking.
     */
    public static void zipSubfolders(Path sourceDir, Path zipFile, String manifestJson, String... subfolders)
            throws IOException {
        if (zipFile.getParent() != null) Files.createDirectories(zipFile.getParent());
        try (OutputStream fos = Files.newOutputStream(zipFile);
             BufferedOutputStream bos = new BufferedOutputStream(fos);
             ZipOutputStream zos = new ZipOutputStream(bos)) {
            if (manifestJson != null) {
                zos.putNextEntry(new ZipEntry("astro-timeline.json"));
                zos.write(manifestJson.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            for (String sub : subfolders) {
                Path base = sourceDir.resolve(sub);
                if (!Files.isDirectory(base)) continue;
                try (Stream<Path> walk = Files.walk(base)) {
                    for (Path entry : walk.toList()) {
                        String name = sourceDir.relativize(entry).toString().replace('\\', '/');
                        if (name.isEmpty()) continue;
                        if (Files.isDirectory(entry)) {
                            zos.putNextEntry(new ZipEntry(name + "/"));
                        } else {
                            zos.putNextEntry(new ZipEntry(name));
                            try (BufferedInputStream in = new BufferedInputStream(Files.newInputStream(entry))) {
                                in.transferTo(zos);
                            }
                        }
                        zos.closeEntry();
                    }
                }
            }
        }
    }

    /** Recursively copies a folder tree. Used by duplicate; sizes are player-sized, run off-thread. */
    public static void copyTree(Path src, Path dst) throws IOException {
        if (!Files.exists(src)) {
            Files.createDirectories(dst);
            return;
        }
        try (Stream<Path> walk = Files.walk(src)) {
            for (Path p : walk.toList()) {
                Path target = dst.resolve(src.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** Recursively deletes a folder tree (only used after explicit confirmation in the UI). */
    public static void deleteTree(Path dir) throws IOException {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }
}
