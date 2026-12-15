package com.astrolauncher.store;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.util.PathResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Loads the Astro hats agent (20 wearable hats, drawn on the player's head) into the game JVM through
 * {@code -javaagent:}, exactly like {@link AstroClientSupport}. It is not a mod; nothing is copied into
 * {@code mods}. A second {@code -javaagent:} next to the Astro client / cape agents is fine: the JVM runs each
 * agent's premain independently.
 *
 * <p>Renderers: vanilla Minecraft 1.7-1.12.2, 1.15-1.21.1 and 26.x (see README); other versions and Fabric/Forge log one line and do nothing. On any other version or loader the agent logs one
 * line starting with "[HatsAgent]" and does nothing, so it is always safe to add.
 */
public final class HatsSupport {

    private static final String TAG = "HatsSupport";
    private static final String JAR_PREFIX = "astro-hats-";
    // Own pointer file: AstroClientSupport/CapeSupport share the same "<launcher data>/agent/" directory.
    private static final String POINTER_FILE = "hats-current.txt";
    private static final Pattern SAFE_JAR_NAME = Pattern.compile("^astro-hats-[A-Za-z0-9._-]+\\.jar$");

    static final String BUNDLED_VERSION = "0.4.3";
    static final String BUNDLED_SHA256 = "9725bf69df606f80549d5aa50e28517144a3e1cf6d054454b2f6e00ce941f562";
    private static final String BUNDLED_RESOURCE = "/agent/" + JAR_PREFIX + BUNDLED_VERSION + ".jar";

    private HatsSupport() {}

    /**
     * The JVM argument that loads the hats agent, or null when the client is switched off or the jar is unavailable.
     * Uses the same switch as the Astro client for now; give it its own setting later if you want a separate toggle.
     */
    public static String agentArgument(LauncherSettings settings) {
        if (settings == null || !settings.astroClientEnabled) return null;
        Path jar = ensureAgent();
        if (jar == null) return null;
        return "-javaagent:" + jar.toAbsolutePath();
    }

    /**
     * Extra -D arguments for the agent: keeps its config (equipped hat, key) in the launcher's own folder
     * instead of the user's home directory.
     */
    public static List<String> systemProperties() {
        return List.of("-Dhats.dir=" + PathResolver.launcherDataDir().resolve("hats").toAbsolutePath());
    }

    static Path ensureAgent() {
        Path installed = installedAgent();
        if (installed != null) return installed;
        try (java.io.InputStream in = HatsSupport.class.getResourceAsStream(BUNDLED_RESOURCE)) {
            if (in == null) {
                AppLogger.get().warn(TAG, "The bundled Astro hats agent is missing from the launcher.");
                return null;
            }
            byte[] bytes = in.readAllBytes();
            if (!BUNDLED_SHA256.equals(sha256(bytes))) {
                AppLogger.get().warn(TAG, "The bundled Astro hats agent failed its SHA-256 check; not using it.");
                return null;
            }
            Path dir = agentDir();
            Files.createDirectories(dir);
            Path target = dir.resolve(JAR_PREFIX + BUNDLED_VERSION + ".jar");
            if (!(Files.isRegularFile(target) && BUNDLED_SHA256.equals(sha256(Files.readAllBytes(target))))) {
                Path tmp = dir.resolve(target.getFileName() + ".part");
                Files.write(tmp, bytes);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                AppLogger.get().info(TAG, "Unpacked the bundled Astro hats agent " + BUNDLED_VERSION);
            }
            Files.writeString(dir.resolve(POINTER_FILE), target.getFileName().toString(), StandardCharsets.UTF_8);
            removeOtherBuilds(dir, target.getFileName().toString());
            return target;
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not unpack the bundled Astro hats agent: " + e.getMessage());
            return null;
        }
    }

    private static Path agentDir() { return PathResolver.launcherDataDir().resolve("agent"); }

    private static Path installedAgent() {
        try {
            Path pointer = agentDir().resolve(POINTER_FILE);
            if (!Files.isRegularFile(pointer)) return null;
            String name = Files.readString(pointer, StandardCharsets.UTF_8).trim();
            if (!SAFE_JAR_NAME.matcher(name).matches()) return null;
            // an older launcher build must not keep using a stale jar
            if (!name.equals(JAR_PREFIX + BUNDLED_VERSION + ".jar")) return null;
            Path jar = agentDir().resolve(name);
            return Files.isRegularFile(jar) ? jar : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void removeOtherBuilds(Path dir, String keepName) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, JAR_PREFIX + "*.jar")) {
            for (Path p : ds) if (!p.getFileName().toString().equals(keepName)) Files.deleteIfExists(p);
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not clean old hats agent builds: " + e.getMessage());
        }
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
