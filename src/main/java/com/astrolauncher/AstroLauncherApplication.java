package com.astrolauncher;

import com.astrolauncher.auth.MicrosoftAuthService;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.mods.ModManager;
import com.astrolauncher.repository.AccountRepository;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.service.LaunchService;
import com.astrolauncher.service.CurseForgeService;
import com.astrolauncher.service.ModrinthService;
import com.astrolauncher.ui.MainWindow;
import com.astrolauncher.update.UpdateChecker;
import com.astrolauncher.update.UpdateDownloader;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Entry point. Keeps startup work minimal so the launcher opens quickly even
 * on low-end hardware: settings are loaded synchronously (small JSON file),
 * but all network-bound work (version metadata, downloads) is deferred to
 * background threads started after the window is already visible.
 */
public class AstroLauncherApplication extends Application {

    /** Held for the app's lifetime: the single-instance lock (see start()). */
    private com.astrolauncher.util.ProcessLock singleInstanceLock;

    private static final String TAG = "Application";
    private SettingsRepository settingsRepository;
    private LauncherSettings settings;
    private LaunchService launchService;
    private ModrinthService modrinthService;
    private CurseForgeService curseForgeService;
    private ModManager modManager;
    private AccountRepository accountRepository;
    private MicrosoftAuthService microsoftAuthService;
    private UpdateChecker updateChecker;
    private java.util.concurrent.ScheduledExecutorService updatePoll;
    private UpdateDownloader updateDownloader;

    @Override
    public void init() {
        AppLogger.get().info(TAG, "ASTRO starting up (version " + com.astrolauncher.update.AppVersion.CURRENT + ", UI build: violet-1)");
        settingsRepository = new SettingsRepository();
        settings = settingsRepository.load();

        // First-run: auto-set the Minecraft directory to the canonical .astrolauncher path
        // so the user can hit Play immediately without visiting Settings first.
        if (settings.minecraftDirectory == null || settings.minecraftDirectory.isBlank()) {
            settings.minecraftDirectory = com.astrolauncher.util.PathResolver.defaultMinecraftDir().toString();
            try {
                java.nio.file.Files.createDirectories(java.nio.file.Path.of(settings.minecraftDirectory));
                AppLogger.get().info(TAG, "Created default Minecraft directory: " + settings.minecraftDirectory);
            } catch (java.io.IOException e) {
                AppLogger.get().warn(TAG, "Could not create default MC directory: " + e.getMessage());
            }
            settingsRepository.save(settings);
        }

        com.astrolauncher.download.MirrorRouter.setEnabled(settings.useMirrorFallback);
        try {
            com.astrolauncher.discord.DiscordRichPresenceService.get().init(settings);
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Discord Rich Presence start skipped: " + t);
        }
        launchService = new LaunchService();
        modrinthService = new ModrinthService(launchService.getBackgroundExecutor());
        curseForgeService = new CurseForgeService(
                "$2a$10$.fDBpr22q6GAakMCVDe/ZO7WRj7QihzeMRz4WwODCI0ar5s514hnO");
        modManager = new ModManager(launchService.getDownloadManager(), launchService.getBackgroundExecutor());
        accountRepository = new AccountRepository();
        // Always use ASTRO's built-in Azure AD app registration — no per-machine
        // setup, no manual client ID entry, sign-in just works on every install.
        microsoftAuthService = new MicrosoftAuthService(
                com.astrolauncher.auth.MicrosoftAuthConfig.DEFAULT_CLIENT_ID,
                launchService.getBackgroundExecutor());
        updateChecker = new UpdateChecker(launchService.getBackgroundExecutor());
        updateDownloader = new UpdateDownloader(launchService.getBackgroundExecutor());
        AppLogger.get().info(TAG, "Settings loaded. Minecraft dir: " + settings.minecraftDirectory);
    }

    @Override
    public void start(Stage primaryStage) {
        // Custom-drawn, themed title bar (see MainWindow): the native OS frame's
        // minimize/maximize/close buttons cannot follow the app theme.
        primaryStage.initStyle(javafx.stage.StageStyle.UNDECORATED);
        // One launcher window at a time: a second instance keeps ASTRO.exe image-locked forever,
        // which silently breaks the updater's Restart now ("file stayed locked"). Fail fast with
        // a plain explanation instead of opening a duplicate window over the same data folder.
        singleInstanceLock = com.astrolauncher.util.ProcessLock.acquire(
                com.astrolauncher.util.PathResolver.launcherDataDir().resolve("astro-instance.lock"), 0);
        if (!singleInstanceLock.held()) {
            AppLogger.get().warn(TAG, "Another Astro Launcher instance is already running; exiting.");
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION);
            alert.setTitle("Astro Launcher");
            alert.setHeaderText(null);
            alert.setContentText("Astro Launcher is already running. Close the other Astro window first.\n\nIf you cannot see one, an older copy may be left running in the background: open Task Manager, end any \"Astro Launcher\" entries there, then try again.");
            alert.showAndWait();
            Platform.exit();
            return;
        }
        MainWindow mainWindow = new MainWindow(primaryStage, settings, settingsRepository, launchService,
                modrinthService, curseForgeService, modManager, accountRepository, microsoftAuthService,
                updateChecker, updateDownloader);
        Scene scene = mainWindow.createScene();

