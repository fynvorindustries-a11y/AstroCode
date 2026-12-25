package com.astrolauncher.ui.pages;

import com.astrolauncher.model.Account;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.AccountRepository;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.store.AstroId;
import com.astrolauncher.ui.Motion;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.AvButton;
import com.astrolauncher.ui.kit.Card;
import com.astrolauncher.ui.kit.ErrorState;
import com.astrolauncher.ui.kit.PlanetView;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.beans.InvalidationListener;
import javafx.scene.shape.Polygon;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Home. A full-width hero (title, one big Play button, rank progress), three cards over its lower edge
 * (version, server, mods), a row of progress facts and the community partners.
 *
 * <p>Styling is in {@code astro-clean.css}. All motion goes through {@link Motion}, so Low-End Mode and
 * "animations off" are honoured, and only opacity, position and scale are animated.
 *
 * <p>Pages are cached, so the content is rebuilt each time Home is shown again. That way a changed
 * Minecraft folder, default version, account, rank or cape is reflected without restarting.
 */
public class HomePage {

    private static final double HERO_MIN = 430, HERO_MAX = 560;   // taller on wide windows, see heroHeight()
    private static final double CARD_OVERLAP = 62;   // how far the cards reach up over the artwork
    private static final double SIDE = 32;           // page side margin
    private static final double PHOTO_SHARE = 0.76;  // part of the hero's width the artwork covers
    private static final double LAUNCH_W = 252, LAUNCH_H = 72;
    private static final String[] RANK_IMAGES =
            {"copper", "stone", "iron", "gold", "emerald", "sapphire", "amethyst", "obsidian", "celestial"};
    private static final String COPY_IP = "play.pinoy-craft.com";

    private final LauncherSettings settings;
    private final Consumer<NavPage> navigator;
    private final AccountRepository accountRepository;
    private final SettingsRepository settingsRepository;
    private final Runnable openLeaderboard;

    private final VBox root = new VBox();
    private final List<Consumer<CapeState>> capeViews = new ArrayList<>();
    private final List<Consumer<com.astrolauncher.rank.RankSnapshot>> rankViews = new ArrayList<>();
    // Last numbers shown in the progress facts, so they can count to the new values instead of snapping.
    private double shownPlayed, shownToday, shownQuests; // start at 0: the first values count up
    private Timeline playedAnim, todayAnim, questsAnim;
    private final List<Node> intro = new ArrayList<>();   // glide in, in this order
    private javafx.animation.Timeline introAnim;
    private final com.astrolauncher.rank.RankListener rankListener = new com.astrolauncher.rank.RankListener() {
        @Override public void onChanged(com.astrolauncher.rank.RankSnapshot snapshot) {
            Platform.runLater(() -> publishRank(snapshot));
        }
    };
    private CapeState lastCape;   // last known cape, shown instantly on a revisit
    private int capeTicket;
    private final Runnable playNow;
    private boolean stale;

