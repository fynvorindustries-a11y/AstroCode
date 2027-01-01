package com.astrolauncher.ui;

import com.astrolauncher.auth.MicrosoftAuthService;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.mods.ModManager;
import com.astrolauncher.repository.AccountRepository;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.service.LaunchService;
import com.astrolauncher.service.ModrinthService;
import com.astrolauncher.ui.kit.FocusRing;
import com.astrolauncher.ui.kit.LeaderboardOverlay;
import com.astrolauncher.ui.kit.RankToast;
import com.astrolauncher.ui.kit.RankUpOverlay;
import com.astrolauncher.ui.pages.*;
import com.astrolauncher.update.UpdateChecker;
import com.astrolauncher.update.UpdateDownloader;
import com.astrolauncher.update.UpdateInfo;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import java.util.EnumMap;
import java.util.Map;

/**
 * Builds and owns the main application window. The shell is a stack of layers:
 *
 * <pre>
 *   column   page area, inset on the left by the sidebar's width
 *     page area   = pages (PageTransition)  +  update bar floating over the bottom
 *   sidebar  RailSidebar: all navigation plus the account button and notifications
 * </pre>
 *
 * Pages are constructed lazily on first visit to keep startup fast and idle memory low.
 */
public class MainWindow {

    private static final String TAG = "MainWindow";
    /** Below this window width the sidebar drops its labels, so pages keep enough room. */
    private static final double COMPACT_BELOW = 1120;

    private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");

    private final Stage stage;
    private final LauncherSettings settings;
    private final SettingsRepository settingsRepository;
    private final AppContext appContext;

    private final StackPane pageHost = new StackPane();
    private final Map<NavPage, Parent> pageCache = new EnumMap<>(NavPage.class);
    private final BorderPane column = new BorderPane();
    private RailSidebar sidebar;
    private PageTransition transition;
    private UpdateBar updateBar;
    private RankToast rankToast;
    private RankUpOverlay rankUpOverlay;
    private LeaderboardOverlay leaderboardOverlay;

    // Sidebar account button — refreshed on every navigation so it reflects account changes.
    private Label topBarAccountName;
    private Label topBarAccountTag;
    private Label topBarAvatarInitial;
    private StackPane topBarAvatar;
    private String topBarHeadKey = "";
    private int topBarHeadTicket;
    private HBox accountChip;
    private final Tooltip accountTip = new Tooltip("Account");
    private VBox accountText;
    private final StackPane sidebarFooter = new StackPane();

    // Custom window frame (undecorated stage): title bar buttons + edge resize handles.
    private final java.util.List<javafx.scene.layout.Region> resizeHandles = new java.util.ArrayList<>();
    private javafx.scene.control.Button titleMaxButton;
    private boolean customMaximized;
    private double[] restoreBounds; // x, y, w, h to return to when un-maximizing
    private com.astrolauncher.notify.NotificationBell bell;
    private PlayPage playPage;
    private com.astrolauncher.ui.pages.StorePage storePage;
    private NavPage currentPage;

    public MainWindow(Stage stage, LauncherSettings settings, SettingsRepository settingsRepository, LaunchService launchService,
                       ModrinthService modrinthService, com.astrolauncher.service.CurseForgeService curseForgeService,
                       ModManager modManager, AccountRepository accountRepository,
                       MicrosoftAuthService microsoftAuthService, UpdateChecker updateChecker,
                       UpdateDownloader updateDownloader) {
        this.stage = stage;
        this.settings = settings;
        this.settingsRepository = settingsRepository;
        this.appContext = new AppContext(settings, settingsRepository, launchService, modrinthService, curseForgeService,
                modManager, accountRepository, microsoftAuthService, updateChecker, updateDownloader);
        ensureActiveAccount();
        // Lets the Astro ID keep the launcher's single Astro account in step with the sign-in.
        com.astrolauncher.store.AstroId.get().bind(appContext);
        // Global rank system: tracks verified playtime of games launched from here (needs Astro ID, see RankService).
        com.astrolauncher.rank.RankService.get().bind(appContext);
    }

    /**
     * Startup tidy-up of the two-sign-in model: hand-made offline profiles are dropped (the Astro account replaces
     * them) and the selected account is repaired (settings.json reset, an account removed, ...). With only one
     * of the Astro / Microsoft accounts signed in, that one is simply selected.
     */
    private void ensureActiveAccount() {
        if (com.astrolauncher.service.AccountChoice.ensureValid(appContext)) {
            AppLogger.get().info(TAG, "Account selection updated at startup.");
        }
    }

    /**
     * Registers every bundled font weight with JavaFX's font system before any CSS is applied, so
     * "-fx-font-family: 'Barlow'" combined with "-fx-font-weight" in the stylesheet resolves to the
     * correct static weight file instead of a synthetic bold.
     *
     * <p>Typography follows Riot's Valorant client: <b>Barlow</b> (a DIN-style grotesque) for body
     * text and <b>Barlow Condensed</b> (the closest free match to Tungsten) for headings, buttons and
     * labels. Both are SIL OFL 1.1 — see fonts/OFL-LICENSE-Barlow.txt.
     */
    private void loadCustomFonts() {
        // Body (regular/bold) + two display faces derived from Barlow Condensed Bold: "Astro Display"
        // (+2% tracking, titles/buttons/nav) and "Astro Tracked" (+9.5%, small caps labels).
        // JavaFX resolves by plain family name, so only the faces the stylesheet uses are loaded.
        String[] weights = {
                "/fonts/Barlow-Regular.ttf",
                "/fonts/Barlow-Bold.ttf",
                "/fonts/AstroDisplay-Bold.ttf",
                "/fonts/AstroTracked-Bold.ttf",
                // Monocraft (SIL OFL 1.1): the pixel face used for buttons, labels and tags so the
                // Valorant-style layout is dressed in Minecraft's own lettering.
                "/fonts/Monocraft-Regular.ttf",
                "/fonts/Monocraft-Bold.ttf",
                // Montserrat: used specifically by the home-page Play button (components.css
                // .av-btn-play). Bundled already but was never registered, so without loading it
                // here "-fx-font-family: Montserrat" silently fell back to the default system font
                // on any machine that didn't happen to already have Montserrat installed.
                "/fonts/Montserrat-Regular.ttf",
                "/fonts/Montserrat-Medium.ttf",
                "/fonts/Montserrat-SemiBold.ttf",
                "/fonts/Montserrat-Bold.ttf",
                "/fonts/Montserrat-Italic.ttf"
        };
        for (String path : weights) {
            try (var stream = getClass().getResourceAsStream(path)) {
                if (stream == null) {
                    AppLogger.get().warn(TAG, "Font resource not found: " + path);
                    continue;
                }
                Font loaded = Font.loadFont(stream, 12);
                if (loaded == null) {
                    AppLogger.get().warn(TAG, "Failed to load font: " + path);
                }
            } catch (Exception e) {
                AppLogger.get().warn(TAG, "Error loading font " + path + ": " + e.getMessage());
            }
        }
    }

