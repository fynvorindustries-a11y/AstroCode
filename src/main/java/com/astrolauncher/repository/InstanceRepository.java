package com.astrolauncher.repository;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.util.PathResolver;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads and saves launcher instances as JSON in the app-data directory ({@code instances.json}),
 * mirroring {@link SettingsRepository}: a corrupted file is backed up and loading falls back to
 * an empty list instead of crashing the launcher.
 */
public final class InstanceRepository {

    private static final String TAG = "InstanceRepository";
    private static final Type LIST_TYPE = new TypeToken<List<LauncherInstance>>() { }.getType();

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path instancesFile;

    public InstanceRepository() {
        this.instancesFile = PathResolver.launcherDataDir().resolve("instances.json");
    }

    public synchronized List<LauncherInstance> load() {
        try {
            Files.createDirectories(instancesFile.getParent());
        } catch (IOException e) {
            AppLogger.get().error(TAG, "Could not create data directory", e);
        }
        if (!Files.exists(instancesFile)) {
            return new ArrayList<>();
        }
        try {
            String json = Files.readString(instancesFile);
            if (json == null || json.isBlank()) {
                return new ArrayList<>();
            }
            List<LauncherInstance> list = gson.fromJson(json, LIST_TYPE);
            return list != null ? list : new ArrayList<>();
        } catch (Exception e) {
            // Keep the bad file for inspection instead of silently overwriting the player's instances.
            try {
                Path backup = instancesFile.resolveSibling("instances.json.bak-" + System.currentTimeMillis());
                Files.copy(instancesFile, backup, StandardCopyOption.REPLACE_EXISTING);
                AppLogger.get().error(TAG, "instances.json was unreadable; backed up to " + backup, e);
            } catch (IOException io) {
                AppLogger.get().error(TAG, "Could not back up unreadable instances.json", io);
            }
            return new ArrayList<>();
        }
    }

    public synchronized void save(List<LauncherInstance> instances) {
        try {
            Files.createDirectories(instancesFile.getParent());
            Path tmp = instancesFile.resolveSibling("instances.json.tmp");
            Files.writeString(tmp, gson.toJson(instances != null ? instances : List.of()));
            try {
                Files.move(tmp, instancesFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailed) {
                Files.move(tmp, instancesFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            AppLogger.get().error(TAG, "Could not save instances", e);
        }
    }
}