        primaryStage.setTitle("Astro Launcher");
        primaryStage.setScene(scene);
        primaryStage.setMinWidth(1000);
        primaryStage.setMinHeight(650);
        primaryStage.setWidth(1280);
        primaryStage.setHeight(720);

        try (var iconStream = getClass().getResourceAsStream("/icons/app-icon.png")) {
            if (iconStream != null) {
                primaryStage.getIcons().add(new javafx.scene.image.Image(iconStream));
            }
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not load application icon: " + e.getMessage());
        }

        primaryStage.setOnCloseRequest(event -> {
            AppLogger.get().info(TAG, "Close requested, behavior=" + settings.closeBehavior);
            Platform.exit();
        });

        primaryStage.show();
        // Pulse watchdog: if the JavaFX thread ever stops pulsing (freeze), capture its
        // stack + heap numbers into the log instead of leaving a silent hang. (A freeze
        // at 0% CPU is a blocked UI thread, not memory pressure -- this names it.)
        final java.util.concurrent.atomic.AtomicLong lastPulse =
                new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
        javafx.animation.AnimationTimer pulseWatch = new javafx.animation.AnimationTimer() {
            @Override public void handle(long now) { lastPulse.set(now); }
        };
        pulseWatch.start();
        Thread watchdog = new Thread(() -> {
            boolean frozen = false;
            while (true) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                long staleMs = (System.nanoTime() - lastPulse.get()) / 1_000_000;
                boolean showing = primaryStage.isShowing() && !primaryStage.isIconified();
                if (showing && staleMs > 6000) {
                    if (!frozen) {
                        frozen = true;
                        StringBuilder sb = new StringBuilder("UI pulse stalled >6s -- possible freeze. Thread stacks:\n");
                        var stacks = Thread.getAllStackTraces();
                        var names = new java.util.ArrayList<>(stacks.keySet());
                        names.sort(java.util.Comparator.comparing(Thread::getName));
                        for (Thread t : names) {
                            if (sb.length() > 12000) { sb.append("... (truncated)\n"); break; }
                            sb.append("== ").append(t.getName()).append(" ==\n");
                            for (StackTraceElement el : stacks.get(t)) {
                                sb.append("  at ").append(el).append('\n');
                            }
                        }
                        var heap = java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
                        sb.append("heap used=").append(heap.getUsed() / 1048576).append("MB committed=")
                                .append(heap.getCommitted() / 1048576).append("MB");
                        AppLogger.get().warn(TAG, "Pulse watchdog: " + sb);
                    }
                } else if (staleMs < 1000) {
                    frozen = false;
                }
            }
        }, "astro-pulse-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        // An undecorated window can be placed at the raw screen corner, sliding its top
        // strip under a top-docked taskbar or off-screen entirely. Clamp into the work area.
        Platform.runLater(() -> {
            var screens = javafx.stage.Screen.getScreensForRectangle(
                    primaryStage.getX(), primaryStage.getY(), 1, 1);
            javafx.geometry.Rectangle2D vb = (screens.isEmpty()
                    ? javafx.stage.Screen.getPrimary() : screens.get(0)).getVisualBounds();
            if (primaryStage.getX() < vb.getMinX()) primaryStage.setX(vb.getMinX());
            if (primaryStage.getY() < vb.getMinY()) primaryStage.setY(vb.getMinY());
            if (primaryStage.getX() + primaryStage.getWidth() > vb.getMaxX())
                primaryStage.setX(vb.getMaxX() - primaryStage.getWidth());
            if (primaryStage.getY() + primaryStage.getHeight() > vb.getMaxY())
                primaryStage.setY(vb.getMaxY() - primaryStage.getHeight());
        });
        AppLogger.get().info(TAG, "Main window shown");
        // If the update helper just relaunched us, tell it we came up fine (it rolls back otherwise).
        com.astrolauncher.update.incremental.StartupHealth.signalIfRequested();
        // If the update helper ran before this launch, its outcome is recorded in
        // updater/last-update.json — surface it in the main log (once) so a failed
        // restart is diagnosable instead of silent. The file is consumed here.
        try {
            java.nio.file.Path lastUpdate = com.astrolauncher.util.PathResolver.launcherDataDir()
                    .resolve("updater").resolve("last-update.json");
            if (java.nio.file.Files.isRegularFile(lastUpdate)) {
                String body = java.nio.file.Files.readString(lastUpdate);
                String outcomeStatus = "";
                try {
                    outcomeStatus = com.google.gson.JsonParser.parseString(body).getAsJsonObject().get("status").getAsString();
                } catch (Exception ignored) { }
                if ("updated".equals(outcomeStatus)) {
                    AppLogger.get().info(TAG, "Last update helper outcome: " + body.replaceAll("\\s+", " ").trim());
                    java.nio.file.Files.deleteIfExists(lastUpdate);
                } else {
                    // Kept on purpose: the update bar shows the failure and its reason, and the
                    // next helper run overwrites it. Deleting here made failures invisible again.
                    AppLogger.get().warn(TAG, "Previous update attempt did not finish (status=" + outcomeStatus + "): " + body.replaceAll("\\s+", " ").trim());
                }
            }
        } catch (Exception ignored) {
            // diagnostics only; never block startup over this
        }