    public HomePage(LauncherSettings settings, Consumer<NavPage> navigator,
                    AccountRepository accountRepository, SettingsRepository settingsRepository,
                    Runnable openLeaderboard, Runnable playNow) {
        this.settings = settings;
        this.navigator = navigator;
        this.accountRepository = accountRepository;
        this.settingsRepository = settingsRepository;
        this.playNow = playNow;
        this.openLeaderboard = openLeaderboard != null ? openLeaderboard : () -> { };
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Page
    // ─────────────────────────────────────────────────────────────────────────

    public VBox build() {
        root.getStyleClass().addAll("av-page-body", "home-page");
        rebuild();
        root.sceneProperty().addListener((o, was, now) -> {
            if (now == null) {
                stale = true;                 // left the screen: refresh next time it is shown
                com.astrolauncher.rank.RankService.get().removeListener(rankListener);
            } else {
                com.astrolauncher.rank.RankService.get().addListener(rankListener);
                if (stale) {
                    stale = false;
                    rebuild();
                }
                playIntro();
            }
        });
        return root;
    }

    private void rebuild() {
        capeViews.clear();
        rankViews.clear();
        intro.clear();

        StackPane hero = buildHero();
        HBox cards = buildQuickRow();
        // The three cards sit over the bottom edge of the artwork.
        StackPane top = new StackPane(hero, cards);
        top.setAlignment(Pos.TOP_CENTER);
        followWidth(top, w -> {
            double h = heroHeight(w);
            hero.setMinHeight(h);
            hero.setPrefHeight(h);
            hero.setMaxHeight(h);
            StackPane.setMargin(cards, new Insets(h - CARD_OVERLAP, SIDE, 0, SIDE));
        });

        Node progress = buildProgress();
        Node community = buildCommunity();
        VBox.setMargin(progress, new Insets(24, SIDE, 0, SIDE));
        VBox.setMargin(community, new Insets(24, SIDE, 0, SIDE));
        root.getChildren().setAll(top, progress, community);
        publishRank(com.astrolauncher.rank.RankService.get().snapshot());
        loadCape();
    }

    private static double heroHeight(double width) {
        return Math.max(HERO_MIN, Math.min(HERO_MAX, Math.rint(width * 0.31)));
    }

    /** Runs {@code resize} now and whenever the width changes, outside the layout pass that changed it. */
    private void followWidth(Region r, java.util.function.DoubleConsumer resize) {
        resize.accept(r.getWidth());
        r.widthProperty().addListener((o, was, now) -> Platform.runLater(() -> resize.accept(now.doubleValue())));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Motion
    // ─────────────────────────────────────────────────────────────────────────

    /** Hero text and cards glide in one after another each time Home is opened. */
    private void playIntro() {
        if (introAnim != null) introAnim.stop();
        introAnim = Motion.glideIn(intro, 22, 70, Duration.millis(720));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Hero
    // ─────────────────────────────────────────────────────────────────────────

    private StackPane buildHero() {
        StackPane hero = new StackPane();
        hero.getStyleClass().add("home-stage");
        hero.setMinWidth(0);

        Node photo = buildHeroPhoto(hero);
        if (photo != null) hero.getChildren().add(photo);

        // Dark on the left for the text, and a soft fade into the page at the bottom.
        Color page = Color.web("#0d0b15");
        hero.getChildren().addAll(
                shade(hero, new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                        new Stop(0.00, page), new Stop(0.24, page),
                        new Stop(0.44, fade(page, 0.74)), new Stop(0.66, fade(page, 0.16)), new Stop(1.00, fade(page, 0)))),
                shade(hero, new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                        new Stop(0.00, fade(page, 0.25)), new Stop(0.25, fade(page, 0)),
                        new Stop(0.60, fade(page, 0)), new Stop(0.97, page), new Stop(1.00, page))));

        // A soft violet glow that follows the pointer across the artwork.
        javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(150);
        glow.setFill(new javafx.scene.paint.RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                new Stop(0, fade(Color.web("#8b5cf6"), 0.28)), new Stop(1, fade(Color.web("#8b5cf6"), 0))));
        glow.setMouseTransparent(true);
        glow.setManaged(false);
        glow.setOpacity(0);
        hero.getChildren().add(glow);
        hero.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_MOVED, e -> {
            glow.setOpacity(1);
            Motion.animate(glow.layoutXProperty(), e.getX(), Motion.DRIFT);
            Motion.animate(glow.layoutYProperty(), e.getY(), Motion.DRIFT);
        });
        hero.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_EXITED_TARGET, e -> {
            if (!hero.isHover()) Motion.animate(glow.opacityProperty(), 0.0, Motion.DRIFT);
        });

        // A sprinkle of stars over the artwork's sky (right side), under the text.
        Group stars = new Group();
        stars.setMouseTransparent(true);
        stars.setManaged(false);
        java.util.Random srnd = new java.util.Random(42);
        for (int i = 0; i < 26; i++) {
            javafx.scene.shape.Circle star = new javafx.scene.shape.Circle(
                    0.8 + srnd.nextDouble() * 1.3, Color.web("#e6dcff", 0.22 + srnd.nextDouble() * 0.5));
            star.layoutXProperty().bind(hero.widthProperty().multiply(0.52 + srnd.nextDouble() * 0.46));
            star.layoutYProperty().bind(hero.heightProperty().multiply(0.04 + srnd.nextDouble() * 0.40));
            stars.getChildren().add(star);
        }
        hero.getChildren().add(stars);

        // The planet assembles itself in the sky every time Home is shown.
        PlanetView planet = new PlanetView(190);
        StackPane.setAlignment(planet, Pos.TOP_RIGHT);
        StackPane.setMargin(planet, new Insets(72, SIDE + 6, 0, 0));
        hero.getChildren().add(planet);

        VBox left = buildHeroLeft();
        StackPane.setAlignment(left, Pos.TOP_LEFT);
        StackPane.setMargin(left, new Insets(34, SIDE, 0, SIDE + 4));
        left.translateYProperty().bind(hero.heightProperty().subtract(HERO_MIN).multiply(0.45));   // keeps it centred when the hero is taller

        Node leaderboardBtn = buildLeaderboardButton();
        StackPane.setAlignment(leaderboardBtn, Pos.TOP_RIGHT);
        StackPane.setMargin(leaderboardBtn, new Insets(24, SIDE, 0, 0));

        hero.getChildren().addAll(left, leaderboardBtn);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(hero.widthProperty());
        clip.heightProperty().bind(hero.heightProperty());
        hero.setClip(clip);
        return hero;
    }

    private static Color fade(Color c, double opacity) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), opacity);
    }

    private static Rectangle shade(Region over, LinearGradient fill) {
        Rectangle r = new Rectangle();
        r.widthProperty().bind(over.widthProperty());
        r.heightProperty().bind(over.heightProperty());
        r.setFill(fill);
        r.setMouseTransparent(true);
        r.setManaged(false);
        return r;
    }

    /** Pinned to the hero's top-right corner; slides the live leaderboard in as a semipage drawer. */
    private Node buildLeaderboardButton() {
        // Simple ascending-bars glyph (ranked standings), same 24-grid stroke style as LeaderboardPanel's icons.
        javafx.scene.shape.SVGPath icon = new javafx.scene.shape.SVGPath();
        icon.setContent("M4 20 V15 M10 20 V11 M16 20 V6 M2 20 H22");
        icon.getStyleClass().add("home-leaderboard-btn-icon");

        Label text = new Label("Leaderboard");
        HBox inner = new HBox(8, icon, text);
        inner.setAlignment(Pos.CENTER);

        javafx.scene.control.Button btn = new javafx.scene.control.Button();
        btn.setGraphic(inner);
        btn.getStyleClass().add("home-leaderboard-btn");
        btn.setCursor(javafx.scene.Cursor.HAND);
        btn.setOnAction(e -> openLeaderboard.run());
        btn.setAccessibleText("Open leaderboard");
        btn.hoverProperty().addListener((o, was, hovering) -> {
            Motion.animate(btn.translateYProperty(), hovering ? -2.0 : 0.0, Motion.HOVER);
            Motion.animate(icon.translateYProperty(), hovering ? -2.0 : 0.0, Motion.HOVER); // bars reach up a little further
        });
        return btn;
    }

    private VBox buildHeroLeft() {
        Account active = resolveActiveAccount();

        String who = active != null ? active.username : null;
        Label welcome = new Label(who == null || who.isBlank() ? "Welcome to" : "Welcome back, " + who);
        welcome.getStyleClass().add("home-welcome");
        Label versionChip = new Label("ASTRO v" + com.astrolauncher.update.AppVersion.CURRENT);
        versionChip.getStyleClass().add("home-version-chip");
        HBox welcomeRow = new HBox(10, welcome, versionChip);
        welcomeRow.setAlignment(Pos.CENTER_LEFT);

        Label a = new Label("Astro");
        Label b = new Label("Launcher");
        a.getStyleClass().add("home-title");
        b.getStyleClass().add("home-title");
        VBox title = new VBox(-16, a, b);
        title.getTransforms().add(new javafx.scene.transform.Shear(-0.16, 0, 0, 160));
        title.setMaxWidth(Region.USE_PREF_SIZE);
        title.setAccessibleText("Astro Launcher");

        Label sub = new Label(subText(active));
        sub.getStyleClass().add("home-hero-sub");
        Region led = new Region();
        led.getStyleClass().addAll("home-ready-led", isReady() && active != null ? "ready" : "waiting");
        HBox status = new HBox(9, led, sub);
        status.setAlignment(Pos.CENTER_LEFT);

        HBox actions = buildHeroActions(active);
        VBox.setMargin(title, new Insets(0, 0, 0, -11));   // the slant pushes the letters right; line them up again
        VBox.setMargin(actions, new Insets(18, 0, 0, 0));
        VBox.setMargin(status, new Insets(14, 0, 0, 4));

        VBox left = new VBox(0, welcomeRow, title, actions, status);
        left.setAlignment(Pos.TOP_LEFT);
        left.setMinWidth(0);
        left.setMaxHeight(Region.USE_PREF_SIZE);
        left.setPickOnBounds(false);
        intro.addAll(List.of(welcomeRow, title, actions, status));
        return left;
    }

    private String subText(Account active) {
        if (!mcDirExists()) return "Choose your Minecraft folder in Settings to get started";
        if (!versionSet()) return "Pick a version and you'll be ready to launch";
        if (active == null) return "Sign in with Astro or Microsoft to play";
        double gb = settings.maxRamMb / 1024.0;
        String ram = gb == Math.rint(gb) ? String.valueOf((long) gb) : String.format(java.util.Locale.US, "%.1f", gb);
        String loader = VersionName.of(settings.defaultVersionId).loader();
        return "Ready to launch  \u00B7  " + (loader != null ? loader + "  \u00B7  " : "") + ram + " GB memory";
    }

    private HBox buildHeroActions(Account active) {
        HBox row = new HBox(24);
        row.setAlignment(Pos.CENTER_LEFT);

        if (!mcDirExists()) {
            row.getChildren().add(launchButton("Open settings", false, () -> navigator.accept(NavPage.SETTINGS)));
        } else if (!isReady()) {
            row.getChildren().add(launchButton("Choose version", false, () -> navigator.accept(NavPage.PLAY)));
            // Until a version is chosen the selector is how the player gets unblocked right here.
            Node selector = buildVersionSelector(active);
            if (selector != null) row.getChildren().add(selector);
        } else if (active == null) {
            row.getChildren().add(launchButton("Sign in to play", false, () -> navigator.accept(NavPage.ACCOUNTS)));
        } else {
            row.getChildren().add(launchButton("Play", true, playNow));
        }
        row.getChildren().add(rankBlock());
        return row;
    }

    /** The one big button: a white pill in a violet-pink ring, with a softly breathing glow behind it. */
    private Node launchButton(String text, boolean withIcon, Runnable action) {
        Button btn = new Button(text);
        btn.getStyleClass().setAll("home-launch");
        if (withIcon) {
            btn.setGraphic(icon("M7 4 L19 12 L7 20 Z", "home-launch-icon"));
            btn.setGraphicTextGap(12);
        }
        btn.setCursor(javafx.scene.Cursor.HAND);
        btn.setOnAction(e -> action.run());

        Region glow = new Region();
        glow.getStyleClass().add("home-launch-glow");
        glow.setMouseTransparent(true);
        Region ring = new Region();
        ring.getStyleClass().add("home-launch-ring");
        ring.setMouseTransparent(true);

        StackPane box = new StackPane(glow, ring, btn);
        StackPane.setMargin(btn, new Insets(4));
        box.setMinSize(LAUNCH_W, LAUNCH_H);
        box.setPrefSize(LAUNCH_W, LAUNCH_H);
        box.setMaxSize(LAUNCH_W, LAUNCH_H);
        btn.setMinWidth(0);
        btn.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        Motion.pulse(glow, 0.45, 1.0, Duration.millis(2200));

        Runnable settle = () -> {
            double to = btn.isPressed() ? 0.975 : btn.isHover() ? 1.03 : 1.0;
            Duration d = btn.isPressed() ? Motion.PRESS : Motion.SMOOTH;
            Motion.animate(box.scaleXProperty(), to, d);
            Motion.animate(box.scaleYProperty(), to, d);
        };
        btn.hoverProperty().addListener((o, was, now) -> settle.run());
        btn.pressedProperty().addListener((o, was, now) -> settle.run());
        return box;
    }

    /** Emblem, rank name, progress bar and what is left to the next rank. Opens the Ranks page. */
    private Node rankBlock() {
        ImageView emblem = new ImageView();
        emblem.setFitWidth(58);
        emblem.setFitHeight(58);
        emblem.setPreserveRatio(true);
        emblem.setSmooth(true);

        Label name = new Label();
        name.getStyleClass().add("home-rank-name");
        Label hint = new Label();
        hint.getStyleClass().add("home-rank-hint");

        Region track = new Region();
        track.getStyleClass().add("home-rank-track");
        Region fill = new Region();
        fill.getStyleClass().add("home-rank-fill");
        final double barW = 214;
        track.setPrefSize(barW, 7);
        track.setMinSize(barW, 7);
        track.setMaxSize(barW, 7);
        fill.setMinSize(0, 7);
        fill.setPrefSize(barW, 7);
        fill.setMaxSize(barW, 7);
        // The bar slides under a rounded clip, so filling it never triggers a layout pass.
        StackPane bar = new StackPane(track, fill);
        bar.setMaxSize(barW, 7);
        bar.setMinSize(barW, 7);
        Rectangle clip = new Rectangle(barW, 7);
        clip.setArcWidth(7);
        clip.setArcHeight(7);
        bar.setClip(clip);
        fill.setTranslateX(-barW);

        VBox text = new VBox(7, name, bar, hint);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox box = new HBox(14, emblem, text);
        box.getStyleClass().add("home-rank");
        box.setAlignment(Pos.CENTER_LEFT);
        box.setCursor(javafx.scene.Cursor.HAND);
        box.setFocusTraversable(true);
        box.setOnMouseClicked(e -> navigator.accept(NavPage.RANKS));
        box.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) navigator.accept(NavPage.RANKS);
        });
        box.hoverProperty().addListener((o, was, now) -> {
            Motion.animate(emblem.scaleXProperty(), now ? 1.08 : 1.0, Motion.SMOOTH);
            Motion.animate(emblem.scaleYProperty(), now ? 1.08 : 1.0, Motion.SMOOTH);
        });

        rankViews.add(snap -> {
            emblem.setImage(loadClasspathImage(rankImage(snap)));
            double p = 0;
            if (!snap.signedIn()) {
                name.setText("Unranked");
                hint.setText("Sign in with Astro ID to earn points");
            } else {
                com.astrolauncher.rank.RankStanding st = snap.standing();
                name.setText(st.label());
                hint.setText(st.isMax() ? "Highest rank reached" : number(st.apToNext()) + " points to " + st.nextLabel());
                p = st.progress();
            }
            box.setAccessibleText("Rank: " + name.getText() + ". " + hint.getText());
            Motion.animate(fill.translateXProperty(), -barW * (1 - p), Duration.millis(1300));
        });
        return box;
    }

    private static String number(long n) {
        return String.format(java.util.Locale.US, "%,d", n);
    }

    private static String rankImage(com.astrolauncher.rank.RankSnapshot snap) {
        if (snap.signedIn()) {
            String lab = snap.standing().label().toLowerCase(java.util.Locale.ROOT);
            for (String r : RANK_IMAGES) if (lab.contains(r)) return "/images/ranks/" + r + ".png";
        }
        return "/images/ranks/stone.png";
    }

    private void publishRank(com.astrolauncher.rank.RankSnapshot snap) {
        for (Consumer<com.astrolauncher.rank.RankSnapshot> v : new ArrayList<>(rankViews)) v.accept(snap);
    }

    private static javafx.scene.shape.SVGPath icon(String path, String styleClass) {
        javafx.scene.shape.SVGPath p = new javafx.scene.shape.SVGPath();
        p.setContent(path);
        p.getStyleClass().add(styleClass);
        return p;
    }

    /** Installed versions, newest first. Changing it saves the default version just as PlayPage does. */
    private Node buildVersionSelector(Account active) {
        List<String> versions = installedVersions();
        String current = settings.defaultVersionId;
        if (versionSet() && !versions.contains(current)) versions.add(0, current);
        if (versions.isEmpty()) return null;

        ComboBox<String> combo = new ComboBox<>(FXCollections.observableArrayList(versions));
        combo.getStyleClass().add("home-version-select");
        combo.setAccessibleText("Minecraft version");
        combo.hoverProperty().addListener((o, was, hovering) -> {
            Motion.animate(combo.scaleXProperty(), hovering ? 1.03 : 1.0, Motion.HOVER);
            Motion.animate(combo.scaleYProperty(), hovering ? 1.03 : 1.0, Motion.HOVER);
        });
        if (versionSet()) combo.setValue(current);
        else combo.setPromptText("Select version");

        combo.setOnAction(e -> {
            String v = combo.getValue();
            if (v == null || v.equals(settings.defaultVersionId)) return;
            settings.defaultVersionId = v;
            settingsRepository.save(settings);
            Platform.runLater(this::rebuild); // hero changes from "Choose version" to Play
        });

        Label label = new Label("Version");
        label.getStyleClass().add("home-field-label");
        VBox box = new VBox(6, label, combo);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Quick cards
    // ─────────────────────────────────────────────────────────────────────────

    /** Jump back in, your server, your mods. Each card opens its page. */
    private HBox buildQuickRow() {
        HBox row = new HBox(16);
        for (Card c : new Card[] { versionCard(), serverQuickCard(), modsCard() }) {
            HBox.setHgrow(c, Priority.ALWAYS);
            c.setPrefWidth(0);
            c.setMinWidth(0);
            c.setMaxWidth(Double.MAX_VALUE);
            row.getChildren().add(c);
            intro.add(c);
        }
        row.setFillHeight(true);
        row.setMaxHeight(Region.USE_PREF_SIZE);
        return row;
    }

    /** What a version id means to a player: "Minecraft 1.21.4" plus the mod loader, when there is one. */
    record VersionName(String title, String loader) {
        private static final java.util.regex.Pattern FABRIC =
                java.util.regex.Pattern.compile("^(fabric|quilt)-loader-[^-]+-(.+)$", java.util.regex.Pattern.CASE_INSENSITIVE);
        private static final java.util.regex.Pattern FORGE =
                java.util.regex.Pattern.compile("^(\\d[\\w.]*)-(forge|neoforge)\\b.*$", java.util.regex.Pattern.CASE_INSENSITIVE);

        static VersionName of(String id) {
            var f = FABRIC.matcher(id);
            if (f.matches()) return new VersionName("Minecraft " + f.group(2), f.group(1).equalsIgnoreCase("quilt") ? "Quilt" : "Fabric");
            var g = FORGE.matcher(id);
            if (g.matches()) return new VersionName("Minecraft " + g.group(1), g.group(2).equalsIgnoreCase("forge") ? "Forge" : "NeoForge");
            return new VersionName(!id.isEmpty() && Character.isDigit(id.charAt(0)) ? "Minecraft " + id : id, null);
        }
    }

    private Card versionCard() {
        Label title = new Label();
        Label hint = new Label();
        String pill = null;
        if (versionSet()) {
            VersionName v = VersionName.of(settings.defaultVersionId);
            title.setText(v.title());
            pill = v.loader() != null ? v.loader() : "Selected";
            hint.setText("Selected version \u2014 click to change.");
        } else {
            title.setText("Pick a version");
            hint.setText("Browse every Minecraft release.");
        }
        return quickCard("/images/themes/diamond-dawn.jpg", pill, "idle", title, hint, () -> navigator.accept(NavPage.PLAY)).card;
    }

    private Card serverQuickCard() {
        List<com.astrolauncher.model.ServerEntry> saved = new ArrayList<>();
        if (settings.savedServers != null) {
            for (var e : settings.savedServers) if (e.address != null && !e.address.isBlank()) saved.add(e);
        }
        // Favourites first, so the card shows the server the player cares about.
        if (settings.favoriteServerAddresses != null) {
            saved.sort(Comparator.comparing((com.astrolauncher.model.ServerEntry e) ->
                    !settings.favoriteServerAddresses.contains(e.address)));
        }
        int n = saved.size();
        Label title = new Label(n == 0 ? "Find a server" : serverName(saved.get(0)));
        Label hint = new Label(n == 0 ? "Browse the directory and join in one click." : moreServers(n));
        QuickCard q = quickCard("/images/servers.png", n == 0 ? null : "Checking\u2026", "idle", title, hint,
                () -> navigator.accept(NavPage.SERVERS));
        if (n > 0) {
            // Real status: the first of up to 3 saved servers that answers is the one shown.
            List<com.astrolauncher.model.ServerEntry> tryThese = new ArrayList<>(saved.subList(0, Math.min(3, n)));
            Thread t = new Thread(() -> {
                for (var e : tryThese) {
                    try {
                        var r = com.astrolauncher.servers.ServerPinger.ping(e.address);
                        if (!r.online) continue;
                        Platform.runLater(() -> {
                            title.setText(serverName(e));
                            hint.setText((r.pingMs > 0 ? r.pingMs + " ms ping. " : "") + moreServers(n));
                            q.setPill(number(r.onlinePlayers) + " online", "ok");
                        });
                        return;
                    } catch (RuntimeException ignored) { /* counts as not reachable */ }
                }
                Platform.runLater(() -> q.setPill("Offline", "bad"));
            }, "home-server-ping");
            t.setDaemon(true);
            t.start();
        }
        return q.card;
    }

    private static String serverName(com.astrolauncher.model.ServerEntry e) {
        return e.name != null && !e.name.isBlank() ? e.name : e.address;
    }

    private static String moreServers(int n) {
        return n == 1 ? "Open your servers to join." : n + " saved servers.";
    }

    private Card modsCard() {
        Label title = new Label("Your mods");
        Label hint = new Label("Loading your mods\u2026");
        QuickCard q = quickCard("/images/themes/clockwork-night.jpg", null, "idle", title, hint, () -> navigator.accept(NavPage.MODS));
        if (!mcDirExists()) return q.card;
        Path dir = Path.of(settings.minecraftDirectory, "mods");
        Thread t = new Thread(() -> {
            int on = 0, off = 0;
            if (Files.isDirectory(dir)) {
                try (Stream<Path> files = Files.list(dir)) {
                    for (Path f : (Iterable<Path>) files::iterator) {
                        String name = f.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                        if (name.endsWith(".jar")) on++;
                        else if (name.endsWith(".jar.disabled")) off++;
                    }
                } catch (IOException | RuntimeException ignored) { /* the card keeps its neutral text */ return; }
            }
            final int fOn = on, fOff = off;
            Platform.runLater(() -> {
                if (fOn + fOff == 0) {
                    title.setText("Add your first mod");
                    hint.setText("Browse Modrinth and CurseForge.");
                } else {
                    title.setText(fOn + (fOn == 1 ? " mod on" : " mods on"));
                    hint.setText("Click to manage your mods.");
                    if (fOff > 0) q.setPill(fOff + " off", "idle");
                }
            });
        }, "home-mod-count");
        t.setDaemon(true);
        t.start();
        return q.card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Your progress
    // ─────────────────────────────────────────────────────────────────────────

    /** One quiet row of facts: time played, today's points, quests and the equipped cape. */
    private Node buildProgress() {
        Label heading = new Label("Your progress");
        heading.getStyleClass().add("av-section-title");

        Label[] played = fact(), today = fact(), quests = fact(), cape = fact();
        HBox row = new HBox();
        row.getStyleClass().add("home-facts");
        Node[] cells = {
            factCell("Time played", played, NavPage.RANKS), factCell("Points today", today, NavPage.RANKS),
            factCell("Quests", quests, NavPage.RANKS), factCell("Cape", cape, NavPage.STORE)
        };
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                Region line = new Region();
                line.getStyleClass().add("home-fact-line");
                row.getChildren().add(line);
            }
            HBox.setHgrow(cells[i], Priority.ALWAYS);
            row.getChildren().add(cells[i]);
        }

        rankViews.add(snap -> {
            var life = com.astrolauncher.rank.RankService.get().lifetime();
            double h = life.verifiedMs() / 3_600_000.0;
            if (playedAnim != null) playedAnim.stop();
            playedAnim = countTo(played[0], shownPlayed, h,
                    v -> v >= 100 ? number(Math.round(v)) + " h" : String.format(java.util.Locale.US, "%.1f h", v));
            shownPlayed = h;
            played[1].setText(number(life.sessions()) + (life.sessions() == 1 ? " session" : " sessions"));
            if (todayAnim != null) todayAnim.stop();
            int cap = snap.dailyCapAp();
            todayAnim = countTo(today[0], shownToday, snap.dayPlaytimeAp(),
                    v -> number(Math.round(v)) + " / " + number(cap));
            shownToday = snap.dayPlaytimeAp();
            today[1].setText(snap.capReached() ? "Daily limit reached" : number(snap.dailyRemainingAp()) + " left to earn");
            int total = snap.quests() == null ? 0 : snap.quests().size();
            long done = total == 0 ? 0 : snap.quests().stream().filter(com.astrolauncher.rank.QuestView::complete).count();
            if (questsAnim != null) questsAnim.stop();
            int tot = total;
            questsAnim = countTo(quests[0], shownQuests, done, v -> Math.round(v) + " / " + tot);
            shownQuests = done;
            quests[1].setText(number(life.questsDone()) + " completed in total");
        });
        capeViews.add(st -> {
            switch (st.kind()) {
                case EQUIPPED -> { cape[0].setText(st.name()); cape[1].setText("Equipped"); }
                case NONE -> { cape[0].setText("None yet"); cape[1].setText("Browse capes in the Store"); }
                case SIGNED_OUT -> { cape[0].setText("\u2013"); cape[1].setText("Sign in to wear one"); }
                case ERROR -> { cape[0].setText("\u2013"); cape[1].setText(st.name()); }
                default -> { cape[0].setText("\u2026"); cape[1].setText("Checking"); }
            }
        });

        Label inviteTitle = new Label("Keep track of every hour you play");
        inviteTitle.getStyleClass().add("home-invite-title");
        Label inviteText = new Label("Sign in with Astro ID to earn ranks, finish quests and wear capes.");
        inviteText.getStyleClass().add("home-fact-name");
        VBox inviteCopy = new VBox(5, inviteTitle, inviteText);
        inviteCopy.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(inviteCopy, Priority.ALWAYS);
        AvButton signIn = new AvButton("Sign in", AvButton.Kind.PRIMARY);
        signIn.setMinWidth(Region.USE_PREF_SIZE);
        signIn.setOnAction(e -> navigator.accept(NavPage.ACCOUNTS));
        HBox invite = new HBox(16, inviteCopy, signIn);
        invite.setAlignment(Pos.CENTER_LEFT);
        invite.getStyleClass().addAll("home-facts", "home-invite");

        // Signed out there is nothing to count yet, so one clear invitation replaces the empty numbers.
        rankViews.add(snap -> {
            row.setVisible(snap.signedIn());
            row.setManaged(snap.signedIn());
            invite.setVisible(!snap.signedIn());
            invite.setManaged(!snap.signedIn());
        });
        return new VBox(10, heading, row, invite);
    }

    /** Counts a label's number to its new value (or just sets it when animations are off / unchanged). */
    private static Timeline countTo(Label label, double from, double to, java.util.function.DoubleFunction<String> format) {
        double start = Math.max(0, from);
        if (!Motion.enabled() || Math.abs(start - to) < 0.001) {
            label.setText(format.apply(to));
            return null;
        }
        SimpleDoubleProperty v = new SimpleDoubleProperty(start);
        v.addListener((o, a, b) -> label.setText(format.apply(b.doubleValue())));
        Timeline t = new Timeline(new KeyFrame(Duration.millis(750), e -> label.setText(format.apply(to)),
                new KeyValue(v, to, Motion.EASE)));
        t.play();
        return t;
    }

    private static Label[] fact() {
        Label value = new Label();
        value.getStyleClass().add("home-fact-value");
        Label note = new Label();
        note.getStyleClass().add("home-fact-note");
        return new Label[] { value, note };
    }

    private Node factCell(String name, Label[] fact, NavPage opens) {
        Label l = new Label(name);
        l.getStyleClass().add("home-fact-name");
        VBox cell = new VBox(4, l, fact[0], fact[1]);
        cell.getStyleClass().add("home-fact");
        cell.setMinWidth(0);
        cell.setPrefWidth(0);
        cell.setMaxWidth(Double.MAX_VALUE);
        cell.setCursor(javafx.scene.Cursor.HAND);
        cell.setOnMouseClicked(e -> navigator.accept(opens));
        return cell;
    }

    /** A status card: its pill is mutable so async results (ping, cape lookup) can update it. */
    private record QuickCard(Card card, VBox text, Label pillLabel) {
        void setPill(String text, String kind) {
            pillLabel.setText(text);
            pillLabel.getStyleClass().removeAll("home-pill-ok", "home-pill-bad", "home-pill-idle");
            pillLabel.getStyleClass().add("home-pill-" + kind);
            pillLabel.setVisible(text != null);
            pillLabel.setManaged(text != null);
        }
    }

    private QuickCard quickCard(String imagePath, String pillText, String pillKind, Label title, Label hint, Runnable go) {
        Label pill = new Label();
        pill.getStyleClass().add("home-pill");
        title.getStyleClass().add("home-quick-title");
        // BUGFIX: a single-line ellipsis cut short titles that fit fine once wrapped (e.g. "2 saved
        // s…", "Amethyst…") even though the hint line right below wraps to several lines in the same
        // column. Wrap the title too instead of truncating it.
        title.setWrapText(true);
        title.setTextOverrun(OverrunStyle.ELLIPSIS);
        title.setMaxWidth(Double.MAX_VALUE);
        hint.getStyleClass().add("home-quick-hint");
        hint.setWrapText(true);
        hint.setMaxWidth(Double.MAX_VALUE);

        HBox pillRow = new HBox(pill);
        pillRow.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(6, pillRow, title, hint);
        text.setMinWidth(0);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label arrow = new Label("\u2192");
        arrow.getStyleClass().add("home-quick-arrow");
        StackPane arrowBox = new StackPane(arrow);
        arrowBox.getStyleClass().add("home-quick-arrow-box");
        arrowBox.setMinSize(34, 34);
        arrowBox.setMaxSize(34, 34);

        final ImageView[] thumbArt = { null };
        StackPane thumb = new StackPane();
        thumb.getStyleClass().add("home-thumb");
        thumb.setMinSize(104, 0);
        thumb.setPrefSize(104, 0);
        thumb.setMaxSize(104, Double.MAX_VALUE);
        Image img = loadClasspathImage(imagePath);
        if (img != null) {
            ImageView iv = new ImageView(img);
            iv.setPreserveRatio(false);
            iv.setSmooth(true);
            iv.fitWidthProperty().bind(thumb.widthProperty());
            iv.fitHeightProperty().bind(thumb.heightProperty());
            // "Cover" crop: keep the artwork's proportions and trim the overflow, never stretch it.
            Runnable cover = () -> {
                double w = thumb.getWidth(), h = thumb.getHeight();
                if (w <= 0 || h <= 0) return;
                double iw = img.getWidth(), ih = img.getHeight();
                double scale = Math.max(w / iw, h / ih);
                double vw = w / scale, vh = h / scale;
                iv.setViewport(new javafx.geometry.Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
            };
            thumb.widthProperty().addListener((o, a1, b1) -> cover.run());
            thumb.heightProperty().addListener((o, a1, b1) -> cover.run());
            thumb.getChildren().add(iv);
            thumbArt[0] = iv;

            // The art dissolves into the card toward the text instead of ending in a hard edge.
            // Painted directly (not via a CSS -fx-background-color gradient) so it's not at the mercy
            // of the stylesheet's gradient parsing — this project has a history of linear-gradient
            // rules JavaFX silently fails to parse, which is exactly what happened to the CSS version
            // of this fade (no visible dissolve at all, just the raw image to a hard edge).
            javafx.scene.paint.Color cardBg = javafx.scene.paint.Color.web("#181426");
            javafx.scene.paint.LinearGradient fadeGradient = new javafx.scene.paint.LinearGradient(
                    0, 0, 1, 0, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                    new javafx.scene.paint.Stop(0.00, javafx.scene.paint.Color.TRANSPARENT),
                    new javafx.scene.paint.Stop(0.32, javafx.scene.paint.Color.TRANSPARENT),
                    new javafx.scene.paint.Stop(0.75, cardBg.deriveColor(0, 1, 1, 0.70)),
                    new javafx.scene.paint.Stop(1.00, cardBg));
            Rectangle fade = new Rectangle();
            fade.widthProperty().bind(thumb.widthProperty());
            fade.heightProperty().bind(thumb.heightProperty());
            fade.setFill(fadeGradient);
            fade.setMouseTransparent(true);
            thumb.getChildren().add(fade);
        }
        Rectangle tclip = new Rectangle();
        tclip.widthProperty().bind(thumb.widthProperty());
        tclip.heightProperty().bind(thumb.heightProperty());
        tclip.setArcWidth(32);
        tclip.setArcHeight(32);
        thumb.setClip(tclip);

        // The arrow sits in the corner; only the hint makes room for it, so titles get the full width.
        StackPane.setAlignment(arrowBox, Pos.BOTTOM_RIGHT);
        VBox.setMargin(hint, new Insets(0, 42, 0, 0));
        StackPane body = new StackPane(text, arrowBox);
        body.setPadding(new Insets(14, 14, 14, 0));
        HBox.setHgrow(body, Priority.ALWAYS);
        body.setAlignment(Pos.CENTER_LEFT);
        HBox inner = new HBox(8, thumb, body);
        inner.setAlignment(Pos.CENTER_LEFT);
        inner.setMinHeight(132);
        inner.setPrefHeight(132);
        inner.setMaxHeight(150);

        Card card = new Card(inner).interactive();
        card.setMaxHeight(150);
        card.getStyleClass().add("home-quick");
        card.setCursor(javafx.scene.Cursor.HAND);
        card.hoverProperty().addListener((o, was, hovering) -> {
            Motion.animate(arrow.translateXProperty(), hovering ? 3.0 : 0.0, Motion.SMOOTH);
            if (thumbArt[0] != null) {
                Motion.animate(thumbArt[0].scaleXProperty(), hovering ? 1.07 : 1.0, Motion.ZOOM);
                Motion.animate(thumbArt[0].scaleYProperty(), hovering ? 1.07 : 1.0, Motion.ZOOM);
            }
        });
        card.setFocusTraversable(true);
        card.accessibleTextProperty().bind(title.textProperty());
        card.setOnMouseClicked(e -> go.run());
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) go.run();
        });
        QuickCard q = new QuickCard(card, text, pill);
        q.setPill(pillText, pillKind);
        return q;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Community
    // ─────────────────────────────────────────────────────────────────────────

    private Node buildCommunity() {
        Label title = new Label("Community");
        title.getStyleClass().add("av-section-title");

        // Three cards in a loop; two are visible at a time and the strip slides one card per step:
        // [Astrix, PINOYCraft] -> [PINOYCraft, Discord] -> [Discord, Astrix] -> ...
        List<Region> items = List.of(hostCard(), serverCard(), new DiscordCard(DISCORD_URL));
        final int n = items.size();
        final double GAP = 16;

        HBox track = new HBox(GAP);
        track.setAlignment(Pos.TOP_LEFT);
        track.setFillHeight(true);

        Pane viewport = new Pane(track) {
            @Override protected double computePrefHeight(double width) {
                double wv = width > 0 ? width : getWidth();
                double half = wv > 0 ? (wv - GAP) / 2 : -1;
                double hmax = 0;
                for (Region c : items) hmax = Math.max(hmax, c.prefHeight(half));
                return hmax;
            }
            @Override protected void layoutChildren() {
                double half = (getWidth() - GAP) / 2;
                track.resizeRelocate(0, 0, half * n + GAP * (n - 1), getHeight());
                for (Region c : items) {
                    c.setMinWidth(half);
                    c.setPrefWidth(half);
                    c.setMaxWidth(half);
                }
            }
        };
        viewport.setMinHeight(Region.USE_PREF_SIZE);
        Rectangle vclip = new Rectangle();
        vclip.widthProperty().bind(viewport.widthProperty());
        vclip.heightProperty().bind(viewport.heightProperty().add(40));   // room for card shadows below
        viewport.setClip(vclip);

        // Page dots (clickable) on the right of the heading.
        HBox dots = new HBox(6);
        dots.setAlignment(Pos.CENTER_RIGHT);
        List<Region> dotNodes = new java.util.ArrayList<>();
        for (int d = 0; d < n; d++) {
            Region dot = new Region();
            dot.getStyleClass().add("home-rot-dot");
            dot.setCursor(javafx.scene.Cursor.HAND);
            dotNodes.add(dot);
            dots.getChildren().add(dot);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(title, spacer, dots);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, header, viewport);
        final int[] index = {0};
        final boolean[] busy = {false};
        Runnable apply = () -> {
            List<Node> ordered = new java.util.ArrayList<>();
            for (int k = 0; k < n; k++) ordered.add(items.get((index[0] + k) % n));
            track.getChildren().setAll(ordered);
            track.setTranslateX(0);
            for (Region c : items) { c.setOpacity(1); c.setScaleX(1); c.setScaleY(1); }
            for (int d = 0; d < n; d++) {
                dotNodes.get(d).getStyleClass().remove("active");
                if (d == index[0]) dotNodes.get(d).getStyleClass().add("active");
            }
        };
        apply.run();

        Runnable rotate = () -> {
            if (busy[0]) return;
            if (!Motion.enabled() || box.getScene() == null) {
                index[0] = (index[0] + 1) % n;
                apply.run();
                return;
            }
            busy[0] = true;
            double step = (viewport.getWidth() - GAP) / 2 + GAP;
            Region leaving = items.get(index[0]);
            Region incoming = items.get((index[0] + 2) % n);
            incoming.setOpacity(0.0);
            incoming.setScaleX(0.92);
            incoming.setScaleY(0.92);
            javafx.animation.Interpolator ease = javafx.animation.Interpolator.SPLINE(0.65, 0.0, 0.25, 1.0);
            javafx.animation.Timeline slide = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(Duration.ZERO,
                            new javafx.animation.KeyValue(track.translateXProperty(), 0, ease),
                            new javafx.animation.KeyValue(leaving.opacityProperty(), 1, ease),
                            new javafx.animation.KeyValue(leaving.scaleXProperty(), 1, ease),
                            new javafx.animation.KeyValue(leaving.scaleYProperty(), 1, ease),
                            new javafx.animation.KeyValue(incoming.opacityProperty(), 0, ease),
                            new javafx.animation.KeyValue(incoming.scaleXProperty(), 0.92, ease),
                            new javafx.animation.KeyValue(incoming.scaleYProperty(), 0.92, ease)),
                    new javafx.animation.KeyFrame(Duration.millis(900),
                            new javafx.animation.KeyValue(track.translateXProperty(), -step, ease),
                            new javafx.animation.KeyValue(leaving.opacityProperty(), 0, ease),
                            new javafx.animation.KeyValue(leaving.scaleXProperty(), 0.92, ease),
                            new javafx.animation.KeyValue(leaving.scaleYProperty(), 0.92, ease),
                            new javafx.animation.KeyValue(incoming.opacityProperty(), 1, ease),
                            new javafx.animation.KeyValue(incoming.scaleXProperty(), 1, ease),
                            new javafx.animation.KeyValue(incoming.scaleYProperty(), 1, ease)));
            slide.setOnFinished(ev -> {
                index[0] = (index[0] + 1) % n;
                apply.run();
                busy[0] = false;
            });
            slide.play();
        };
        javafx.animation.Timeline auto = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(Duration.seconds(7), e -> rotate.run()));
        auto.setCycleCount(javafx.animation.Animation.INDEFINITE);

        for (int d = 0; d < n; d++) {
            final int target = d;
            dotNodes.get(d).setOnMouseClicked(e -> {
                if (busy[0]) return;
                index[0] = target;
                apply.run();
                if (auto.getStatus() == javafx.animation.Animation.Status.RUNNING) auto.playFromStart();
            });
        }
        // Rotate on its own; hold still while the pointer is over the cards, and stop when the page is left.
        box.hoverProperty().addListener((o, was, hover) -> {
            if (!Motion.enabled() || box.getScene() == null) return;
            if (hover) auto.pause(); else auto.play();
        });
        box.sceneProperty().addListener((o, was, scene) -> {
            if (scene != null && Motion.enabled()) auto.play(); else auto.stop();
        });
        return box;
    }

    /**
     * Discord invite card: the artwork with its baked-in link and button removed, and a real link label
     * and a real Join button laid over the same spots, scaled with the card.
     */
    private static final class DiscordCard extends Pane {
        private static final double RATIO = 941.0 / 1672.0;
        private final ImageView art = new ImageView();
        private final ImageView artTop = new ImageView();   // stretched top edge row (fills extra height)
        private final ImageView artBottom = new ImageView(); // stretched bottom edge row
        private final HBox linkRow = new HBox();
        private final Label linkHead = new Label("discord.gg/");
        private final Label linkTail = new Label();
        private final javafx.scene.shape.SVGPath linkIcon = new javafx.scene.shape.SVGPath();
        private final Button join = new Button("Join");
        private final javafx.scene.shape.SVGPath joinIcon = new javafx.scene.shape.SVGPath();

        DiscordCard(String url) {
            getStyleClass().add("home-discord-card");
            String tail = url.substring(url.lastIndexOf('/') + 1);
            linkTail.setText(tail);

            Image img = loadClasspathImageStatic("/images/discord-card.png");
            if (img != null) {
                art.setImage(img);
                art.setSmooth(true);
                art.setPreserveRatio(false);
                art.setMouseTransparent(true);
                for (ImageView e : new ImageView[] {artTop, artBottom}) {
                    e.setImage(img);
                    e.setSmooth(true);
                    e.setPreserveRatio(false);
                    e.setMouseTransparent(true);
                }
                artTop.setViewport(new javafx.geometry.Rectangle2D(0, 0, img.getWidth(), 2));
                artBottom.setViewport(new javafx.geometry.Rectangle2D(0, img.getHeight() - 2, img.getWidth(), 2));
                getChildren().addAll(artTop, artBottom, art);
            }

            linkIcon.setContent("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71 M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71");
            linkIcon.setFill(null);
            linkIcon.setStroke(javafx.scene.paint.Color.WHITE);
            linkIcon.setStrokeWidth(2.2);
            linkIcon.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
            linkHead.setStyle("-fx-text-fill: white; -fx-font-weight: 700;");
            linkTail.setStyle("-fx-text-fill: #8f88ff; -fx-font-weight: 700;");
            linkRow.getChildren().addAll(new Group(linkIcon), linkHead, linkTail);
            linkRow.setAlignment(Pos.CENTER_LEFT);
            linkRow.setCursor(javafx.scene.Cursor.HAND);
            linkRow.setOnMouseClicked(e -> open(url));
            getChildren().add(linkRow);

            try {
                joinIcon.setContent("M20.317 4.37a19.79 19.79 0 0 0-4.885-1.515.074.074 0 0 0-.079.037c-.21.375-.444.864-.608 1.25a18.27 18.27 0 0 0-5.487 0 12.64 12.64 0 0 0-.617-1.25.077.077 0 0 0-.079-.037A19.74 19.74 0 0 0 3.677 4.37a.07.07 0 0 0-.032.027C.533 9.046-.32 13.58.099 18.057a.082.082 0 0 0 .031.057 19.9 19.9 0 0 0 5.993 3.03.078.078 0 0 0 .084-.028 14.09 14.09 0 0 0 1.226-1.994.076.076 0 0 0-.041-.106 13.1 13.1 0 0 1-1.872-.892.077.077 0 0 1-.008-.128 10.2 10.2 0 0 0 .372-.292.074.074 0 0 1 .077-.01c3.928 1.793 8.18 1.793 12.062 0a.074.074 0 0 1 .078.01c.12.098.246.198.373.292a.077.077 0 0 1-.006.127 12.3 12.3 0 0 1-1.873.892.077.077 0 0 0-.041.107c.36.698.772 1.362 1.225 1.993a.076.076 0 0 0 .084.028 19.84 19.84 0 0 0 6.002-3.03.077.077 0 0 0 .032-.054c.5-5.177-.838-9.674-3.549-13.66a.061.061 0 0 0-.031-.03zM8.02 15.33c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.956-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.956 2.418-2.157 2.418zm7.975 0c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.955-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.946 2.418-2.157 2.418z");
                joinIcon.setFill(javafx.scene.paint.Color.WHITE);
                join.setGraphic(new Group(joinIcon));
            } catch (Exception ignored) { }
            join.getStyleClass().add("home-discord-join");
            join.setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
            join.setCursor(javafx.scene.Cursor.HAND);
            join.setOnAction(e -> open(url));
            getChildren().add(join);

            setMinHeight(USE_PREF_SIZE);
            javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
            clip.widthProperty().bind(widthProperty());
            clip.heightProperty().bind(heightProperty());
            clip.setArcWidth(40);
            clip.setArcHeight(40);
            setClip(clip);
        }

        private static void open(String url) {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (Exception ignored) { }
        }

        @Override
        protected double computePrefHeight(double width) {
            return (width > 0 ? width : 540) * RATIO;
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            // The art always spans the full width (nothing is cropped from the sides). If the card is taller
            // than the art, the art stays centred and its top / bottom edge rows are stretched to fill the rest.
            double dw = w, dh = w * RATIO;
            if (dh > h) { dh = h; dw = h / RATIO; }
            double ox = (w - dw) / 2, oy = (h - dh) / 2;
            if (art.getImage() != null) {
                art.setFitWidth(dw);
                art.setFitHeight(dh);
                art.relocate(ox, oy);
                artTop.setFitWidth(dw);
                artTop.setFitHeight(oy + 1);
                artTop.relocate(ox, 0);
                artBottom.setFitWidth(dw);
                artBottom.setFitHeight(oy + 1);
                artBottom.relocate(ox, oy + dh - 1);
            }

            // Link row: where the baked link sat (x 47.8%..95%, centred at y 59%). Shrink the text to fit the panel.
            double maxW = dw * 0.455;
            double fs = Math.max(9, dw * 0.032);
            linkRow.setSpacing(fs * 0.6);
            for (int pass = 0; pass < 6; pass++) {
                String font = "-fx-font-size: " + fs + "px;";
                linkHead.setStyle("-fx-text-fill: white; -fx-font-weight: 700;" + font);
                linkTail.setStyle("-fx-text-fill: #8f88ff; -fx-font-weight: 700;" + font);
                double iconScale = (fs * 1.2) / 24.0;
                linkIcon.setScaleX(iconScale);
                linkIcon.setScaleY(iconScale);
                linkRow.setSpacing(fs * 0.6);
                linkRow.applyCss();
                linkRow.autosize();
                double wNow = linkRow.getWidth();
                if (wNow <= maxW) break;
                fs = fs * maxW / wNow * 0.97;
            }
            linkRow.relocate(ox + dw * 0.478, oy + dh * 0.59 - linkRow.getHeight() / 2);

            // Join button: where the baked one sat (x 54.4%..95.4%, y 67.2%..84.5%).
            double bw = dw * 0.411, bh = dh * 0.173;
            join.setStyle("-fx-font-size: " + Math.max(10, dw * 0.044) + "px;");
            double js = (bh * 0.5) / 24.0;
            joinIcon.setScaleX(js);
            joinIcon.setScaleY(js);
            join.setGraphicTextGap(dw * 0.015);
            join.resizeRelocate(ox + dw * 0.544, oy + dh * 0.672, bw, bh);
        }
    }

    private static Image loadClasspathImageStatic(String path) {
        try (java.io.InputStream in = HomePage.class.getResourceAsStream(path)) {
            if (in == null) return null;
            Image img = new Image(in);
            return img.isError() ? null : img;
        } catch (Exception e) {
            return null;
        }
    }

    private static final String DISCORD_URL = "https://discord.gg/7BgEPqHyhN";

    private static final double BANNER_H = 132;
    private static final double PARTNER_BODY_H = 232;   // logo gap, name, text, chips and buttons

    /**
     * Partner card layout: a banner of art on top (clipped), a logo tile that overlaps the banner's
     * lower edge, then name / description / chips pinned to the bottom so both cards line up.
     */
    private Card partnerCard(Node bannerArt, Node logo, String accent, String kicker, String name, String desc, List<String> chips, Node action) {
        StackPane art = new StackPane(bannerArt);
        art.setMinHeight(BANNER_H);
        art.setPrefHeight(BANNER_H);
        art.setMaxHeight(BANNER_H);
        Region scrim = new Region();
        scrim.getStyleClass().add("home-banner-scrim");
        scrim.setMouseTransparent(true);
        Region accentLine = new Region();     // thin coloured edge along the top of the card
        accentLine.getStyleClass().add("home-accent-" + accent);
        accentLine.setMinHeight(3);
        accentLine.setPrefHeight(3);
        accentLine.setMaxHeight(3);
        StackPane.setAlignment(accentLine, Pos.TOP_CENTER);
        art.getChildren().addAll(scrim, accentLine);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(art.widthProperty());
        clip.heightProperty().bind(art.heightProperty());
        clip.setArcWidth(32);
        clip.setArcHeight(32);
        art.setClip(clip);

        Label tag = new Label("Partner");
        tag.getStyleClass().addAll("av-chip", "av-chip-accent");
        StackPane.setAlignment(tag, Pos.TOP_RIGHT);
        StackPane.setMargin(tag, new Insets(12, 12, 0, 0));

        StackPane logoTile = new StackPane(logo);
        logoTile.getStyleClass().addAll("home-logo-tile", "home-logo-" + accent);
        logoTile.setMinSize(64, 64);
        logoTile.setPrefSize(64, 64);
        logoTile.setMaxSize(64, 64);
        logoTile.setTranslateY(32);   // overlaps the banner's lower edge
        StackPane.setAlignment(logoTile, Pos.BOTTOM_LEFT);
        StackPane.setMargin(logoTile, new Insets(0, 0, 0, 20));

        StackPane banner = new StackPane(art, tag, logoTile);

        Label k = new Label(kicker);
        k.getStyleClass().addAll("home-partner-kicker", "home-kicker-" + accent);
        Label n = new Label(name);
        n.getStyleClass().add("home-partner-name");
        Label d = new Label(desc);
        d.getStyleClass().add("home-partner-desc");
        d.setWrapText(true);
        d.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.layout.FlowPane chipRow = new javafx.scene.layout.FlowPane(6, 6);   // wraps instead of truncating
        for (String c : chips) {
            Label l = new Label(c);
            l.getStyleClass().add("av-chip");
            chipRow.getChildren().add(l);
        }

        Region spring = new Region();
        VBox.setVgrow(spring, Priority.ALWAYS);
        VBox body = new VBox(6, k, n, d, spring, chipRow);
        if (action != null) body.getChildren().add(action);
        body.getStyleClass().add("home-partner-body");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox content = new VBox(banner, body);
        content.setMaxHeight(Double.MAX_VALUE);
        // All community cards are as tall as the Discord artwork. On wide windows the banner takes up the
        // extra height, showing more of its picture, instead of leaving a gap above the chips.
        if (bannerArt instanceof Region r) r.setMinSize(0, 0);
        followWidth(content, w -> {
            double h = Math.max(BANNER_H, Math.rint(w * DiscordCard.RATIO - PARTNER_BODY_H));
            art.setMinHeight(h);
            art.setPrefHeight(h);
            art.setMaxHeight(h);
        });
        return new Card(content);
    }

    private static final String HOST_URL = "https://www.astrixhostings.xyz/";
    private static final String HOST_PANEL_URL = "https://panel.astrixhostings.xyz/";

    /**
     * Finds the Astrix banner. Tries a few likely file names inside the bundled images folder, then the
     * same names next to the app / project root (no rebuild needed). Logs what it tried if none loads.
     */
    private Image loadAstrixBanner() {
        String[] names = {"astrix-banner", "astrix-hostings", "astrix", "astrixhostings", "astrix_banner", "banner-astrix"};
        String[] exts = {".png", ".jpg", ".jpeg", ".webp"};
        for (String n : names) {
            for (String e : exts) {
                Image img = loadClasspathImage("/images/" + n + e);
                if (img != null) return img;
            }
        }
        for (String n : names) {
            for (String e : exts) {
                java.io.File f = new java.io.File(n + e);
                if (f.isFile()) {
                    try {
                        Image img = new Image(f.toURI().toString());
                        if (!img.isError()) return img;
                    } catch (Exception ignored) { }
                }
            }
        }
        com.astrolauncher.logging.AppLogger.get().warn("HomePage",
                "Astrix banner not found. Put it at src/main/resources/images/astrix-banner.png and rebuild "
                        + "(or next to the app as astrix-banner.png).");
        return null;
    }

    /** Logo that fills the whole tile (inside its 2px ring) with rounded corners, so no dark gap shows around it. */
    private static Node partnerLogo(Image img) {
        double size = 60;
        ImageView iv = new ImageView(img);
        iv.setFitWidth(size);
        iv.setFitHeight(size);
        iv.setPreserveRatio(false);   // the logos are square; fill the tile exactly
        iv.setSmooth(true);
        Rectangle clip = new Rectangle(size, size);
        clip.setArcWidth(24);
        clip.setArcHeight(24);
        iv.setClip(clip);
        return iv;
    }

    private Card hostCard() {
        // Banner: the Astrix Hostings artwork, scaled to cover (falls back to a gold gradient if the image is missing).
        StackPane art = new StackPane();
        Region gradient = new Region();
        gradient.getStyleClass().add("home-banner-astrix");
        art.getChildren().add(gradient);
        Image bg = loadAstrixBanner();
        if (bg != null) {
            ImageView cover = new ImageView(bg);
            cover.setSmooth(true);
            cover.setPreserveRatio(false);
            cover.setMouseTransparent(true);
            double iw = bg.getWidth(), ih = bg.getHeight();
            DoubleBinding scale = Bindings.createDoubleBinding(
                    () -> Math.max(Math.max(art.getWidth(), 1) / iw, Math.max(art.getHeight(), BANNER_H) / ih), art.widthProperty(), art.heightProperty());
            cover.fitWidthProperty().bind(scale.multiply(iw));
            cover.fitHeightProperty().bind(scale.multiply(ih));
            art.getChildren().add(cover);
        }

        Node logo;
        Image astrixLogo = null;
        for (String n : new String[] {"astrix-logo", "astrix_logo", "astrixlogo", "astrix-hostings-logo"}) {
            astrixLogo = loadClasspathImage("/images/" + n + ".png");
            if (astrixLogo != null) break;
        }
        if (astrixLogo != null) {
            logo = partnerLogo(astrixLogo);
        } else {
            Label mono = new Label("A");
            mono.getStyleClass().add("home-logo-mono");
            logo = mono;
        }

        AvButton visit = new AvButton("Visit website", AvButton.Kind.GHOST);
        visit.setOnAction(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(HOST_URL));
            } catch (Exception ignored) { }
        });
        AvButton panel = new AvButton("Game panel", AvButton.Kind.GHOST);
        panel.setOnAction(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(HOST_PANEL_URL));
            } catch (Exception ignored) { }
        });
        HBox visitRow = new HBox(10, visit, panel);
        visitRow.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(visitRow, new Insets(4, 0, 0, 0));

        return partnerCard(art, logo, "gold", "Hosting", "Astrix Hostings",
                "Proudly Sri Lanka\u2019s first and #1 hosting provider, with our servers located right here in Sri Lanka.",
                List.of("Instant setup", "DDoS protected", "24/7 support"), visitRow);
    }

    private Card serverCard() {
        StackPane art = new StackPane();
        Region gradient = new Region();
        gradient.getStyleClass().add("home-banner-server");
        art.getChildren().add(gradient);
        Image bg = loadClasspathImage("/images/bg.png");
        if (bg != null) {
            ImageView cover = new ImageView(bg);
            cover.setSmooth(true);
            cover.setPreserveRatio(false);
            cover.setMouseTransparent(true);
            double iw = bg.getWidth(), ih = bg.getHeight();
            DoubleBinding scale = Bindings.createDoubleBinding(
                    () -> Math.max(Math.max(art.getWidth(), 1) / iw, Math.max(art.getHeight(), BANNER_H) / ih), art.widthProperty(), art.heightProperty());
            cover.fitWidthProperty().bind(scale.multiply(iw));
            cover.fitHeightProperty().bind(scale.multiply(ih));
            art.getChildren().add(cover);
        }

        Node logo;
        Image pinoy = loadClasspathImage("/images/pinoy.png");
        if (pinoy != null) {
            logo = partnerLogo(pinoy);
        } else {
            Label mono = new Label("P");
            mono.getStyleClass().add("home-logo-mono");
            logo = mono;
        }

        Label ip = new Label(COPY_IP);
        ip.getStyleClass().add("home-partner-ip");
        HBox.setHgrow(ip, Priority.ALWAYS);
        ip.setMaxWidth(Double.MAX_VALUE);
        AvButton copy = new AvButton("Copy IP", AvButton.Kind.GHOST);
        copy.setOnAction(e -> {
            try {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(COPY_IP), null);
            } catch (Exception ignored) { }
            String original = copy.getText();
            copy.setText("Copied!");
            PauseTransition revert = new PauseTransition(Duration.millis(1400));
            revert.setOnFinished(ev -> copy.setText(original));
            revert.play();
        });
        // Live status: ping the server off the FX thread and show "Online - 12/100" (or Offline) on the IP row.
        Label status = new Label("Checking\u2026");
        status.getStyleClass().add("home-partner-status");
        Thread pinger = new Thread(() -> {
            String text;
            try {
                com.astrolauncher.servers.ServerPinger.PingResult r = com.astrolauncher.servers.ServerPinger.ping(COPY_IP);
                text = r.online
                        ? "Online \u00B7 " + r.onlinePlayers + "/" + r.maxPlayers
                        : "Offline";
            } catch (Exception ex) {
                text = "Offline";
            }
            final String t = text;
            Platform.runLater(() -> {
                status.setText(t);
                status.getStyleClass().removeAll("status-online", "status-offline");
                status.getStyleClass().add(t.startsWith("Online") ? "status-online" : "status-offline");
            });
        }, "home-pinoy-ping");
        pinger.setDaemon(true);
        pinger.start();
        HBox ipRow = new HBox(10, status, ip, copy);
        ipRow.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(ipRow, new Insets(4, 0, 0, 0));

        return partnerCard(art, logo, "red", "Server", "PINOYCraft",
                "The community's favourite icy-biome survival server.",
                List.of("Survival", "Skyblock", "Prison"), ipRow);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Cape state (display only: reads what Astro ID already exposes)
    // ─────────────────────────────────────────────────────────────────────────

    private enum CapeKind { SIGNED_OUT, LOADING, NONE, EQUIPPED, ERROR }

    private record CapeState(CapeKind kind, String id, String name, String textureUrl) { }

    private void loadCape() {
        AstroId astro = AstroId.get();
        if (!astro.isSignedIn()) {
            lastCape = null;
            publish(new CapeState(CapeKind.SIGNED_OUT, null, null, null));
            return;
        }
        publish(lastCape != null ? lastCape : new CapeState(CapeKind.LOADING, null, null, null));
        final int mine = ++capeTicket;
        astro.api().cosmetics().whenComplete((c, err) -> Platform.runLater(() -> {
            if (mine != capeTicket) return;   // a newer request superseded this one
            if (err != null) {
                String raw = ErrorState.describe(err);
                String msg = ErrorState.isNetwork(raw) ? "Can't reach Astro right now" : "Couldn't load your cape";
                publish(lastCape != null ? lastCape : new CapeState(CapeKind.ERROR, null, msg, null));
                return;
            }
            if (c == null || c.equippedCape == null) {
                lastCape = new CapeState(CapeKind.NONE, null, null, null);
            } else {
                lastCape = new CapeState(CapeKind.EQUIPPED, c.equippedCape.id, c.equippedCape.name, c.equippedCape.textureUrl);
            }
            publish(lastCape);
        }));
    }

    private void publish(CapeState st) {
        for (Consumer<CapeState> v : new ArrayList<>(capeViews)) v.accept(st);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private boolean mcDirExists() {
        return settings.minecraftDirectory != null && !settings.minecraftDirectory.isBlank()
                && Files.exists(Path.of(settings.minecraftDirectory));
    }

    private boolean versionSet() {
        return settings.defaultVersionId != null && !settings.defaultVersionId.isBlank();
    }

    private boolean isReady() {
        return mcDirExists() && versionSet();
    }

    private Account resolveActiveAccount() {
        if (settings.activeAccountId == null) return null;
        return accountRepository.load().stream()
                .filter(a -> a.id.equals(settings.activeAccountId))
                .findFirst().orElse(null);
    }

    /** Versions with a JSON on disk under versions/, most recently installed first. */
    private List<String> installedVersions() {
        List<String> out = new ArrayList<>();
        if (!mcDirExists()) return out;
        Path dir = Path.of(settings.minecraftDirectory, "versions");
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(Files::isDirectory)
                    .filter(d -> Files.exists(jsonOf(d)))
                    .sorted(Comparator.comparingLong((Path d) -> jsonOf(d).toFile().lastModified()).reversed())
                    .limit(80)
                    .forEach(d -> out.add(d.getFileName().toString()));
        } catch (IOException ignored) {
        }
        return out;
    }

    private static Path jsonOf(Path versionDir) {
        String id = versionDir.getFileName().toString();
        return versionDir.resolve(id + ".json");
    }

    /**
     * /images/hero-background.jpg, fitted to the right part of the hero so its characters stand clear of the
     * text. It breathes very slowly and leans a few pixels away from the pointer. Swap the file to change it.
     */
    private Node buildHeroPhoto(StackPane hero) {
        Image image = loadClasspathImage("/images/hero-background.jpg");
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) return null;
        double imgW = image.getWidth(), imgH = image.getHeight();

        ImageView view = new ImageView(image);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        DoubleBinding scale = Bindings.createDoubleBinding(
                () -> Math.max(Math.max(hero.getWidth(), 1) * PHOTO_SHARE / imgW, (hero.getHeight() + 24) / imgH), hero.widthProperty(), hero.heightProperty());
        view.fitWidthProperty().bind(scale.multiply(imgW));
        view.fitHeightProperty().bind(scale.multiply(imgH));

        Group lean = new Group(view);           // pointer parallax lives on the wrapper, the breathing on the image
        lean.setManaged(false);
        lean.setMouseTransparent(true);
        lean.layoutXProperty().bind(hero.widthProperty().subtract(view.fitWidthProperty()));

        // When the picture is taller than the hero, crop so the characters' faces stay in view.
        lean.layoutYProperty().bind(hero.heightProperty().subtract(view.fitHeightProperty()).multiply(0.42));

        view.setScaleX(1.04);
        view.setScaleY(1.04);
        Motion.breathe(view, 1.04, 1.10, Duration.seconds(16));
        hero.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_MOVED, e -> {
            if (!Motion.enabled()) return;
            double dx = e.getX() / Math.max(1, hero.getWidth()) - 0.5, dy = e.getY() / Math.max(1, hero.getHeight()) - 0.5;
            Motion.animate(lean.translateXProperty(), -dx * 14, Motion.DRIFT);
            Motion.animate(lean.translateYProperty(), -dy * 8, Motion.DRIFT);
        });
        hero.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_EXITED_TARGET, e -> {
            if (hero.isHover()) return;
            Motion.animate(lean.translateXProperty(), 0.0, Motion.DRIFT);
            Motion.animate(lean.translateYProperty(), 0.0, Motion.DRIFT);
        });
        return lean;
    }

    private Image loadClasspathImage(String resourcePath) {
        try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            Image image = new Image(is);
            return image.isError() ? null : image;
        } catch (Exception e) {
            return null;
        }
    }
}