    public Scene createScene() {
        loadCustomFonts();
        Motion.bind(settings);                      // one live switch for every animation (Low-End Mode)
        ShellState.bind(settings, settingsRepository); // "Pin sidebar open"

        sidebar = new RailSidebar(this::navigateTo, this::focusPage, buildSidebarFooter(),
                () -> ShellState.setPinned(!ShellState.isPinned()));
        updateBar = new UpdateBar(appContext, settings, settingsRepository);
        transition = new PageTransition(pageHost);

        // Page area: pages, with the update bar floating over the bottom edge (no reflow).
        pageHost.getStyleClass().add("av-page-host");
        rankToast = new RankToast();
        // Leaderboard "semipage": slides in over the page area (not the rail/top bar) from the right.
        leaderboardOverlay = new LeaderboardOverlay(this::navigateTo);
        StackPane pageLayer = new StackPane(pageHost, updateBar, rankToast, leaderboardOverlay);
        // Halloween season: pumpkins in the bottom-right corner, under the toasts so alerts stay readable.
        javafx.scene.image.ImageView pumpkins = com.astrolauncher.ui.kit.HalloweenDecor.create();
        if (pumpkins != null) {
            pageLayer.getChildren().add(1, pumpkins);
            StackPane.setAlignment(pumpkins, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(pumpkins, new Insets(0, 8, 4, 0));
        }
        StackPane.setAlignment(updateBar, Pos.BOTTOM_CENTER);
        StackPane.setMargin(updateBar, new Insets(0, 24, 16, 24));
        StackPane.setAlignment(rankToast, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(rankToast, new Insets(0, 24, 24, 24));
        installRankToasts();

        column.setTop(buildTopBar());
        column.setCenter(pageLayer);

        // Full-screen cinematic rank-up: sits above everything (sidebar included), built once and
        // reused for every promotion so it reads as one modal moment regardless of the current page.
        rankUpOverlay = new RankUpOverlay();

        // Boot splash: the character reveal, layered above absolutely everything else (sidebar
        // included) so it fully masks the shell underneath while it plays, then removes itself.
        com.astrolauncher.ui.kit.SplashScreen splash = new com.astrolauncher.ui.kit.SplashScreen();

        StackPane shell = new StackPane(column, sidebar, rankUpOverlay, splash);
        shell.getStyleClass().add("av-shell");
        StackPane.setAlignment(sidebar, Pos.TOP_LEFT);
        ShellState.pinnedProperty().addListener((o, was, now) -> syncSidebarWidth(shell.getWidth()));
        shell.widthProperty().addListener((o, was, now) -> syncSidebarWidth(now.doubleValue()));
        syncSidebarWidth(1280);
        ValText.watch(shell); // sidebar (pages are watched as they are shown)

        // Themed custom window frame around the shell: title bar on top, invisible
        // resize grips around the edges (both built further below).
        // A VBox (not BorderPane.setTop) with the bar's height pinned by min/max: the
        // BorderPane top collapsed in practice, leaving no title bar at all.
        javafx.scene.layout.HBox titleBar = buildTitleBar();
        titleBar.setMinHeight(36);
        titleBar.setMaxHeight(36);
        titleBar.setPickOnBounds(true);
        VBox frame = new VBox(titleBar, shell);
        VBox.setVgrow(shell, Priority.ALWAYS);
        frame.setPickOnBounds(true); // background-less containers are skipped by picking
        // Page content is designed to overflow and scroll on short windows (the hero's
        // min-height alone exceeds a 720px window), so the shell must be allowed to shrink
        // below its content minimum -- as scene root it was resized forcibly, but a VBox
        // honours min-height and laid it out 825px tall in a 720px window (measured).
        shell.setMinHeight(0);
        StackPane root = new StackPane(frame);
        root.getStyleClass().add("window-frame");
        buildResizeHandles(root);

        Scene scene = new Scene(root, 1280, 720);
        // Belt-and-suspenders against the Scene's own default WHITE fill showing through at the edges.
        scene.setFill(javafx.scene.paint.Color.web("#0d0b15"));
        // Order matters: legacy sheet first, then the design system on top of it, then shell and per-page styles.
        for (String name : new String[] {"dark-theme", "tokens", "components", "shell", "pages", "rank", "rankup", "mc-theme", "splash", "astro-violet", "astro-clean"}) {
            var css = getClass().getResource("/css/" + name + ".css");
            if (css != null) {
                scene.getStylesheets().add(css.toExternalForm());
            } else {
                AppLogger.get().warn(TAG, "Stylesheet not found: " + name + ".css");
            }
        }
        AppLogger.get().info(TAG, "Loaded " + scene.getStylesheets().size() + " stylesheets; last = "
                + scene.getStylesheets().get(scene.getStylesheets().size() - 1).replaceAll(".*/", ""));
        ThemeAccents.apply(scene, HomeThemes.selected(settings)); // selected theme colours, on top of everything
        FocusRing.install(scene);
        installShortcuts(scene);
        EasterEggs eggs = EasterEggs.install(scene, shell, rankToast);
        sidebar.setOnLogoClick(eggs::logoClicked);

        navigateTo(NavPage.HOME);

        // Played once the window is actually on screen, so the reveal is seen rather than
        // ticking away behind an unshown Stage.
        splash.setMouseTransparent(true);
        javafx.animation.PauseTransition splashFailsafe =
                new javafx.animation.PauseTransition(javafx.util.Duration.seconds(10));
        splashFailsafe.setOnFinished(e -> {
            if (shell.getChildren().contains(splash)) {
                AppLogger.get().warn(TAG, "Splash failsafe: intro did not finish in 10s, removing splash (w="
                        + splash.getWidth() + " h=" + splash.getHeight() + ")");
                shell.getChildren().remove(splash);
            }
        });
        splashFailsafe.play();
        stage.setOnShown(e -> {
            splash.playIntro(() -> shell.getChildren().remove(splash));
            javafx.application.Platform.runLater(() -> AppLogger.get().info(TAG,
                    "Frame check: scene=" + scene.getWidth() + "x" + scene.getHeight()
                    + " titleBarH=" + titleBar.getHeight() + " shellH=" + shell.getHeight()
                    + " win=" + stage.getX() + "," + stage.getY()
                    + " shellMin=" + shell.getMinHeight() + " shellPref=" + shell.prefHeight(-1)));
        });

        return scene;
    }

    /** Ctrl+1..9 jump to a page; Ctrl+B moves keyboard focus into the sidebar (Esc returns to the page). */
    private void installShortcuts(Scene scene) {
        // Fixed order so Ctrl+1..8 keep their original meaning; pages added later take the remaining numbers.
        NavPage[] pages = {NavPage.HOME, NavPage.PLAY, NavPage.MODS, NavPage.SERVERS, NavPage.STORE,
                NavPage.ACCOUNTS, NavPage.SETTINGS, NavPage.ABOUT, NavPage.RANKS};
        for (int i = 0; i < pages.length && i < 9; i++) {
            NavPage p = pages[i];
            scene.getAccelerators().put(
                    new KeyCodeCombination(KeyCode.valueOf("DIGIT" + (i + 1)), KeyCombination.CONTROL_DOWN),
                    () -> navigateTo(p));
        }
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.B, KeyCombination.CONTROL_DOWN), () -> sidebar.focusNav());
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.K, KeyCombination.CONTROL_DOWN), () -> {
                    if (topSearch != null) topSearch.requestFocus();
                });
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.R, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN), this::replayRankUp);
    }

    /** Labels are shown when the player wants them and the window has room; the page area follows the width. */
    private void syncSidebarWidth(double windowWidth) {
        boolean compact = !ShellState.isPinned() || (windowWidth > 0 && windowWidth < COMPACT_BELOW);
        sidebar.setCompact(compact);
        layoutSidebarFooter(compact);
        column.setPadding(new Insets(0, 0, 0, compact ? RailSidebar.COMPACT_W : RailSidebar.WIDE_W));
    }

    /** Esc in the rail: give focus back to the page area. */
    private void focusPage() {
        // A plain pane only accepts programmatic focus while it is focus-traversable; make it so just
        // for this call so it doesn't become an extra Tab stop.
        column.setFocusTraversable(true);
        column.requestFocus();
        column.setFocusTraversable(false);
    }

    private void navigateTo(NavPage page) {
        if (page == NavPage.ADMIN && !isAdminAccount()) return; // allowlisted accounts only
        Parent panel = pageCache.computeIfAbsent(page, this::wrapScrollable);
        ValText.watch(panel);
        sidebar.select(page);
        NavPage previousPage = currentPage;
        currentPage = page;
        if (topSearch != null) {
            // The top-bar search is contextual: on the Store it filters the catalog live
            // (reference layout), everywhere else it jumps between pages. Leaving the Store
            // clears its filter so the catalog is whole again on return.
            topSearch.setPromptText(page == NavPage.STORE ? "Search in store\u2026" : "Search anything\u2026  (Ctrl+K)");
            topSearch.setAccessibleText(page == NavPage.STORE ? "Search the store by item name"
                    : "Search: type a page name and press Enter to jump to it");
            if (previousPage == NavPage.STORE && page != NavPage.STORE && storePage != null) {
                storePage.setStoreQuery("");
            }
            if (!topSearch.getText().isEmpty()) topSearch.clear();
        }
        accountChip.pseudoClassStateChanged(CURRENT, page == NavPage.ACCOUNTS);
        refreshTopBarAccount();
        transition.show(panel);
        AppLogger.get().debug(TAG, "Navigated to " + page);
        // Checked on Home too (the page the launcher opens on), so a promotion earned while the launcher was
        // closed or in the background is celebrated as soon as the player sees the launcher again.
        if (page == NavPage.RANKS || page == NavPage.HOME) {
            com.astrolauncher.rank.RankService.get().refresh();   // pick up AP granted elsewhere
            Platform.runLater(() -> celebrateIfNew(com.astrolauncher.rank.RankService.get().snapshot().standing()));
        }
    }

    /**
     * Plays the rank-up cinematic for {@code to} if (and only if) it's higher than the last standing
     * already celebrated, then persists {@code to} as celebrated so it never replays. This is the
     * primary trigger (checked every time the Ranks page opens) because the live {@code onPromotion}
     * callback alone can be missed — the launcher window may not be focused when AP is credited during
     * play, or a sync/catch-up can grant a large batch of AP in one step. The live callback below still
     * fires it immediately when the window happens to be in front; whichever path runs first wins, and
     * {@code rankCelebratedKey} keeps the other from firing twice for the same standing.
     */
    private void celebrateIfNew(com.astrolauncher.rank.RankStanding to) {
        if (to == null || to.tier() == null || rankUpOverlay == null) return;
        String key = to.tier().id + ":" + to.division();
        if (key.equals(settings.rankCelebratedKey)) return;
        if (to.ap() <= 0) {
            // Brand-new standing with no AP earned yet: nothing to celebrate, just set the baseline
            // so the first real promotion (not this starting point) is what triggers the cinematic.
            settings.rankCelebratedKey = key;
            settingsRepository.save(settings);
            return;
        }
        com.astrolauncher.rank.RankConfig cfg = com.astrolauncher.rank.RankService.get().config();
        com.astrolauncher.rank.RankStanding from = com.astrolauncher.rank.RankCalculator.previousStep(cfg, to);
        // Only remember this standing as celebrated once the cinematic really started, so a failure
        // never silently swallows the promotion.
        if (playRankUp(cfg, from, to)) {
            settings.rankCelebratedKey = key;
            settingsRepository.save(settings);
            com.astrolauncher.util.ActivityLog.record(settings, settingsRepository, "rank",
                    "Reached " + to.label(),
                    String.format(java.util.Locale.US, "%,d AP", to.ap()));
        }
    }

    /** Plays the overlay; logs (instead of throwing into the FX thread) if anything in it fails. */
    private boolean playRankUp(com.astrolauncher.rank.RankConfig cfg, com.astrolauncher.rank.RankStanding from,
                               com.astrolauncher.rank.RankStanding to) {
        try {
            rankUpOverlay.play(cfg, from, to, null);
            return true;
        } catch (Throwable t) {
            AppLogger.get().error(TAG, "Rank-up animation failed: " + t, t);
            return false;
        }
    }

    /** Home's Play button: opens the Play page and launches the saved version as soon as it is ready. */
    private void playNow() {
        navigateTo(NavPage.PLAY);
        if (playPage != null) playPage.launchDefault();
    }

    /** The Home page's leaderboard button: slides the live leaderboard in as a semipage drawer. */
    private void openLeaderboard() {
        if (leaderboardOverlay != null) leaderboardOverlay.open();
    }

    /** Ctrl+Shift+R / the Ranks page "Replay" button: plays the cinematic for the current rank on demand. */
    private void replayRankUp() {
        com.astrolauncher.rank.RankStanding to = com.astrolauncher.rank.RankService.get().snapshot().standing();
        if (to == null || to.tier() == null) return;
        com.astrolauncher.rank.RankConfig cfg = com.astrolauncher.rank.RankService.get().config();
        playRankUp(cfg, com.astrolauncher.rank.RankCalculator.previousStep(cfg, to), to);
    }

    /**
     * Refreshes the sidebar account button. It reflects BOTH sign-ins: the active Minecraft account and
     * the Astro ID. "Not signed in / SIGN IN" only shows when the player really isn't signed in to anything.
     */
    private void refreshTopBarAccount() {
        if (topBarAccountName == null) return; // not built yet
        java.util.List<com.astrolauncher.model.Account> allAccounts = appContext.accountRepository.load();
        com.astrolauncher.model.Account active = appContext.settings.activeAccountId != null
                ? allAccounts.stream().filter(a -> a.id.equals(appContext.settings.activeAccountId)).findFirst().orElse(null)
                : null;
        com.astrolauncher.store.StoreApi.AstroSession astro = com.astrolauncher.store.AstroId.get().session();
        boolean astroIn = astro != null;

        String name, tag;
        if (active != null) {
            name = active.username;
            tag = active.type == com.astrolauncher.model.Account.Type.MICROSOFT ? "Microsoft" : "Astro ID";
        } else if (astroIn) {
            name = astro.username != null && !astro.username.isBlank() ? astro.username : "Astro ID";
            tag = "Astro ID";
        } else {
            name = "Sign in";
            tag = "No account yet";
        }
        boolean guest = active == null && !astroIn;
        topBarAccountName.setText(name);
        topBarAccountTag.setText(tag);
        String initial = !guest && name != null && !name.isBlank() ? name.substring(0, 1).toUpperCase() : "?";
        topBarAvatarInitial.setText(initial);
        accountTip.setText(guest ? "Sign in" : name + " \u00B7 " + tag);
        updateTopBarHead(active);
        if (sidebar != null) sidebar.setAdminVisible(isAdminAccount());
        checkPendingNotifications();
    }

    /** Shows the player's head (from their skin) in the account chip; guests keep the letter avatar. */
    private void updateTopBarHead(com.astrolauncher.model.Account active) {
        if (topBarAvatar == null) return;
        if (active == null) {
            topBarHeadKey = "";
            topBarHeadTicket++;
            topBarAvatar.setStyle(null);
            topBarAvatar.getChildren().setAll(topBarAvatarInitial);
            return;
        }
        String key = active.id + "|" + active.username + "|" + active.skinUrl + "|" + active.offlineSkinId;
        if (key.equals(topBarHeadKey)) return;   // same skin as before: nothing to reload
        topBarHeadKey = key;
        final int mine = ++topBarHeadTicket;
        com.astrolauncher.ui.kit.PlayerSkinSource.load(() -> active).whenComplete((prepared, err) -> Platform.runLater(() -> {
            if (mine != topBarHeadTicket || err != null || prepared == null) return;
            topBarAvatar.setStyle("-fx-background-color: transparent;");
            topBarAvatar.getChildren().setAll(com.astrolauncher.ui.kit.SkinModel3D.head(prepared, 36));
        }));
    }

    private String notificationSessionChecked;

    /** True when the signed-in Astro account may open the Admin dashboard (demo shows a preview). */
    private boolean isAdminAccount() {
        var astroId = com.astrolauncher.store.AstroId.get();
        if (astroId.api().isDemo()) return true;
        var s = astroId.session();
        return s != null && com.astrolauncher.ui.pages.AdminPage.isAdminAccount(s.username, s.email);
    }

    /**
     * First open after an admin sent notifications: fetch the unseen ones, mirror them into the
     * notification bell and show them once in a dialog. Closing the dialog marks them seen on the
     * server, so they do not greet the player again on the next launch.
     */
    private void checkPendingNotifications() {
        var astroId = com.astrolauncher.store.AstroId.get();
        if (!astroId.isSignedIn() || astroId.api().isDemo()) return;
        var s = astroId.session();
        String key = s == null ? null : s.sessionId;
        if (key == null || key.equals(notificationSessionChecked)) return;
        notificationSessionChecked = key;
        astroId.api().myNotifications().whenComplete((list, err) -> Platform.runLater(() -> {
            if (err != null || list == null || list.isEmpty()) return;
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (var n : list) {
                com.astrolauncher.notify.NotificationCenter.get().post(
                        n.title == null ? "Astro notice" : n.title, n.body == null ? "" : n.body);
                if (n.id != null) ids.add(n.id);
            }
            showNotificationsDialog(list, ids);
        }));
    }

    private void showNotificationsDialog(java.util.List<com.astrolauncher.store.StoreApi.UserNotification> list,
                                          java.util.List<String> ids) {
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(14);
        for (var n : list) {
            javafx.scene.control.Label t = new javafx.scene.control.Label(n.title == null ? "Notice" : n.title);
            t.getStyleClass().add("home-card-head");
            javafx.scene.control.Label b = new javafx.scene.control.Label(n.body == null ? "" : n.body);
            b.getStyleClass().add("rank-note");
            b.setWrapText(true);
            b.setMaxWidth(460);
            box.getChildren().add(new javafx.scene.layout.VBox(4, t, b));
        }
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setMaxHeight(420);
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("News from Astro");
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        com.astrolauncher.ui.DialogStyler.style(dialog);
        dialog.setOnCloseRequest(e -> com.astrolauncher.store.AstroId.get().api().markNotificationsSeen(ids));
        dialog.showAndWait();
    }

    private javafx.scene.control.TextField topSearch;

    /**
     * Slim top bar over the page area (reference layout): page-jump search on the left,
     * downloads shortcut and the notification bell on the right. Window controls are the
     * OS decorations, exactly as in the reference.
     */
    private javafx.scene.Node buildTopBar() {
        topSearch = new javafx.scene.control.TextField();
        topSearch.getStyleClass().addAll("search-field", "av-top-search");
        topSearch.setPromptText("Search anything\u2026  (Ctrl+K)");
        topSearch.setAccessibleText("Search: type a page name and press Enter to jump to it");
        topSearch.setPrefWidth(420);
        topSearch.setMaxWidth(520);
        topSearch.setOnAction(e -> jumpToPageByName(topSearch.getText()));
        topSearch.textProperty().addListener((o, was, now) -> {
            if (currentPage == NavPage.STORE && storePage != null) storePage.setStoreQuery(now);
        });

        javafx.scene.control.Button downloads = new javafx.scene.control.Button();
        downloads.getStyleClass().add("av-top-icon-btn");
        javafx.scene.shape.SVGPath dl = com.astrolauncher.util.IconRegistry.download();
        dl.setScaleX(0.75);
        dl.setScaleY(0.75);
        dl.setTranslateX(3);
        dl.setTranslateY(3);
        downloads.setGraphic(dl);
        downloads.setOnAction(e -> navigateTo(NavPage.PLAY));
        downloads.setAccessibleText("Downloads and versions");
        downloads.setTooltip(new Tooltip("Downloads"));

        bell = new com.astrolauncher.notify.NotificationBell();

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(12, topSearch, spacer, downloads, bell);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("av-topbar");
        return bar;
    }

    /** Enter in the search box: jump to the page whose name (or a friendly alias) matches. */
    private void jumpToPageByName(String raw) {
        if (topSearch == null || raw == null) return;
        if (currentPage == NavPage.STORE) {
            // Enter inside the store search just keeps the live filter (already applied as typed).
            if (storePage != null) storePage.setStoreQuery(raw);
            return;
        }
        String q = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (!q.isEmpty()) {
            for (NavPage p : NavPage.values()) {
                String label = p.label().toLowerCase(java.util.Locale.ROOT);
                if (label.equals(q) || label.startsWith(q) || label.contains(q) || q.contains(label)) {
                    navigateTo(p);
                    topSearch.clear();
                    return;
                }
            }
            if (q.contains("shop") || q.contains("cape") || q.contains("cosmetic")) navigateTo(NavPage.STORE);
            else if (q.contains("lab")) navigateTo(NavPage.LABS);
            else if (q.contains("account") || q.contains("sign")) navigateTo(NavPage.ACCOUNTS);
            else if (q.contains("download") || q.contains("version") || q.contains("launch")) navigateTo(NavPage.PLAY);
            else if (q.contains("rank")) navigateTo(NavPage.RANKS);
            else if (q.contains("instance")) navigateTo(NavPage.INSTANCES);
            else if (q.contains("mod")) navigateTo(NavPage.MODS);
            else if (q.contains("server")) navigateTo(NavPage.SERVERS);
            else if (q.contains("setting") || q.contains("config")) navigateTo(NavPage.SETTINGS);
            else if (q.contains("about")) navigateTo(NavPage.ABOUT);
            else if (q.contains("home")) navigateTo(NavPage.HOME);
        }
        topSearch.clear();
    }

    /** Bottom of the sidebar: who is playing (opens Accounts). The bell lives in the top bar. */
    private javafx.scene.Node buildSidebarFooter() {
        topBarAccountName = new Label();
        topBarAccountName.getStyleClass().add("account-name");
        topBarAccountTag = new Label();
        topBarAccountTag.getStyleClass().add("account-tag");
        accountText = new VBox(1, topBarAccountName, topBarAccountTag);
        accountText.setMinWidth(0);
        accountText.setAlignment(Pos.CENTER_LEFT);

        StackPane avatar = avatarCircle();
        topBarAvatarInitial = (Label) avatar.getChildren().get(0); // avatarCircle's sole child
        topBarAvatar = avatar;

        accountChip = new HBox(10, avatar, accountText);
        accountChip.getStyleClass().add("av-account");
        accountChip.setAlignment(Pos.CENTER_LEFT);
        accountChip.setFocusTraversable(true);
        accountChip.setAccessibleText("Account");
        accountChip.setOnMouseClicked(e -> navigateTo(NavPage.ACCOUNTS));
        accountChip.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) navigateTo(NavPage.ACCOUNTS);
        });
        Tooltip.install(accountChip, accountTip);

        sidebarFooter.getStyleClass().add("av-rail-footer");
        layoutSidebarFooter(false);
        refreshTopBarAccount();
        // Sign-in / sign-out / session restore finishing in the background all update the button immediately.
        com.astrolauncher.store.AstroId.get().addListener(() -> Platform.runLater(this::refreshTopBarAccount));
        // Switching "Playing as" on the Accounts page updates it straight away.
        com.astrolauncher.service.AccountChoice.addListener(() -> Platform.runLater(this::refreshTopBarAccount));
        return sidebarFooter;
    }

    /** Bottom of the sidebar: just the account chip (the bell lives in the top bar now). */
    private void layoutSidebarFooter(boolean compact) {
        accountText.setVisible(!compact);
        accountText.setManaged(!compact);
        accountChip.setAlignment(compact ? Pos.CENTER : Pos.CENTER_LEFT);
        if (accountChip.getParent() instanceof javafx.scene.layout.Pane old) old.getChildren().clear();
        HBox box = new HBox(4, accountChip);
        box.setAlignment(compact ? Pos.CENTER : Pos.CENTER_LEFT);
        HBox.setHgrow(accountChip, Priority.ALWAYS);
        accountChip.setMinWidth(0);
        sidebarFooter.getChildren().setAll(box);
    }

    private StackPane avatarCircle() {
        StackPane circle = new StackPane();
        circle.getStyleClass().add("avatar-circle");
        Label initial = new Label("G");
        initial.getStyleClass().add("avatar-initial");
        circle.getChildren().add(initial);
        return circle;
    }

    /** Multiplies the mouse-wheel scroll distance on every page's ScrollPane (default feels sluggish). */
    private static final double SCROLL_SPEED_FACTOR = 4.0;

    // ------------------------------------------------------------------
    // Custom window frame: themed title bar (minimize/maximize/close) and
    // edge resize grips, replacing the native frame on the UNDECORATED stage.
    // ------------------------------------------------------------------

    private double barPressOffsetX, barPressOffsetY, barPressSceneX, barPressScreenX, barPressScreenY;
    private boolean barDragging;

    /** Slim themed title bar: app icon + name on the left, window buttons on the right. */
    private javafx.scene.layout.HBox buildTitleBar() {
        javafx.scene.layout.HBox bar = new javafx.scene.layout.HBox();
        bar.getStyleClass().add("window-titlebar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPrefHeight(36);
        bar.setMinHeight(36);

        javafx.scene.layout.HBox left = new javafx.scene.layout.HBox(8);
        left.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.image.ImageView icon = null;
        try (var in = getClass().getResourceAsStream("/icons/app-icon.png")) {
            if (in != null) icon = new javafx.scene.image.ImageView(new javafx.scene.image.Image(in));
        } catch (Exception ignored) { }
        if (icon != null) {
            icon.setFitWidth(16);
            icon.setFitHeight(16);
            icon.setPreserveRatio(true);
            left.getChildren().add(icon);
        }
        javafx.scene.control.Label title = new javafx.scene.control.Label("Astro Launcher");
        title.getStyleClass().add("window-title-label");
        left.getChildren().add(title);
        javafx.scene.layout.HBox.setMargin(left, new Insets(0, 0, 0, 12));
        bar.getChildren().add(left);

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(spacer, Priority.ALWAYS);
        bar.getChildren().add(spacer);

        javafx.scene.control.Button minBtn = titleButton(minGlyph(), false);
        minBtn.setOnAction(e -> stage.setIconified(true));
        titleMaxButton = titleButton(maxGlyph(), false);
        titleMaxButton.setOnAction(e -> toggleMaximize());
        javafx.scene.control.Button closeBtn = titleButton(closeGlyph(), true);
        closeBtn.setOnAction(e -> stage.close());
        bar.getChildren().addAll(minBtn, titleMaxButton, closeBtn);

        installTitleBarDrag(bar);
        return bar;
    }

    private javafx.scene.control.Button titleButton(javafx.scene.Node glyph, boolean close) {
        javafx.scene.control.Button b = new javafx.scene.control.Button();
        b.getStyleClass().add("window-title-btn");
        if (close) b.getStyleClass().add("window-title-btn-close");
        b.setGraphic(glyph);
        b.setPrefWidth(46);
        b.setPrefHeight(36);
        b.setMinWidth(46);
        b.setMinHeight(36);
        b.setFocusTraversable(false);
        b.setMnemonicParsing(false);
        return b;
    }

    private javafx.scene.Node minGlyph() {
        javafx.scene.shape.Rectangle r = new javafx.scene.shape.Rectangle(10, 1.6);
        r.getStyleClass().add("win-glyph");
        return new StackPane(r);
    }

    private javafx.scene.Node maxGlyph() {
        javafx.scene.shape.Rectangle r = new javafx.scene.shape.Rectangle(10, 10);
        r.getStyleClass().add("win-glyph-stroke");
        return new StackPane(r);
    }

    private javafx.scene.Node restoreGlyph() {
        javafx.scene.shape.Rectangle front = new javafx.scene.shape.Rectangle(-6.5, -2.5, 9, 9);
        front.getStyleClass().add("win-glyph-stroke");
        javafx.scene.shape.Rectangle backTop = new javafx.scene.shape.Rectangle(-2.5, -6.5, 9, 1.4);
        backTop.getStyleClass().add("win-glyph");
        javafx.scene.shape.Rectangle backRight = new javafx.scene.shape.Rectangle(5.1, -6.5, 1.4, 9);
        backRight.getStyleClass().add("win-glyph");
        return new StackPane(new javafx.scene.Group(front, backTop, backRight));
    }

    private javafx.scene.Node closeGlyph() {
        double s = 5.5;
        javafx.scene.shape.Line a = new javafx.scene.shape.Line(-s, -s, s, s);
        javafx.scene.shape.Line b = new javafx.scene.shape.Line(-s, s, s, -s);
        for (javafx.scene.shape.Line l : new javafx.scene.shape.Line[] {a, b}) {
            l.getStyleClass().add("win-glyph-stroke");
            l.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        }
        return new StackPane(new javafx.scene.Group(a, b));
    }

    /** Dragging moves the window; double-click toggles maximize; dragging a maximized
     *  window pulls it back down to its restored size under the cursor (Windows-style). */
    private void installTitleBarDrag(javafx.scene.layout.HBox bar) {
        bar.setOnMousePressed(e -> {
            if (e.getButton() != javafx.scene.input.MouseButton.PRIMARY || isWindowButtonTarget(e)) return;
            barPressOffsetX = stage.getX() - e.getScreenX();
            barPressOffsetY = stage.getY() - e.getScreenY();
            barPressSceneX = e.getSceneX();
            barPressScreenX = e.getScreenX();
            barPressScreenY = e.getScreenY();
            barDragging = true;
            if (e.getClickCount() == 2) {
                toggleMaximize();
                barDragging = false;
            }
        });
        bar.setOnMouseDragged(e -> {
            if (!barDragging) return;
            if (customMaximized) {
                if (Math.abs(e.getScreenX() - barPressScreenX)
                        + Math.abs(e.getScreenY() - barPressScreenY) < 10) return;
                double ratio = barPressSceneX / Math.max(1.0, bar.getWidth());
                toggleMaximize(); // back to the saved bounds
                barPressOffsetX = -ratio * stage.getWidth();
                barPressOffsetY = -16;
            }
            stage.setX(e.getScreenX() + barPressOffsetX);
            stage.setY(Math.max(0, e.getScreenY() + barPressOffsetY));
        });
        bar.setOnMouseReleased(e -> barDragging = false);
    }

    private boolean isWindowButtonTarget(javafx.scene.input.MouseEvent e) {
        javafx.scene.Node n = e.getPickResult() != null ? e.getPickResult().getIntersectedNode() : null;
        while (n != null) {
            if (n instanceof javafx.scene.control.Button) return true;
            n = n.getParent();
        }
        return false;
    }

    /** Maximize onto the monitor's work area (so the taskbar stays visible) or restore. */
    private void toggleMaximize() {
        if (customMaximized) {
            customMaximized = false;
            if (restoreBounds != null) {
                stage.setX(restoreBounds[0]);
                stage.setY(restoreBounds[1]);
                stage.setWidth(Math.max(restoreBounds[2], stage.getMinWidth()));
                stage.setHeight(Math.max(restoreBounds[3], stage.getMinHeight()));
            }
        } else {
            restoreBounds = new double[] {stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()};
            javafx.stage.Screen screen = javafx.stage.Screen.getScreensForRectangle(
                    stage.getX() + stage.getWidth() / 2, stage.getY() + stage.getHeight() / 2, 1, 1)
                    .stream().findFirst().orElseGet(javafx.stage.Screen::getPrimary);
            javafx.geometry.Rectangle2D vb = screen.getVisualBounds();
            customMaximized = true;
            stage.setX(vb.getMinX());
            stage.setY(vb.getMinY());
            stage.setWidth(vb.getWidth());
            stage.setHeight(vb.getHeight());
        }
        if (titleMaxButton != null) titleMaxButton.setGraphic(customMaximized ? restoreGlyph() : maxGlyph());
        for (javafx.scene.layout.Region h : resizeHandles) h.setMouseTransparent(customMaximized);
    }

    /** Invisible 6px grips on every edge (12px corners) so the window stays resizable. */
    private void buildResizeHandles(StackPane root) {
        // Grips are direct children of the root StackPane (no intermediary Pane to
        // misunderstand sizes or swallow events), aligned/sized against the root itself.
        root.getChildren().addAll(
                resizeHandle(root, javafx.scene.Cursor.N_RESIZE, false, false, true, false),
                resizeHandle(root, javafx.scene.Cursor.S_RESIZE, false, false, false, true),
                resizeHandle(root, javafx.scene.Cursor.W_RESIZE, true, false, false, false),
                resizeHandle(root, javafx.scene.Cursor.E_RESIZE, false, true, false, false),
                resizeHandle(root, javafx.scene.Cursor.NW_RESIZE, true, false, true, false),
                resizeHandle(root, javafx.scene.Cursor.NE_RESIZE, false, true, true, false),
                resizeHandle(root, javafx.scene.Cursor.SW_RESIZE, true, false, false, true),
                resizeHandle(root, javafx.scene.Cursor.SE_RESIZE, false, true, false, true));
    }

    private javafx.scene.layout.Region resizeHandle(StackPane root, javafx.scene.Cursor cursor,
                                                    boolean left, boolean right, boolean top, boolean bottom) {
        javafx.scene.layout.Region r = new javafx.scene.layout.Region();
        r.getStyleClass().add("win-resize-handle");
        r.setCursor(cursor);
        resizeHandles.add(r);
        boolean corner = (left || right) && (top || bottom);
        double grip = corner ? 12 : 6;
        if (corner) {
            r.setMaxWidth(grip);
            r.setMaxHeight(grip);
        } else if (top || bottom) {
            r.setMaxHeight(grip);
        } else {
            r.setMaxWidth(grip);
        }
        StackPane.setAlignment(r, top ? (left ? Pos.TOP_LEFT : right ? Pos.TOP_RIGHT : Pos.TOP_CENTER)
                : bottom ? (left ? Pos.BOTTOM_LEFT : right ? Pos.BOTTOM_RIGHT : Pos.BOTTOM_CENTER)
                : left ? Pos.CENTER_LEFT : Pos.CENTER_RIGHT);

        // Screen coordinates: scene coordinates shift while a left/top edge drag moves the
        // window itself, which would under-measure the pointer travel.
        final double[] start = new double[6]; // stageX, stageY, stageW, stageH, screenX, screenY
        r.setOnMousePressed(e -> {
            if (customMaximized) return;
            start[0] = stage.getX();
            start[1] = stage.getY();
            start[2] = stage.getWidth();
            start[3] = stage.getHeight();
            start[4] = e.getScreenX();
            start[5] = e.getScreenY();
        });
        r.setOnMouseDragged(e -> {
            if (customMaximized) return;
            double dx = e.getScreenX() - start[4];
            double dy = e.getScreenY() - start[5];
            double minW = Math.max(320, stage.getMinWidth());
            double minH = Math.max(200, stage.getMinHeight());
            double newX = start[0], newY = start[1], newW = start[2], newH = start[3];
            if (right) newW = start[2] + dx;
            if (left) newW = start[2] - dx;
            if (bottom) newH = start[3] + dy;
            if (top) newH = start[3] - dy;
            if (newW < minW) {
                if (left) newX = start[0] + (start[2] - minW);
                newW = minW;
            } else if (left) {
                newX = start[0] - dx;
            }
            if (newH < minH) {
                if (top) newY = start[1] + (start[3] - minH);
                newH = minH;
            } else if (top) {
                newY = start[1] - dy;
            }
            stage.setX(newX);
            stage.setY(newY);
            stage.setWidth(newW);
            stage.setHeight(newH);
        });
        return r;
    }

    private Parent wrapScrollable(NavPage page) {
        Parent content = buildPage(page);
        // Breathing room between page cards and the scrollbar: pages are full-bleed width,
        // so without this inset the cards sit flush against the scrollbar track.
        VBox padded = new VBox(content);
        padded.setPadding(new Insets(0, 14, 0, 0));
        VBox.setVgrow(content, Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(padded);
        scroll.setFitToWidth(true);
        // Home's layout uses VGrow so it naturally fills a normal-height window without scrolling.
        // It deliberately does NOT force fitToHeight: nested regions (the tabbed activity card's
        // internal scroll lists in particular) report a small minimum height, so forcing the page to
        // the viewport height on a small window squashed them instead of simply making the page scroll.
        // Transparent background comes from .av-page-scroll (shell.css); "page-scroll" keeps legacy scrollbar styling.
        scroll.getStyleClass().addAll("page-scroll", "av-page-scroll");
        speedUpScrolling(scroll, content);
        return scroll;
    }

    /**
     * JavaFX's default ScrollPane wheel step is a tiny fraction of the content height, which reads
     * as sluggish on tall pages (e.g. the Store's cape grid). This intercepts the wheel event, scales
     * the distance by {@link #SCROLL_SPEED_FACTOR} and glides there, instead of the skin's built-in
     * jump. Quick wheel turns add up: each one extends the glide already under way.
     */
    private static void speedUpScrolling(ScrollPane scroll, Parent content) {
        final double[] target = { 0 };
        final javafx.animation.Timeline glide = new javafx.animation.Timeline();
        content.addEventFilter(ScrollEvent.SCROLL, e -> {
            double contentHeight = content.getBoundsInLocal().getHeight();
            double viewportHeight = scroll.getViewportBounds().getHeight();
            double range = contentHeight - viewportHeight;
            if (range <= 0) return; // nothing to scroll; let the event pass through
            double deltaY = e.getDeltaY() * SCROLL_SPEED_FACTOR;
            boolean gliding = glide.getStatus() == javafx.animation.Animation.Status.RUNNING;
            double from = gliding ? target[0] : scroll.getVvalue();
            target[0] = Math.max(0, Math.min(1, from - deltaY / range));
            glide.stop();
            // Touchpads already send a smooth stream of small steps, so follow those directly.
            if (!Motion.enabled() || Math.abs(e.getDeltaY()) < 12) {
                scroll.setVvalue(target[0]);
            } else {
                glide.getKeyFrames().setAll(new javafx.animation.KeyFrame(Motion.SCROLL,
                        new javafx.animation.KeyValue(scroll.vvalueProperty(), target[0], Motion.EASE)));
                glide.playFromStart();
            }
            e.consume();
        });
    }

    private Parent buildPage(NavPage page) {
        switch (page) {
            case HOME:
                return new HomePage(settings, this::navigateTo, appContext.accountRepository, settingsRepository,
                        this::openLeaderboard, this::playNow).build();
            case PLAY:
                playPage = new PlayPage(appContext, this::navigateTo);
                return playPage.build();
            case INSTANCES:
                return new InstancesPage(appContext, this::navigateTo).build();
            case ATLAS:
                return new com.astrolauncher.ui.pages.AtlasPage(appContext).build();
            case MODS:
                return new ModsPage(appContext).build();
            case SERVERS:
                return new ServersPage(appContext).build();
            case STORE:
                storePage = new StorePage(appContext, this::navigateTo);
                return storePage.build();
            case ADMIN:
                return new com.astrolauncher.ui.pages.AdminPage(appContext).build();
            case RANKS:
                return new RanksPage(this::navigateTo, this::replayRankUp).build();
            case STATS:
                return new com.astrolauncher.ui.pages.StatsPage(appContext).build();
            case LABS:
                return new LabsPage(appContext, this::navigateTo).build();
            case ACCOUNTS:
                return new AccountsPage(appContext).build();
            case SETTINGS:
                return new SettingsPage(settings, settingsRepository, appContext).build();
            case ABOUT:
                return new AboutPage(appContext).build();
            default:
                throw new IllegalStateException("Unhandled page: " + page);
        }
    }

    // ─────────────────────────────────────────────────────── rank toasts

    /**
     * Promotion and quest-completed notices from the rank system, shown over the page area.
     * onPromotion is the fast path (fires immediately if the launcher window happens to be in front
     * when it happens) but isn't relied on alone — see {@link #celebrateIfNew} and the check that runs
     * every time the Ranks page opens, which is what actually guarantees the cinematic is seen.
     */
    private void installRankToasts() {
        com.astrolauncher.rank.RankService.get().addListener(new com.astrolauncher.rank.RankListener() {
            @Override public void onPromotion(com.astrolauncher.rank.RankStanding to) {
                Platform.runLater(() -> celebrateIfNew(to));
            }
            @Override public void onQuestCompleted(com.astrolauncher.rank.QuestView q) {
                Platform.runLater(() -> rankToast.show("Quest complete: " + q.title(), "+" + q.rewardAp() + " AP", "#5ec97a"));
            }
        });
    }

    // ─────────────────────────────────────────────────────── update bar

    /**
     * Shows the slim update bar over the page area. Safe to call from any thread; hops to the FX
     * thread itself. Ignores a version the player already chose to skip.
     */
    public void showUpdateAvailable(UpdateInfo info) { showUpdateAvailable(info, false); }

    /**
     * @param restartWhenReady true at launch: once the changed files are downloaded the launcher restarts
     *                         into the new version by itself. false mid-session: it shows "Restart now".
     */
    public void showUpdateAvailable(UpdateInfo info, boolean restartWhenReady) {
        if (info == null) return;
        if (info.tagName == null || !info.tagName.equals(lastNotifiedUpdateTag)) {
            lastNotifiedUpdateTag = info.tagName;
            com.astrolauncher.notify.NotificationCenter.get().post("Update available", "Astro " + info.displayName + " is ready.");
        }
        Platform.runLater(() -> updateBar.show(info, restartWhenReady));
    }

    private String lastNotifiedUpdateTag;
}
