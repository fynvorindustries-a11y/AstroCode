package com.astrolauncher.ui.pages;

import com.astrolauncher.model.Account;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.AccountRepository;
import com.astrolauncher.repository.SettingsRepository;
import com.astrolauncher.ui.Motion;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.AvButton;
import com.astrolauncher.ui.kit.Card;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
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

    private static final double SIDE = 32;           // page side margin
    private static final double PHOTO_SHARE = 0.76;  // part of the hero's width the artwork covers
    private static final String[] RANK_IMAGES =
            {"copper", "stone", "iron", "gold", "emerald", "sapphire", "amethyst", "obsidian", "celestial"};
    private static final String COPY_IP = "play.pinoy-craft.com";

    private final LauncherSettings settings;
    private final Consumer<NavPage> navigator;
    private final AccountRepository accountRepository;
    private final SettingsRepository settingsRepository;
    private final Runnable openLeaderboard;

    private final VBox root = new VBox();
    private final List<Consumer<com.astrolauncher.rank.RankSnapshot>> rankViews = new ArrayList<>();
    // Last numbers shown in the progress facts, so they can count to the new values instead of snapping.
    private double shownPlayed, shownApHome; // start at 0: the first values count up
    private Timeline playedAnim, apAnim;
    private Label statsModsLabel; // installed-mods count in the stats rail (fed by countMods)
    private final List<Node> intro = new ArrayList<>();   // glide in, in this order
    private javafx.animation.Timeline introAnim;
    private final com.astrolauncher.rank.RankListener rankListener = new com.astrolauncher.rank.RankListener() {
        @Override public void onChanged(com.astrolauncher.rank.RankSnapshot snapshot) {
            Platform.runLater(() -> publishRank(snapshot));
        }
    };
    private final Runnable playNow;
    private boolean stale;
    // Latest news published from the Admin dashboard; null = the built-in version card below.
    private com.astrolauncher.store.StoreApi.NewsItem serverNews;
    private Label newsPill, newsTitle, newsBody, newsFoot;
    private StackPane newsArt;
    private ImageView newsIv;
    private Image newsImg;
    private Runnable newsCover;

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
        root.setMinWidth(1); // > 0 so it is honored: let the ScrollPane shrink the page to the
        // viewport. Without it the Community strip's off-screen track pref width makes the whole
        // page wider than the window and every row clips on the right (worst with the sidebar expanded).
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
        rankViews.clear();
        intro.clear();
        statsModsLabel = null;

        StackPane hero = buildHero();
        hero.setMinWidth(1);
        intro.add(hero);

        VBox quickRow = buildQuickRow();

        // Simple on purpose (mockup): hero + Quick Access only. Continue/rank/news/activity
        // live on their own pages (Play, Ranks, Labs); the Launch button is the resume path.
        VBox sections = new VBox(16, hero, quickRow);
        quickRow.setMinWidth(1);
        sections.setMinWidth(1);
        root.getChildren().setAll(sections);
        publishRank(com.astrolauncher.rank.RankService.get().snapshot());
    }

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
        // The hero takes three quarters of the content area; Quick Access sits just below.
        hero.sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                hero.minHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                        () -> Math.max(320, (now.getHeight() - 110) * 0.75), now.heightProperty()));
            }
        });
        hero.setMinHeight(320); // until the scene is known (first build)
        hero.setMinWidth(1); // > 0 so it is honored (0 is ignored): stops the artwork photo's width becoming the hero's minimum

        Node photo = buildHeroPhoto(hero);
        if (photo != null) hero.getChildren().add(photo);

        // Dark on the left for the text, and a soft fade into the page at the bottom.
        Color page = Color.web("#0d0b15");
        hero.getChildren().add(
                shade(hero, new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                        new Stop(0.00, page), new Stop(0.24, page),
                        new Stop(0.44, fade(page, 0.74)), new Stop(0.66, fade(page, 0.16)), new Stop(1.00, fade(page, 0)))));

        // A soft violet glow that follows the pointer across the artwork.
        String glowHex = com.astrolauncher.ui.HomeThemes.selected(settings).accent();
        javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(150);
        glow.setFill(new javafx.scene.paint.RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                new Stop(0, fade(Color.web(glowHex), 0.28)), new Stop(1, fade(Color.web(glowHex), 0))));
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

        VBox left = buildHeroLeft();
        StackPane.setAlignment(left, Pos.CENTER_LEFT);
        StackPane.setMargin(left, new Insets(0, SIDE, 0, SIDE));

        Node versionPill = buildVersionPill();
        StackPane.setAlignment(versionPill, Pos.TOP_RIGHT);
        StackPane.setMargin(versionPill, new Insets(20, 20, 0, 0));

        hero.getChildren().addAll(left, versionPill);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(hero.widthProperty());
        clip.heightProperty().bind(hero.heightProperty());
        clip.setArcWidth(36);
        clip.setArcHeight(36);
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

    private VBox buildHeroLeft() {
        Account active = resolveActiveAccount();

        String who = active != null ? active.username : null;
        Label welcome = new Label(who == null || who.isBlank() ? "Welcome to Astro" : "Welcome back, " + who + "!");
        welcome.getStyleClass().add("home-welcome-pill");
        HBox welcomeRow = new HBox(welcome);
        welcomeRow.setAlignment(Pos.CENTER_LEFT);

        Label a = new Label("Play Minecraft,");
        Label b = new Label("your way.");
        a.getStyleClass().add("home-title");
        b.getStyleClass().add("home-title");
        com.astrolauncher.ui.HomeThemes.Pack pack = com.astrolauncher.ui.HomeThemes.selected(settings);
        b.setTextFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0.0, Color.web(pack.accent())), new Stop(1.0, Color.web(pack.accent2()))));
        VBox title = new VBox(0, a, b);
        title.setMaxWidth(Region.USE_PREF_SIZE);
        title.setAccessibleText("Play Minecraft, your way.");

        Label sub = new Label("Fast. Modern. Packed with features.");
        sub.getStyleClass().add("home-hero-sub");

        HBox actions = buildHeroActions(active);
        VBox.setMargin(actions, new Insets(16, 0, 0, 0));
        VBox.setMargin(title, new Insets(14, 0, 0, 2));
        VBox.setMargin(sub, new Insets(10, 0, 0, 2));

        VBox left = new VBox(0, welcomeRow, title, sub, actions);
        left.setAlignment(Pos.TOP_LEFT);
        left.setMinWidth(1); // see buildHero: 0 would be ignored and the column's content minimum would force the hero wide
        left.setMaxHeight(Region.USE_PREF_SIZE);
        left.setPickOnBounds(false);
        intro.addAll(List.of(welcomeRow, title, sub, actions));
        return left;
    }

    private HBox buildHeroActions(Account active) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);

        if (!mcDirExists()) {
            row.getChildren().add(launchButton("Open settings", false, () -> navigator.accept(NavPage.SETTINGS)));
        } else if (!isReady()) {
            row.getChildren().add(launchButton("Choose version", false, () -> navigator.accept(NavPage.PLAY)));
        } else if (active == null) {
            row.getChildren().add(launchButton("Sign in to play", false, () -> navigator.accept(NavPage.ACCOUNTS)));
        } else {
            row.getChildren().add(launchButton("Launch Minecraft  \u2192", true, playNow));
        }
        row.getChildren().add(lastPlayedCard());
        return row;
    }

    /** The one big button: a violet gradient pill ("Play Minecraft" in the ready state). */
    private Node launchButton(String text, boolean withIcon, Runnable action) {
        Button btn = new Button(text);
        btn.getStyleClass().setAll("home-launch");
        if (withIcon) {
            btn.setGraphic(icon("M7 4 L19 12 L7 20 Z", "home-launch-icon"));
            btn.setGraphicTextGap(10);
        }
        if (withIcon) {
            com.astrolauncher.ui.HomeThemes.Pack pack = com.astrolauncher.ui.HomeThemes.selected(settings);
            btn.setStyle("-fx-background-color: linear-gradient(to right, " + pack.accent() + ", " + pack.accent2() + ");");
        }
        btn.setCursor(javafx.scene.Cursor.HAND);
        btn.setOnAction(e -> action.run());
        btn.setAccessibleText(text);
        Runnable settle = () -> {
            double to = btn.isPressed() ? 0.975 : btn.isHover() ? 1.03 : 1.0;
            Duration d = btn.isPressed() ? Motion.PRESS : Motion.SMOOTH;
            Motion.animate(btn.scaleXProperty(), to, d);
            Motion.animate(btn.scaleYProperty(), to, d);
        };
        btn.hoverProperty().addListener((o, was, now) -> settle.run());
        btn.pressedProperty().addListener((o, was, now) -> settle.run());
        return btn;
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

    /** Version pill pinned inside the hero's top-right corner; opens the Play page to change version. */
    private Node buildVersionPill() {
        String title = versionSet() ? VersionName.of(settings.defaultVersionId).title() : "Choose version";
        Label text = new Label(title);
        text.getStyleClass().add("home-version-pill-text");
        HBox inner = new HBox(8,
                iconNode(com.astrolauncher.util.IconRegistry.cube(), 16),
                text,
                iconNode(com.astrolauncher.util.IconRegistry.chevronDown(), 14));
        inner.setAlignment(Pos.CENTER);
        Button btn = new Button();
        btn.setGraphic(inner);
        btn.getStyleClass().add("home-version-pill");
        btn.setCursor(javafx.scene.Cursor.HAND);
        btn.setOnAction(e -> navigator.accept(NavPage.PLAY));
        btn.setAccessibleText("Minecraft version: " + title + ". Open the Play page to change it.");
        btn.hoverProperty().addListener((o, was, hovering) ->
                Motion.animate(btn.translateYProperty(), hovering ? -2.0 : 0.0, Motion.HOVER));
        return btn;
    }

    // ─────────────────────────────────────────────────────────────────
    // Quick cards
    // ─────────────────────────────────────────────────────────────────

    /** Minecraft, your server, your mods and the Store. Each card opens its page. */
    private VBox buildQuickRow() {
        Label headLabel = new Label("Quick Access");
        headLabel.getStyleClass().add("home-quick-heading");
        HBox head = new HBox(8, iconNode(com.astrolauncher.util.IconRegistry.star(), 18), headLabel);
        head.setAlignment(Pos.CENTER_LEFT);
        HBox row = new HBox(16);
        // Equal widths via grow priority from a shared base width. (Binding card widths to
        // the row's own width is circular: during the ScrollPane's pref-height pass the row
        // reports its unconstrained width, the binding inflates, and the last cards overflow
        // past the right edge instead of ending before the scrollbar.)
        for (Card c : new Card[] { modsCard(), themesCard(), serverQuickCard(), storeCard() }) {
            c.setMinWidth(1);
            c.setPrefWidth(240);
            HBox.setHgrow(c, Priority.ALWAYS);
            row.getChildren().add(c);
            intro.add(c);
        }
        row.setFillHeight(true);
        VBox section = new VBox(10, head, row);
        section.setMinWidth(1);
        return section;
    }

    /** Themes quick card: opens Settings, where the Home background picker lives. */
    private Card themesCard() {
        Label title = new Label("Themes");
        Label hint = new Label("Make it yours \u2014 pick a Home background.");
        Node art = iconNode(com.astrolauncher.util.IconRegistry.imageGlyph(), 84);
        art.getStyleClass().add("home-quick-bigicon");
        QuickCard q = quickCard(null, art, null, "idle", title, hint, "Browse  \u2192",
                () -> navigator.accept(NavPage.SETTINGS));
        return q.card;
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
        Label title = new Label("Minecraft");
        Label hint = new Label();
        if (versionSet()) {
            VersionName v = VersionName.of(settings.defaultVersionId);
            hint.setText(v.title() + (v.loader() != null ? "  \u00B7  " + v.loader() : ""));
        } else {
            hint.setText("Pick a version to play.");
        }
        QuickCard q = quickCard("/images/themes/diamond-dawn.jpg", null, null, "idle", title, hint,
                versionSet() ? "Play  \u2192" : "Choose  \u2192", () -> navigator.accept(NavPage.PLAY));
        q.setDot(versionSet());
        return q.card;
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
        Node serverArt = iconNode(com.astrolauncher.util.IconRegistry.icon(NavPage.SERVERS), 84);
        serverArt.getStyleClass().add("home-quick-bigicon");
        QuickCard q = quickCard(null, serverArt,
                n == 0 ? null : "Checking\u2026", "idle", title, hint,
                n == 0 ? "Browse  \u2192" : "Join  \u2192", () -> navigator.accept(NavPage.SERVERS));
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
                            q.setDot(true);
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
        Label title = new Label("Mods");
        Label hint = new Label("Loading your mods\u2026");
        Node puzzle = iconNode(com.astrolauncher.util.IconRegistry.icon(NavPage.MODS), 84);
        puzzle.getStyleClass().add("home-quick-bigicon");
        QuickCard q = quickCard(null, puzzle, null, "idle", title, hint, "Browse  \u2192",
                () -> navigator.accept(NavPage.MODS));
        countMods((on, off) -> {
            if (on + off == 0) {
                hint.setText("Discover and manage amazing mods.");
            } else {
                hint.setText(on + (on == 1 ? " mod installed." : " mods installed."));
                if (off > 0) q.setPill(off + " off", "idle");
            }
            if (statsModsLabel != null) statsModsLabel.setText(number(on));
        });
        return q.card;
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

    /** A status card: its pill is mutable so async results (ping, mod count) can update it. */
    private record QuickCard(Card card, VBox text, Label pillLabel, Region dot) {
        void setPill(String text, String kind) {
            pillLabel.setText(text);
            pillLabel.getStyleClass().removeAll("home-pill-ok", "home-pill-bad", "home-pill-idle");
            pillLabel.getStyleClass().add("home-pill-" + kind);
            pillLabel.setVisible(text != null);
            pillLabel.setManaged(text != null);
        }

        /** The small green "ready/online" dot in the card's top-right corner. */
        void setDot(boolean on) {
            dot.setVisible(on);
            dot.setManaged(on);
        }
    }

    private QuickCard quickCard(String imagePath, Node iconArt, String pillText, String pillKind,
                                  Label title, Label hint, String buttonText, Runnable go) {
        Label pill = new Label();
        pill.getStyleClass().add("home-pill");
        title.getStyleClass().add("home-quick-title");
        // Titles wrap instead of truncating mid-word ("2 saved servers." fits on two lines).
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
        text.setAlignment(Pos.TOP_LEFT);

        final ImageView[] artRef = { null };
        StackPane body = new StackPane();
        body.setMinHeight(148);
        body.setPrefHeight(148);
        body.setMaxHeight(148);
        body.setMinWidth(1); // > 0 so it is honored: stops the artwork's full image width becoming the body's minimum
        if (imagePath != null) {
            Image img = loadClasspathImage(imagePath);
            if (img != null) {
                ImageView iv = new ImageView(img);
                iv.setPreserveRatio(false);
                iv.setSmooth(true);
                iv.fitWidthProperty().bind(body.widthProperty());
                iv.fitHeightProperty().bind(body.heightProperty());
                // "Cover" crop: keep the artwork's proportions and trim the overflow, never stretch it.
                Runnable cover = () -> {
                    double w = body.getWidth(), h = body.getHeight();
                    if (w <= 0 || h <= 0) return;
                    double iw = img.getWidth(), ih = img.getHeight();
                    double scale = Math.max(w / iw, h / ih);
                    double vw = w / scale, vh = h / scale;
                    iv.setViewport(new javafx.geometry.Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
                };
                body.widthProperty().addListener(o -> cover.run());
                body.heightProperty().addListener(o -> cover.run());
                body.getChildren().add(iv);
                artRef[0] = iv;
                // Left shade for the text, bottom shade so the button corner stays readable.
                // Painted directly (not CSS gradients) — this project has a history of CSS
                // linear-gradients JavaFX silently fails to parse.
                Color page = Color.web("#0d0b15");
                body.getChildren().add(shade(body, new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                        new Stop(0.00, fade(page, 0.88)), new Stop(0.45, fade(page, 0.55)),
                        new Stop(0.75, fade(page, 0.12)), new Stop(1.00, fade(page, 0.05)))));
                body.getChildren().add(shade(body, new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                        new Stop(0.00, fade(page, 0.10)), new Stop(0.65, fade(page, 0.05)),
                        new Stop(1.00, fade(page, 0.55)))));
            }
        } else if (iconArt != null) {
            Region bg = new Region();
            bg.getStyleClass().add("home-quick-iconbg");
            body.getChildren().add(bg);
            StackPane.setAlignment(iconArt, Pos.CENTER_RIGHT);
            StackPane.setMargin(iconArt, new Insets(0, 26, 0, 0));
            body.getChildren().add(iconArt);
        }
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(body.widthProperty());
        clip.heightProperty().bind(body.heightProperty());
        clip.setArcWidth(36);
        clip.setArcHeight(36);
        body.setClip(clip);

        Region dot = new Region();
        dot.getStyleClass().add("home-quick-dot");
        dot.setMaxSize(10, 10); // a plain Region's max size is unbounded: without this the StackPane stretches the dot over the whole card
        StackPane.setAlignment(dot, Pos.TOP_RIGHT);
        StackPane.setMargin(dot, new Insets(12, 12, 0, 0));
        dot.setVisible(false);
        dot.setManaged(false);

        Button btn = new Button(buttonText);
        btn.getStyleClass().add("home-quick-btn");
        btn.setFocusTraversable(false);
        btn.setCursor(javafx.scene.Cursor.HAND);
        btn.setOnAction(e -> go.run());
        btn.setOnMouseClicked(e -> e.consume()); // the card underneath owns the click
        StackPane.setAlignment(btn, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(btn, new Insets(0, 12, 12, 0));

        StackPane.setAlignment(text, Pos.TOP_LEFT);
        StackPane.setMargin(text, new Insets(16, 120, 56, 16));
        body.getChildren().addAll(text, dot, btn);

        Card card = new Card(body).interactive();
        card.getStyleClass().add("home-quick");
        card.setCursor(javafx.scene.Cursor.HAND);
        card.hoverProperty().addListener((o, was, hovering) -> {
            Motion.animate(btn.translateYProperty(), hovering ? -2.0 : 0.0, Motion.SMOOTH);
            if (artRef[0] != null) {
                Motion.animate(artRef[0].scaleXProperty(), hovering ? 1.06 : 1.0, Motion.ZOOM);
                Motion.animate(artRef[0].scaleYProperty(), hovering ? 1.06 : 1.0, Motion.ZOOM);
            }
        });
        card.setFocusTraversable(true);
        card.accessibleTextProperty().bind(title.textProperty());
        card.setOnMouseClicked(e -> go.run());
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) go.run();
        });
        QuickCard q = new QuickCard(card, text, pill, dot);
        q.setPill(pillText, pillKind);
        return q;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Dashboard sections (stats rail, continue, rank progress, news, activity)
    // ─────────────────────────────────────────────────────────────────────────

    /** A stroke icon scaled into a fixed box (the 24-grid paths scale to {@code size}). */
    private static Node iconNode(javafx.scene.shape.SVGPath path, double size) {
        double sc = size / 24.0;
        path.setScaleX(sc);
        path.setScaleY(sc);
        path.setTranslateX(12 * (1 - sc));
        path.setTranslateY(12 * (1 - sc));
        StackPane box = new StackPane(path);
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        box.setMouseTransparent(true);
        return box;
    }

    private static Region spring() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    /** Counts enabled/disabled mod jars in the mods folder, off-thread. */
    private void countMods(java.util.function.BiConsumer<Integer, Integer> done) {
        if (!mcDirExists()) {
            done.accept(0, 0);
            return;
        }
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
                } catch (IOException | RuntimeException ignored) { /* keep neutral text */ }
            }
            final int fOn = on, fOff = off;
            Platform.runLater(() -> done.accept(fOn, fOff));
        }, "home-mod-count");
        t.setDaemon(true);
        t.start();
    }

    /** "Last played" mini-card beside Play (recorded in PlayPage when a launch succeeds). */
    private Node lastPlayedCard() {
        Label caption = new Label("Last played");
        caption.getStyleClass().add("home-lastplayed-caption");
        Label value = new Label(settings.lastPlayedAt > 0 ? ago(settings.lastPlayedAt) : "Not yet");
        value.getStyleClass().add("home-lastplayed-value");
        VBox text = new VBox(1, caption, value);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox box = new HBox(10, iconNode(com.astrolauncher.util.IconRegistry.clock(), 22), text);
        box.getStyleClass().add("home-lastplayed");
        box.setAlignment(Pos.CENTER_LEFT);
        String v = settings.lastPlayedVersionId;
        box.setAccessibleText("Last played: " + (settings.lastPlayedAt > 0
                ? ago(settings.lastPlayedAt) + (v != null && !v.isBlank() ? ", " + VersionName.of(v).title() : "")
                : "never yet"));
        return box;
    }

    private static String ago(long epochMs) {
        if (epochMs <= 0) return "";
        long diff = System.currentTimeMillis() - epochMs;
        if (diff < 60_000) return "just now";
        long min = diff / 60_000;
        if (min < 60) return min + "m ago";
        long h = min / 60;
        if (h < 24) return h + "h ago";
        long d = h / 24;
        if (d < 7) return d + "d ago";
        return java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.US)
                .format(java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()));
    }

    /** Right rail of the hero row: verified playtime, installed mods, current rank (all live). */
    private Node buildStatsRail() {
        Label playedValue = new Label("\u2014");
        playedValue.getStyleClass().add("home-stat-value");
        statsModsLabel = new Label("\u2026");
        statsModsLabel.getStyleClass().add("home-stat-value");
        Label rankValue = new Label("Unranked");
        rankValue.getStyleClass().add("home-stat-value");

        ImageView emblem = new ImageView();
        emblem.setFitWidth(86);
        emblem.setFitHeight(86);
        emblem.setPreserveRatio(true);
        emblem.setSmooth(true);

        Label head = new Label("Your Stats");
        head.getStyleClass().add("home-card-head");
        Label viewAll = new Label("View all  \u2192");
        viewAll.getStyleClass().add("home-view-all");
        viewAll.setCursor(javafx.scene.Cursor.HAND);
        viewAll.setOnMouseClicked(e -> navigator.accept(NavPage.RANKS));
        HBox headRow = new HBox(8, iconNode(com.astrolauncher.util.IconRegistry.chartBars(), 18), head, spring(), viewAll);
        headRow.setAlignment(Pos.CENTER_LEFT);

        VBox rows = new VBox(14,
                statRow(com.astrolauncher.util.IconRegistry.clock(), playedValue, "Playtime", NavPage.RANKS),
                statRow(com.astrolauncher.util.IconRegistry.cube(), statsModsLabel, "Installed Mods", NavPage.MODS),
                statRow(com.astrolauncher.util.IconRegistry.trophy(), rankValue, "Current Rank", NavPage.RANKS));
        HBox.setHgrow(rows, Priority.ALWAYS);

        HBox body = new HBox(10, rows, emblem);
        body.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(body, Priority.ALWAYS);

        VBox content = new VBox(16, headRow, body);
        content.setPadding(new Insets(18, 20, 18, 20));
        content.setAlignment(Pos.CENTER_LEFT);
        Card card = new Card(content);
        card.getStyleClass().add("home-stats-card");
        card.setPrefWidth(304);
        card.setMinWidth(304);
        card.setMinHeight(300);

        rankViews.add(snap -> {
            var life = com.astrolauncher.rank.RankService.get().lifetime();
            double h = life.verifiedMs() / 3_600_000.0;
            if (playedAnim != null) playedAnim.stop();
            playedAnim = countTo(playedValue, shownPlayed, h,
                    v -> v >= 100 ? number(Math.round(v)) + "h" : String.format(java.util.Locale.US, "%.1fh", v));
            shownPlayed = h;
            emblem.setImage(loadClasspathImage(rankImage(snap)));
            emblem.setOpacity(snap.signedIn() ? 1.0 : 0.55);
            rankValue.setText(snap.signedIn() ? snap.standing().label() : "Unranked");
        });
        countMods((on, off) -> {
            if (statsModsLabel != null) statsModsLabel.setText(number(on));
        });
        intro.add(card);
        return card;
    }

    private HBox statRow(javafx.scene.shape.SVGPath icon, Label value, String caption, NavPage opens) {
        Label cap = new Label(caption);
        cap.getStyleClass().add("home-stat-caption");
        VBox text = new VBox(1, value, cap);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox row = new HBox(12, iconNode(icon, 24), text);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setCursor(javafx.scene.Cursor.HAND);
        row.setOnMouseClicked(e -> navigator.accept(opens));
        return row;
    }

    /** Store quick card (the fourth card in the row): cosmetics, opens the Store. */
    private Card storeCard() {
        Label title = new Label("Store");
        Label hint = new Label("Get exclusive cosmetics and more.");
        Node storeArt = iconNode(com.astrolauncher.util.IconRegistry.icon(NavPage.STORE), 84);
        storeArt.getStyleClass().add("home-quick-bigicon");
        return quickCard(null, storeArt, null, "idle", title, hint,
                "Open  \u2192", () -> navigator.accept(NavPage.STORE)).card;
    }

    /** Last actually-launched version (falls back to the selected one), its loader and mod count. */
    private Node buildContinueCard() {
        String id = settings.lastPlayedVersionId != null && !settings.lastPlayedVersionId.isBlank()
                ? settings.lastPlayedVersionId : settings.defaultVersionId;
        VersionName v = id == null || id.isBlank() ? null : VersionName.of(id);

        Label head = new Label("Continue Playing");
        head.getStyleClass().add("home-card-head");
        Label viewAll = new Label("View all  \u2192");
        viewAll.getStyleClass().add("home-view-all");
        viewAll.setCursor(javafx.scene.Cursor.HAND);
        viewAll.setOnMouseClicked(e -> navigator.accept(NavPage.PLAY));
        HBox headRow = new HBox(8,
                iconNode(icon("M7 4 L19 12 L7 20 Z", "home-continue-head-icon"), 18), head, spring(), viewAll);
        headRow.setAlignment(Pos.CENTER_LEFT);

        Label chip = new Label(v != null ? v.title().replace("Minecraft ", "") : "");
        chip.getStyleClass().add("home-continue-chip");
        StackPane thumb = new StackPane();
        thumb.setMinSize(132, 76);
        thumb.setPrefSize(132, 76);
        thumb.setMaxSize(132, 76);
        Image timg = loadClasspathImage("/images/themes/diamond-dawn.jpg");
        if (timg != null) {
            ImageView iv = new ImageView(timg);
            iv.setPreserveRatio(false);
            iv.setSmooth(true);
            iv.fitWidthProperty().bind(thumb.widthProperty());
            iv.fitHeightProperty().bind(thumb.heightProperty());
            Runnable cover = () -> {
                double w = thumb.getWidth(), h = thumb.getHeight();
                if (w <= 0 || h <= 0) return;
                double iw = timg.getWidth(), ih = timg.getHeight();
                double scale = Math.max(w / iw, h / ih);
                double vw = w / scale, vh = h / scale;
                iv.setViewport(new javafx.geometry.Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
            };
            thumb.widthProperty().addListener(o -> cover.run());
            thumb.heightProperty().addListener(o -> cover.run());
            thumb.getChildren().add(iv);
        }
        Rectangle tclip = new Rectangle();
        tclip.widthProperty().bind(thumb.widthProperty());
        tclip.heightProperty().bind(thumb.heightProperty());
        tclip.setArcWidth(20);
        tclip.setArcHeight(20);
        thumb.setClip(tclip);
        StackPane.setAlignment(chip, Pos.TOP_LEFT);
        StackPane.setMargin(chip, new Insets(8, 0, 0, 8));
        chip.setVisible(v != null);
        chip.setManaged(v != null);
        thumb.getChildren().add(chip);

        Label title = new Label(v != null ? v.title() : "No version yet");
        title.getStyleClass().add("home-continue-title");
        String loaderName = v != null && v.loader() != null ? v.loader() : "Vanilla";
        Label sub = new Label(v == null ? "Pick a version on the Play page." : loaderName);
        sub.getStyleClass().add("home-continue-sub");
        if (v != null) {
            countMods((on, off) -> sub.setText(loaderName + "  \u00B7  " + on + (on == 1 ? " mod" : " mods")));
        }

        AvButton resume = new AvButton(v == null ? "Choose version" : "Resume", AvButton.Kind.PRIMARY);
        resume.setGraphic(icon("M7 4 L19 12 L7 20 Z", "home-continue-play-icon"));
        resume.setGraphicTextGap(8);
        resume.setOnAction(e -> {
            if (versionSet()) playNow.run();
            else navigator.accept(NavPage.PLAY);
        });
        Button gear = new Button();
        gear.getStyleClass().add("home-icon-btn");
        gear.setGraphic(iconNode(com.astrolauncher.util.IconRegistry.icon(NavPage.SETTINGS), 18));
        gear.setOnAction(e -> navigator.accept(NavPage.SETTINGS));
        gear.setAccessibleText("Launch settings");
        HBox buttons = new HBox(10, resume, gear);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox right = new VBox(8, title, sub, buttons);
        right.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox body = new HBox(14, thumb, right);
        body.setAlignment(Pos.CENTER_LEFT);

        // Daily-AP fraction along the bottom (real: today's playtime AP against the daily cap).
        Region track = new Region();
        track.getStyleClass().add("home-rank-track");
        Region fill = new Region();
        fill.getStyleClass().add("home-rank-fill");
        SimpleDoubleProperty frac = new SimpleDoubleProperty(0);
        track.setMinHeight(6);
        track.setPrefHeight(6);
        track.setMaxHeight(6);
        fill.setMinHeight(6);
        fill.setPrefHeight(6);
        fill.setMaxHeight(6);
        StackPane bar = new StackPane(track, fill);
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);
        StackPane.setAlignment(track, Pos.CENTER_LEFT);
        bar.setMinHeight(6);
        bar.setPrefHeight(6);
        Rectangle bclip = new Rectangle();
        bclip.widthProperty().bind(bar.widthProperty());
        bclip.heightProperty().bind(bar.heightProperty());
        bclip.setArcWidth(6);
        bclip.setArcHeight(6);
        bar.setClip(bclip);
        bar.setAccessibleText("Daily Astro Points progress");
        java.util.function.DoubleConsumer applyFrac = f -> {
            double w = Math.max(0, bar.getWidth()) * f;
            fill.setPrefWidth(w);
            fill.setMaxWidth(w);
        };
        frac.addListener((o, a, b) -> applyFrac.accept(b.doubleValue()));
        bar.widthProperty().addListener(o -> applyFrac.accept(frac.get()));
        rankViews.add(snap -> {
            double f = 0;
            if (snap.signedIn() && snap.dailyCapAp() > 0) {
                f = snap.dayPlaytimeAp() / (double) snap.dailyCapAp();
            }
            Motion.animate(frac, Math.min(1.0, Math.max(0.0, f)), Motion.SMOOTH);
        });

        VBox content = new VBox(12, headRow, body, bar);
        content.setPadding(new Insets(16, 18, 16, 18));
        Card card = new Card(content);
        card.getStyleClass().add("home-wide-card");
        HBox.setHgrow(card, Priority.ALWAYS);
        card.setPrefWidth(0);
        card.setMinWidth(0);
        card.setMaxWidth(Double.MAX_VALUE);
        intro.add(card);
        return card;
    }

    /** Rank + AP + progress to the next rank (signed-out shows the sign-in invite instead). */
    private Node buildRankProgressCard() {
        ImageView emblem = new ImageView();
        emblem.setFitWidth(72);
        emblem.setFitHeight(72);
        emblem.setPreserveRatio(true);
        emblem.setSmooth(true);
        Label name = new Label();
        name.getStyleClass().add("home-rankcard-name");
        Label ap = new Label();
        ap.getStyleClass().add("home-rankcard-ap");
        Label hint = new Label();
        hint.getStyleClass().add("home-rankcard-hint");
        hint.setWrapText(true);
        AvButton signIn = new AvButton("Sign in", AvButton.Kind.PRIMARY);
        signIn.setOnAction(e -> navigator.accept(NavPage.ACCOUNTS));
        signIn.setOnMouseClicked(e -> e.consume()); // the card underneath opens Ranks instead
        VBox text = new VBox(4, name, ap, hint, signIn);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox body = new HBox(14, emblem, text);
        body.setAlignment(Pos.CENTER_LEFT);

        Region track = new Region();
        track.getStyleClass().add("home-rank-track");
        Region fill = new Region();
        fill.getStyleClass().add("home-rank-fill");
        final double barW = 190;
        track.setPrefSize(barW, 7);
        track.setMinSize(barW, 7);
        track.setMaxSize(barW, 7);
        fill.setMinSize(0, 7);
        fill.setPrefSize(barW, 7);
        fill.setMaxSize(barW, 7);
        StackPane bar = new StackPane(track, fill);
        bar.setMaxSize(barW, 7);
        bar.setMinSize(barW, 7);
        Rectangle clip = new Rectangle(barW, 7);
        clip.setArcWidth(7);
        clip.setArcHeight(7);
        bar.setClip(clip);
        fill.setTranslateX(-barW);

        Label head = new Label("Your Rank Progress");
        head.getStyleClass().add("home-card-head");
        Button chart = new Button();
        chart.getStyleClass().add("home-icon-btn");
        chart.setGraphic(iconNode(com.astrolauncher.util.IconRegistry.chartBars(), 18));
        chart.setOnAction(e -> openLeaderboard.run());
        chart.setAccessibleText("Open leaderboard");
        chart.setOnMouseClicked(e -> e.consume());
        HBox headRow = new HBox(8, iconNode(com.astrolauncher.util.IconRegistry.trophy(), 18), head, spring(), chart);
        headRow.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, headRow, body, bar);
        content.setPadding(new Insets(16, 18, 16, 18));
        Card card = new Card(content).interactive();
        card.getStyleClass().add("home-wide-card");
        HBox.setHgrow(card, Priority.ALWAYS);
        card.setPrefWidth(0);
        card.setMinWidth(0);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setOnMouseClicked(e -> navigator.accept(NavPage.RANKS));

        rankViews.add(snap -> {
            emblem.setImage(loadClasspathImage(rankImage(snap)));
            emblem.setOpacity(snap.signedIn() ? 1.0 : 0.55);
            double p = 0;
            if (!snap.signedIn()) {
                name.setText("Unranked");
                ap.setText("\u2014");
                hint.setText("Sign in with Astro ID to earn points");
                signIn.setVisible(true);
                signIn.setManaged(true);
            } else {
                var st = snap.standing();
                name.setText(st.label());
                if (apAnim != null) apAnim.stop();
                apAnim = countTo(ap, shownApHome, snap.ap(), v -> number(Math.round(v)) + " AP");
                shownApHome = snap.ap();
                hint.setText(st.isMax() ? "Highest rank reached" : number(st.apToNext()) + " AP to " + st.nextLabel());
                signIn.setVisible(false);
                signIn.setManaged(false);
                p = st.progress();
            }
            Motion.animate(fill.translateXProperty(), -barW * (1 - p), Duration.millis(1300));
        });
        intro.add(card);
        return card;
    }

    /**
     * Latest-news card. The launcher has no news feed, so the card reports the build actually
     * running (real version, no invented date) and opens About, where the version lives.
     */
    private Node buildNewsCard() {
        serverNews = null;
        newsPill = new Label("Update");
        newsPill.getStyleClass().addAll("home-pill", "home-pill-idle");
        newsTitle = new Label("Astro v" + com.astrolauncher.update.AppVersion.CURRENT + " is here");
        newsTitle.getStyleClass().add("home-news-title");
        newsTitle.setWrapText(true);
        newsBody = new Label("You're running the newest build of the Astro launcher.");
        newsBody.getStyleClass().add("home-news-body");
        newsBody.setWrapText(true);
        newsFoot = new Label("This build");
        newsFoot.getStyleClass().add("home-news-foot");
        HBox footRow = new HBox(6, iconNode(com.astrolauncher.util.IconRegistry.clock(), 13), newsFoot);
        footRow.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(8, newsPill, newsTitle, newsBody, footRow);
        text.setAlignment(Pos.TOP_LEFT);

        newsArt = new StackPane();
        newsArt.setMinHeight(150);
        newsArt.setPrefHeight(150);
        newsArt.setMinWidth(1); // see quickCard: keeps the artwork's image width out of the min-width chain
        newsIv = new ImageView();
        newsIv.setPreserveRatio(false);
        newsIv.setSmooth(true);
        newsIv.fitWidthProperty().bind(newsArt.widthProperty());
        newsIv.fitHeightProperty().bind(newsArt.heightProperty());
        newsCover = () -> {
            Image img = newsImg;
            if (img == null || newsIv == null) return;
            double w = newsArt.getWidth(), h = newsArt.getHeight();
            if (w <= 0 || h <= 0) return;
            double iw = img.getWidth(), ih = img.getHeight();
            if (iw <= 0 || ih <= 0) return;
            double scale = Math.max(w / iw, h / ih);
            double vw = w / scale, vh = h / scale;
            newsIv.setViewport(new javafx.geometry.Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
        };
        newsArt.widthProperty().addListener(o -> newsCover.run());
        newsArt.heightProperty().addListener(o -> newsCover.run());
        newsArt.getChildren().add(newsIv);
        applyNewsArt(loadClasspathImage("/images/themes/castle-daybreak.jpg"));
        Color page = Color.web("#0d0b15");
        newsArt.getChildren().add(shade(newsArt, new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0.00, fade(page, 0.85)), new Stop(0.60, fade(page, 0.35)),
                new Stop(1.00, fade(page, 0.05)))));
        StackPane.setAlignment(text, Pos.TOP_LEFT);
        StackPane.setMargin(text, new Insets(16, 18, 16, 18));
        newsArt.getChildren().add(text);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(newsArt.widthProperty());
        clip.heightProperty().bind(newsArt.heightProperty());
        clip.setArcWidth(36);
        clip.setArcHeight(36);
        newsArt.setClip(clip);

        Card card = new Card(newsArt).interactive();
        card.getStyleClass().add("home-wide-card");
        HBox.setHgrow(card, Priority.ALWAYS);
        card.setPrefWidth(0);
        card.setMinWidth(0);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setOnMouseClicked(e -> {
            if (serverNews != null) showNewsDialog(serverNews);
            else navigator.accept(NavPage.ABOUT);
        });
        card.setAccessibleText("Astro v" + com.astrolauncher.update.AppVersion.CURRENT
                + " is here. You're running the newest build. Open About.");
        intro.add(card);
        fetchServerNews();
        return card;
    }

    /** Swaps the updates-card artwork (built-in art first, then the published news image). */
    private void applyNewsArt(Image img) {
        if (img == null || newsIv == null || img.getWidth() <= 0) return;
        newsImg = img;
        newsIv.setImage(img);
        if (newsCover != null) newsCover.run();
    }

    /** Pulls the newest news post from the server (Admin dashboard); anything failing keeps the built-in card. */
    private void fetchServerNews() {
        var api = com.astrolauncher.store.AstroId.get().api();
        if (api.isDemo()) return;
        api.latestNews().whenComplete((item, err) -> Platform.runLater(() -> {
            if (err != null || item == null || newsTitle == null) return;
            serverNews = item;
            if (item.title != null && !item.title.isBlank()) newsTitle.setText(item.title);
            if (item.description != null && !item.description.isBlank()) newsBody.setText(item.description);
            newsPill.setText("News");
            newsFoot.setText(newsDate(item.publishedAt));
            if (item.imageUrl != null && !item.imageUrl.isBlank()) {
                try {
                    Image remote = new Image(item.imageUrl.trim(), 1080, 0, true, true);
                    remote.progressProperty().addListener(o -> {
                        if (!remote.isError() && remote.getProgress() >= 1.0) applyNewsArt(remote);
                    });
                    if (!remote.isError() && remote.getProgress() >= 1.0) applyNewsArt(remote);
                } catch (RuntimeException ignored) {
                    // keep the built-in artwork
                }
            }
        }));
    }

    private String newsDate(String iso) {
        if (iso == null || iso.isBlank()) return "This build";
        try {
            return java.time.LocalDateTime.ofInstant(java.time.Instant.parse(iso), java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"));
        } catch (RuntimeException e) {
            return "This build";
        }
    }

    private void showNewsDialog(com.astrolauncher.store.StoreApi.NewsItem item) {
        Label t = new Label(item.title == null ? "News" : item.title);
        t.getStyleClass().add("home-card-head");
        Label b = new Label(item.description == null ? "" : item.description);
        b.getStyleClass().add("rank-note");
        b.setWrapText(true);
        b.setMaxWidth(460);
        VBox box = new VBox(10, t, b);
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(item.title == null ? "News" : item.title);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        com.astrolauncher.ui.DialogStyler.style(dialog);
        dialog.showAndWait();
    }

    /** Recent activity feed (launches, mod installs, rank-ups — recorded as they happen). */
    private Node buildRecentActivity() {
        Label head = new Label("Recent Activity");
        head.getStyleClass().add("home-card-head");
        HBox headRow = new HBox(8, iconNode(com.astrolauncher.util.IconRegistry.bolt(), 18), head);
        headRow.setAlignment(Pos.CENTER_LEFT);

        HBox items = new HBox(16);
        items.setAlignment(Pos.CENTER_LEFT);
        var entries = com.astrolauncher.util.ActivityLog.entries(settings);
        if (entries.isEmpty()) {
            Label empty = new Label("Launches, mod installs and rank-ups will show up here once you play.");
            empty.getStyleClass().add("home-activity-empty");
            empty.setWrapText(true);
            items.getChildren().add(empty);
        } else {
            for (var e : entries.subList(0, Math.min(4, entries.size()))) {
                items.getChildren().add(activityItem(e.kind(), e.title(), e.sub(), ago(e.at())));
            }
        }

        VBox content = new VBox(12, headRow, items);
        content.setMinWidth(1);
        items.setMinWidth(1);
        content.setPadding(new Insets(16, 18, 16, 18));
        content.setAlignment(Pos.CENTER_LEFT);
        StackPane wrap = new StackPane(content);
        wrap.setAlignment(Pos.CENTER_LEFT);
        wrap.setMaxHeight(Double.MAX_VALUE);
        Card card = new Card(wrap);
        card.getStyleClass().add("home-wide-card");
        HBox.setHgrow(card, Priority.ALWAYS);
        card.setPrefWidth(0);
        card.setMinWidth(1); // 0 is ignored by Region: the card must be able to shrink in the bottom row
        card.setMaxWidth(Double.MAX_VALUE);
        intro.add(card);
        return card;
    }

    private Node activityItem(String kind, String title, String sub, String when) {
        Node glyph;
        switch (kind == null ? "" : kind) {
            case "rank" -> glyph = iconNode(com.astrolauncher.util.IconRegistry.star(), 18);
            case "mod" -> glyph = iconNode(com.astrolauncher.util.IconRegistry.check(), 18);
            case "download" -> glyph = iconNode(com.astrolauncher.util.IconRegistry.download(), 18);
            case "launch" -> glyph = iconNode(icon("M7 4 L19 12 L7 20 Z", "home-activity-glyph-fill"), 18);
            default -> glyph = iconNode(com.astrolauncher.util.IconRegistry.bolt(), 18);
        }
        StackPane circle = new StackPane(glyph);
        circle.getStyleClass().add("home-activity-icon");
        circle.setMinSize(36, 36);
        circle.setPrefSize(36, 36);
        circle.setMaxSize(36, 36);
        Label t = new Label(title);
        t.getStyleClass().add("home-activity-title");
        t.setTextOverrun(OverrunStyle.ELLIPSIS);
        t.setMaxWidth(Double.MAX_VALUE);
        Label s = new Label(sub);
        s.getStyleClass().add("home-activity-sub");
        s.setTextOverrun(OverrunStyle.ELLIPSIS);
        s.setMaxWidth(Double.MAX_VALUE);
        Label w = new Label(when);
        w.getStyleClass().add("home-activity-when");
        VBox text = new VBox(1, t, s, w);
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(1);
        HBox item = new HBox(10, circle, text);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setMinWidth(1);
        HBox.setHgrow(item, Priority.ALWAYS);
        item.setAccessibleText(title + ". " + sub + ". " + when);
        return item;
    }

    /** Explore Astro Labs card (bottom-right of the dashboard). */
    private Node buildLabsCard() {
        StackPane circle = new StackPane(iconNode(com.astrolauncher.util.IconRegistry.rocket(), 24));
        circle.getStyleClass().add("home-labs-icon");
        circle.setMinSize(46, 46);
        circle.setPrefSize(46, 46);
        circle.setMaxSize(46, 46);
        Label title = new Label("Explore Astro Labs");
        title.getStyleClass().add("home-labs-title");
        Label sub = new Label("Discover new features and tools!");
        sub.getStyleClass().add("home-labs-sub");
        VBox text = new VBox(2, title, sub);
        text.setAlignment(Pos.CENTER_LEFT);
        Label arrow = new Label("\u2192");
        arrow.getStyleClass().add("home-labs-arrow");
        StackPane arrowCircle = new StackPane(arrow);
        arrowCircle.getStyleClass().add("home-labs-arrow-circle");
        arrowCircle.setMinSize(36, 36);
        arrowCircle.setPrefSize(36, 36);
        arrowCircle.setMaxSize(36, 36);
        HBox row = new HBox(14, circle, text, spring(), arrowCircle);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(18, 20, 18, 20));
        StackPane wrap = new StackPane(row);
        wrap.setAlignment(Pos.CENTER_LEFT);
        wrap.setMaxHeight(Double.MAX_VALUE);
        Card card = new Card(wrap).interactive();
        card.getStyleClass().add("home-wide-card");
        card.setPrefWidth(300);
        card.setMinWidth(300);
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setOnMouseClicked(e -> navigator.accept(NavPage.LABS));
        card.setFocusTraversable(true);
        card.setAccessibleText("Explore Astro Labs: discover new features and tools");
        intro.add(card);
        return card;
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
        track.setMinWidth(1); // the track holds off-screen cards; its pref width must not widen the page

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
        viewport.setMinWidth(1); // shrink to the page width; layoutChildren sizes the cards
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
        box.setMinWidth(1);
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
            Image img = new Image(in, 1600, 1600, true, false);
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

    /** Runs the action with the node's width now and every time its width changes. */
    private void followWidth(Region node, java.util.function.DoubleConsumer action) {
        Runnable run = () -> action.accept(node.getWidth());
        node.widthProperty().addListener(o -> run.run());
        run.run();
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
                        Image img = new Image(f.toURI().toString(), 1600, 0, true, false);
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

    /**
     * /images/hero-background.jpg, fitted to the right part of the hero so its characters stand clear of the
     * text. It breathes very slowly and leans a few pixels away from the pointer. Swap the file to change it.
     */
    private Node buildHeroPhoto(StackPane hero) {
        com.astrolauncher.ui.HomeThemes.Pack pack = com.astrolauncher.ui.HomeThemes.selected(settings);
        Image image = loadClasspathImage(pack.image());
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            image = loadClasspathImage("/images/hero-background.jpg");
        }
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            com.astrolauncher.logging.AppLogger.get().warn("HomePage",
                    "Hero photo missing for pack " + pack.image() + " (and fallback) - hero shows shade only");
            return null;
        }
        double imgW = image.getWidth(), imgH = image.getHeight();
        com.astrolauncher.logging.AppLogger.get().info("HomePage",
                "Hero photo " + imgW + "x" + imgH + " pack=" + pack.image());

        ImageView view = new ImageView(image);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        DoubleBinding scale = Bindings.createDoubleBinding(
                () -> Math.max(Math.max(hero.getWidth(), 1) / imgW, Math.max(hero.getHeight(), 1) / imgH), hero.widthProperty(), hero.heightProperty());
        view.fitWidthProperty().bind(scale.multiply(imgW));
        view.fitHeightProperty().bind(scale.multiply(imgH));

        Group lean = new Group(view);           // pointer parallax lives on the wrapper, the breathing on the image
        lean.setManaged(false);
        lean.setMouseTransparent(true);
        lean.layoutXProperty().bind(hero.widthProperty().subtract(view.fitWidthProperty()).divide(2));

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
            Image image = new Image(is, 1600, 1600, true, false);
            return image.isError() ? null : image;
        } catch (Exception e) {
            return null;
        }
    }
}