        if (settings.checkForUpdatesOnStartup) {
            // Deferred rather than checked in init(): this is a network call, and startup
            // work stays off the critical path so the window appears quickly (see the
            // class-level javadoc). Failures are logged and swallowed inside UpdateChecker
            // itself, so there's nothing to handle here beyond showing a result if found.
            // At launch: if a signed update exists, download just the changed files and restart into it.
            updateChecker.checkForUpdate().thenAccept(maybeUpdate ->
                    maybeUpdate.ifPresent(u -> mainWindow.showUpdateAvailable(u, true)));

            // While the launcher stays open, look again every 30 minutes. Anything found is downloaded in the
            // background and the player gets "Restart now" (never a surprise restart mid-session).
            updatePoll = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "update-poll");
                t.setDaemon(true);
                return t;
            });
            updatePoll.scheduleWithFixedDelay(() -> {
                try {
                    updateChecker.checkForUpdate().thenAccept(maybeUpdate ->
                            maybeUpdate.ifPresent(u -> mainWindow.showUpdateAvailable(u, false)));
                } catch (Throwable t) {
                    AppLogger.get().warn(TAG, "Periodic update check failed: " + t);
                }
            }, 30, 30, java.util.concurrent.TimeUnit.MINUTES);
        }
    }

    @Override
    public void stop() {
        AppLogger.get().info(TAG, "ASTRO shutting down");
        if (singleInstanceLock != null) {
            try { singleInstanceLock.close(); } catch (Throwable ignored) { }
        }
        if (updatePoll != null) updatePoll.shutdownNow();
        try {
            // The Astro session restore and the Microsoft keep-alive both rotate a refresh token on
            // every startup, and the server invalidates the old one as soon as it issues the new one.
            // If we exit before that new token is written to disk, the next launch retries the
            // now-stale old one and gets rejected — an unexplained sign-out. Give that in-flight work
            // a bounded window to finish (up to 15s, since a cold-starting server can take a while to
            // answer a request it has already acted on). Any refresh that has NOT started yet is
            // cancelled outright, so the old, still-valid token is simply used on the next launch.
            com.astrolauncher.store.AstroId.get().awaitStartupWork(15_000);
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Startup-refresh wait skipped: " + t);
        }
        try {
            com.astrolauncher.discord.DiscordRichPresenceService.get().shutdown();
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Discord Rich Presence shutdown skipped: " + t);
        }
        try {
            com.astrolauncher.rank.RankService.get().shutdown();   // flush progression before the logger closes
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Rank shutdown skipped: " + t);
        }
        if (launchService != null) {
            launchService.shutdown();
        }
        AppLogger.get().shutdown();
        // Hard guarantee of exit: closing the window must never leave a background zombie
        // process behind (they keep ASTRO.exe locked and break every future update). Any
        // non-daemon thread that outlives stop() -- a stuck download worker, a native
        // Discord pipe call -- would otherwise keep the JVM alive invisibly forever.
        System.exit(0);
    }

    public static void main(String[] args) {
        // Must be set before any networking happens. Some Windows setups have a broken
        // or half-configured IPv6 route (common with certain ISPs, VPNs, and antivirus
        // network filters) that causes HTTPS calls to intermittently hang until timeout
        // or fail the TLS handshake outright, depending on which address the JVM tries
        // first. Preferring IPv4 avoids that flakiness for a dual-stack host like Mojang's.
        System.setProperty("java.net.preferIPv4Stack", "true");
        // Java ignores the OS proxy settings unless told otherwise. On networks where the browser
        // reaches the internet through a system/corporate/ISP proxy, every direct connection from
        // the JVM just times out ("HTTP connect timed out"). This makes ProxySelector.getDefault()
        // (which HttpClient uses) follow the Windows / macOS / GNOME proxy configuration. It also
        // must be set before the first network call, which is why it lives here.
        System.setProperty("java.net.useSystemProxies", "true");
        launch(args);
    }
}