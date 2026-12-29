package com.astrolauncher.ui.pages;

import com.astrolauncher.rank.*;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.*;
import com.astrolauncher.util.IconRegistry;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.SVGPath;

import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The global rank page, laid out like the rank chart: brand header with a "Your Rank" summary,
 * one card per rank (emblem, AP range, division chips) with a glow in the tier's accent colour,
 * the special leaderboard titles strip, then the live earning status, daily AP and quests.
 * Purely a view of {@link RankSnapshot}; it re-renders whenever the {@link RankService} reports
 * a change while the page is on screen. The ladder itself comes from the rank config — layout
 * follows the chart, numbers always come from the real config.
 */
public final class RanksPage {

    private static final NumberFormat NUM = NumberFormat.getIntegerInstance(Locale.US);
    private static Image LOGO;

    private final Consumer<NavPage> navigator;
    private final Runnable replayRankUp;
    private final VBox content = new VBox(18);
    private long lastShownAp = -1; // so the AP total can count between renders

    private final RankListener listener = new RankListener() {
        @Override public void onChanged(RankSnapshot s) { Platform.runLater(() -> render(s)); }
    };

    public RanksPage(Consumer<NavPage> navigator, Runnable replayRankUp) {
        this.navigator = navigator;
        this.replayRankUp = replayRankUp;
    }

    public VBox build() {
        VBox root = new VBox(18);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(28));
        root.getChildren().add(content);

        // Live while visible: listener for changes, a slow tick for the reset countdown.
        Timeline clock = new Timeline(new KeyFrame(javafx.util.Duration.seconds(30), e -> render(RankService.get().snapshot())));
        clock.setCycleCount(Animation.INDEFINITE);
        root.sceneProperty().addListener((o, was, scene) -> {
            if (scene == null) {
                clock.stop();
                RankService.get().removeListener(listener);
            } else {
                RankService.get().addListener(listener);
                RankService.get().refresh();
                render(RankService.get().snapshot());
                clock.play();
            }
        });
        render(RankService.get().snapshot());
        return root;
    }

    // ------------------------------------------------------------------ render

    private void render(RankSnapshot s) {
        content.getChildren().clear();
        content.getChildren().add(header(s));
        if (s.signedIn()) content.getChildren().add(trackerStatus(s));
        content.getChildren().addAll(tierGrid(s), titlesStrip());
        if (!s.signedIn()) {
            content.getChildren().add(signedOutCard(s));
            return;
        }
        content.getChildren().addAll(dailyCard(s), questsSection(s), footer(s));
    }

    // ------------------------------------------------------------------ header

    private Node header(RankSnapshot s) {
        Label brand = new Label("Astro");
        brand.getStyleClass().add("rank-brand");
        Region divider = new Region();
        divider.getStyleClass().add("rank-brand-divider");
        Label title = new Label("Ranks");
        title.getStyleClass().add("rank-page-title");
        int divisions = s.config().ranks.stream().mapToInt(t -> Math.max(1, t.divisions)).sum();
        Label sub = new Label(s.config().ranks.size() + " ranks \u2022 " + divisions
                + " divisions \u2022 Astro Points (AP)");
        sub.getStyleClass().add("rank-page-sub");
        VBox titles = new VBox(2, title, sub);
        titles.setAlignment(Pos.CENTER_LEFT);

        HBox bar = new HBox(16, logoNode(), brand, divider, titles, spring(), summaryCard(s));
        bar.setAlignment(Pos.CENTER_LEFT);
        if (s.signedIn()) {
            AvButton share = new AvButton("Share rank card", AvButton.Kind.GHOST);
            share.setTooltip(new javafx.scene.control.Tooltip("Save a shareable rank card image and copy a caption"));
            share.setOnAction(e -> shareRankCard(s, share));
            bar.getChildren().add(share);
        }
        if (replayRankUp != null) {
            AvButton replay = new AvButton("Replay rank-up", AvButton.Kind.GHOST);
            replay.setTooltip(new javafx.scene.control.Tooltip("Play the rank-up animation again (Ctrl+Shift+R)"));
            replay.setOnAction(e -> replayRankUp.run());
            bar.getChildren().add(replay);
        }
        return bar;
    }

    /** Renders the PNG rank card off-thread, copies a caption to the clipboard, and opens the image. */
    private void shareRankCard(RankSnapshot s, AvButton button) {
        String username = "Astro player";
        try {
            var sess = com.astrolauncher.store.AstroId.get().session();
            if (sess != null && sess.username != null && !sess.username.isBlank()) {
                username = sess.username;
            }
        } catch (Throwable ignored) {
            // fall through with the default name
        }
        final String user = username;
        final String accent = RankBadge.accent(s.standing().tier());
        final String next = s.standing().isMax() ? "Highest rank reached"
                : NUM.format(s.standing().apToNext()) + " AP to " + s.standing().nextLabel();
        button.setDisable(true);
        button.setText("Creating card\u2026");
        new Thread(() -> {
            try {
                Path png = ShareCards.writeRankCard(user, s.standing().label(), accent, s.ap(), s.standing().progress(), next);
                String caption = ShareCards.rankCaption(user, s.standing().label(), s.ap());
                Platform.runLater(() -> {
                    button.setDisable(false);
                    button.setText("Share rank card");
                    ShareCards.copyText(caption);
                    ShareCards.openFile(png);
                });
            } catch (Exception ex) {
                com.astrolauncher.logging.AppLogger.get().warn("RanksPage", "Rank card failed: " + ex.getMessage());
                Platform.runLater(() -> {
                    button.setDisable(false);
                    button.setText("Share rank card");
                });
            }
        }, "share-card").start();
    }

    private Node summaryCard(RankSnapshot s) {
        boolean in = s.signedIn();

        var star = IconRegistry.star();
        star.getStyleClass().add("rank-star-gold");
        Node starNode = iconNode(star, 32);
        starNode.setOpacity(in ? 1.0 : 0.45);

        Label cap = new Label("Your Rank");
        cap.getStyleClass().add("rank-summary-label");
        Label name = new Label(in ? s.standing().label() : "Not signed in");
        name.getStyleClass().add("rank-summary-name");
        VBox left = new VBox(1, cap, name);
        left.setAlignment(Pos.CENTER_LEFT);

        Region divider = new Region();
        divider.getStyleClass().add("rank-summary-divider");

        Label ap = new Label(in ? NUM.format(s.ap()) : "\u2014");
        ap.getStyleClass().add("rank-summary-ap");
        if (in && lastShownAp >= 0 && s.ap() != lastShownAp
                && com.astrolauncher.ui.Motion.enabled()) {
            javafx.beans.property.SimpleDoubleProperty v =
                    new javafx.beans.property.SimpleDoubleProperty(lastShownAp);
            long target = s.ap();
            v.addListener((o, a, b) -> ap.setText(NUM.format(Math.round(b.doubleValue()))));
            new Timeline(new KeyFrame(javafx.util.Duration.millis(650),
                    e -> ap.setText(NUM.format(target)),
                    new KeyValue(v, (double) target, com.astrolauncher.ui.Motion.EASE))).play();
        }
        if (in) lastShownAp = s.ap();
        Label next = new Label(in
                ? (s.standing().isMax() ? "Highest rank reached"
                        : NUM.format(s.standing().apToNext()) + " AP to " + s.standing().nextLabel())
                : "Sign in with Astro ID to earn AP");
        next.getStyleClass().add("rank-summary-next");
        VBox mid = new VBox(1, ap, next);
        mid.setAlignment(Pos.CENTER_LEFT);

        var crown = IconRegistry.crown();
        crown.getStyleClass().add("rank-crown-gold");
        Node crownNode = iconNode(crown, 38);
        crownNode.setOpacity(in ? 1.0 : 0.45);

        HBox row = new HBox(16, starNode, left, divider, mid, spring(), crownNode);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(12, 20, 12, 20));
        Card card = new Card(row);
        card.getStyleClass().add("rank-summary-card");
        card.setPrefWidth(480);
        card.setMinWidth(480);
        return card;
    }

    // ------------------------------------------------------------------ tier grid

    private Node tierGrid(RankSnapshot s) {
        List<RankConfig.Tier> tiers = s.config().ranks;
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(14);
        grid.setMaxWidth(Double.MAX_VALUE);
        for (int c = 0; c < 4; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(25);
            grid.getColumnConstraints().add(cc);
        }
        for (int i = 0; i < tiers.size(); i++) {
            grid.add(tierCard(s, tiers.get(i), i), i % 4, i / 4);
        }
        return grid;
    }

    private Node tierCard(RankSnapshot s, RankConfig.Tier t, int index) {
        String accent = RankBadge.accent(t);
        boolean current = s.signedIn() && index == s.standing().tierIndex();
        boolean reachedTier = s.signedIn() && index < s.standing().tierIndex();

        Label name = new Label((index + 1) + ". " + t.name);
        name.getStyleClass().add("rank-tier-name");
        if (current) name.setStyle("-fx-text-fill: " + accent + ";");

        Label pill = new Label(colorWord(t.id));
        pill.getStyleClass().add("rank-tier-pill");
        pill.setStyle("-fx-background-color: " + rgba(accent, 0.18) + "; -fx-text-fill: " + accent + ";");

        long hi = index + 1 < s.config().ranks.size() ? s.config().ranks.get(index + 1).minAp - 1 : -1;
        Label range = new Label(hi < 0 ? NUM.format(t.minAp) + "+ AP"
                : NUM.format(t.minAp) + " \u2013 " + NUM.format(hi) + " AP");
        range.getStyleClass().add("rank-tier-range");

        HBox chips = new HBox(6);
        chips.setAlignment(Pos.CENTER_LEFT);
        if (t.divisions <= 0) {
            chips.getChildren().add(ultChip(accent));
            Label ult = new Label("Ultimate");
            ult.getStyleClass().add("rank-ult-label");
            ult.setStyle("-fx-text-fill: " + accent + ";");
            chips.getChildren().add(ult);
        } else {
            for (int d = 1; d <= t.divisions; d++) {
                boolean lit = current ? d <= s.standing().division() : reachedTier;
                chips.getChildren().add(divChip(RankStanding.roman(d), lit, accent));
            }
        }

        VBox info = new VBox(7, name, pill, range, chips);
        info.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(info, Priority.ALWAYS);
        HBox row = new HBox(14, new RankBadge(t, 0, 86, false), info);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(14, 16, 14, 16));
        Card card = new Card(row);
        card.getStyleClass().add("rank-tier-card");
        card.setPrefHeight(168);
        // The tier's glow lives on the face (never a border): stronger on the current rank.
        card.getFace().setStyle("-fx-effect: dropshadow(gaussian, " + rgba(accent, current ? 0.75 : 0.38)
                + ", " + (current ? 26 : 18) + ", 0.35, 0, 4);");
        return card;
    }

    private static Node divChip(String roman, boolean lit, String accent) {
        double w = 26, h = 22;
        Polygon hex = hexShape(w, h);
        Color acc = Color.web(accent);
        hex.setFill(lit ? acc : Color.web("rgba(255,255,255,0.07)"));
        hex.setStroke(acc.deriveColor(0, 1, 1, lit ? 0.9 : 0.45));
        Label l = new Label(roman);
        l.setStyle("-fx-text-fill: " + (lit ? "#0b1118" : "rgba(214,205,240,0.75)")
                + "; -fx-font-family: Montserrat; -fx-font-weight: bold; -fx-font-size: 10px;");
        StackPane chip = new StackPane(hex, l);
        chip.setMinSize(w, h);
        chip.setPrefSize(w, h);
        return chip;
    }

    private static Node ultChip(String accent) {
        double w = 26, h = 22;
        Polygon hex = hexShape(w, h);
        Color acc = Color.web(accent);
        hex.setFill(acc);
        hex.setStroke(acc);
        var star = IconRegistry.star();
        star.getStyleClass().add("rank-star-dark");
        StackPane chip = new StackPane(hex, iconNode(star, 13));
        chip.setMinSize(w, h);
        chip.setPrefSize(w, h);
        return chip;
    }

    private static Polygon hexShape(double w, double h) {
        return new Polygon(w * 0.25, 0, w * 0.75, 0, w, h / 2, w * 0.75, h, w * 0.25, h, 0, h / 2);
    }

    /** Short colour word for a tier's pill, describing its accent colour (from the chart). */
    private static String colorWord(String tierId) {
        if (tierId == null) return "";
        return switch (tierId.toUpperCase(Locale.ROOT)) {
            case "STONE" -> "Stone Grey";
            case "COPPER" -> "Copper";
            case "IRON" -> "Silver";
            case "GOLD" -> "Gold";
            case "EMERALD" -> "Emerald";
            case "SAPPHIRE" -> "Blue";
            case "AMETHYST" -> "Purple";
            case "OBSIDIAN" -> "Obsidian";
            case "CELESTIAL" -> "Radiant";
            default -> "";
        };
    }

    // ------------------------------------------------------------------ titles strip

    private Node titlesStrip() {
        var crown = IconRegistry.crown();
        crown.getStyleClass().add("rank-crown-violet");
        Label title = new Label("Special Leaderboard Titles");
        title.getStyleClass().add("rank-titles-title");
        Label sub = new Label("Reach the top and earn exclusive titles!");
        sub.getStyleClass().add("rank-titles-sub");
        VBox leftText = new VBox(1, title, sub);
        leftText.setAlignment(Pos.CENTER_LEFT);
        HBox left = new HBox(14, iconNode(crown, 36), leftText);
        left.setAlignment(Pos.CENTER_LEFT);

        HBox row = new HBox(24, left, sep(), titleItem("100", "Top 100", "Astro Champion", "#f0b94a"),
                sep(), titleItem("10", "Top 10", "Cosmic Legend", "#a855f7"),
                sep(), topOneItem());
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(16, 24, 16, 24));
        Card card = new Card(row);
        card.getStyleClass().add("rank-titles-strip");
        return card;
    }

    private static Region sep() {
        Region r = new Region();
        r.getStyleClass().add("rank-titles-sep");
        return r;
    }

    private Node titleItem(String medal, String range, String title, String accent) {
        Circle ring = new Circle(21);
        ring.setFill(Color.web(rgba(accent, 0.16)));
        ring.setStroke(Color.web(accent));
        ring.setStrokeWidth(1.5);
        Label m = new Label(medal);
        m.setStyle("-fx-font-family: Montserrat; -fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: "
                + accent + ";");
        StackPane med = new StackPane(ring, m);
        med.setMinSize(44, 44);
        med.setPrefSize(44, 44);
        Label r = new Label(range);
        r.getStyleClass().add("rank-title-range");
        r.setStyle("-fx-text-fill: " + accent + ";");
        Label t = new Label(title);
        t.getStyleClass().add("rank-title-name");
        VBox text = new VBox(1, r, t);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox item = new HBox(12, med, text);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    private Node topOneItem() {
        var crown = IconRegistry.crown();
        crown.getStyleClass().add("rank-crown-gold");
        Label r = new Label("Top 1");
        r.getStyleClass().add("rank-title-range");
        r.setStyle("-fx-text-fill: #f0b94a;");
        Label t = new Label("Astro Sovereign");
        t.getStyleClass().add("rank-title-name");
        VBox text = new VBox(1, r, t);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox item = new HBox(12, iconNode(crown, 40), text);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    // ------------------------------------------------------------------ earning + quests

    private Node signedOutCard(RankSnapshot s) {
        EmptyState es = new EmptyState("Earn a global rank",
                "Sign in with your Astro ID to earn Astro Points (AP) from verified Minecraft playtime and Astro quests. "
                        + "Your rank follows you across every server and every device.");
        AvButton go = new AvButton("Sign in with Astro ID", AvButton.Kind.PRIMARY);
        go.setOnAction(e -> navigator.accept(NavPage.ACCOUNTS));
        es.getChildren().add(go);
        return new Card(es);
    }

    private Node trackerStatus(RankSnapshot s) {
        String text;
        String kind = "";
        PlaytimeTracker.Status t = s.tracker();
        if (s.capReached() && t.playing()) { text = "DAILY CAP REACHED, PLAYTIME NO LONGER EARNS AP TODAY"; kind = "warn"; }
        else if (!t.playing()) text = "Not in game";
        else switch (t.verdict()) {
            case ACTIVE -> { text = "EARNING: VERIFIED PLAYTIME"; kind = "ok"; }
            case UNVERIFIED_ALLOWED -> { text = "EARNING"; kind = "ok"; }
            case STARTING -> text = "STARTING UP, NOT COUNTED YET";
            case AFK_IDLE -> { text = "AFK DETECTED, PAUSED"; kind = "warn"; }
            case AFK_BACKGROUND -> { text = "GAME IN BACKGROUND, PAUSED"; kind = "warn"; }
            case MACRO_SUSPECT -> { text = "WAITING FOR NATURAL ACTIVITY, PAUSED"; kind = "warn"; }
            case SESSION_LIMIT -> { text = "SESSION LIMIT REACHED, RESTART THE GAME TO KEEP EARNING"; kind = "warn"; }
            case SUSPENDED_GAP -> text = "RESUMING";
            case DUPLICATE_INSTANCE -> text = "ANOTHER INSTANCE IS ALREADY EARNING";
            case UNVERIFIED_DENIED -> { text = "CAN'T VERIFY ACTIVITY ON THIS SYSTEM"; kind = "warn"; }
            default -> text = "Not in game";
        }
        Label chip = new Label(text);
        chip.getStyleClass().add("rank-status");
        if (!kind.isEmpty()) chip.getStyleClass().add("rank-status-" + kind);
        HBox box = new HBox(chip);
        box.setPadding(new Insets(4, 0, 0, 0));
        return box;
    }

    private Node dailyCard(RankSnapshot s) {
        RankConfig cfg = s.config();
        String accent = RankBadge.accent(s.standing().tier());

        Label title = new Label("DAILY PLAYTIME AP");
        title.getStyleClass().add("av-section-title");
        Label value = new Label(s.dayPlaytimeAp() + " / " + s.dailyCapAp() + " AP");
        value.getStyleClass().add("rank-ap");
        Label resets = new Label("Resets in " + countdown(s.dayResetsAtEpochMs() - System.currentTimeMillis()) + " (00:00 UTC)");
        resets.getStyleClass().add("rank-caption");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox top = new HBox(12, value, sp, resets);
        top.setAlignment(Pos.BASELINE_LEFT);

        double pct = s.dailyCapAp() <= 0 ? 1 : s.dayPlaytimeAp() / (double) s.dailyCapAp();
        long verifiedMin = s.dayVerifiedMs() / 60_000L, afkMin = s.dayAfkMs() / 60_000L;
        Label rule = new Label("You earn " + cfg.playtime.apPerBlock + " AP for every " + cfg.playtime.minutesPerAp
                + " minutes of verified playtime, up to " + s.dailyCapAp() + " AP a day. Quests are on top of that. "
                + "Today: " + verifiedMin + " min verified" + (afkMin > 0 ? ", " + afkMin + " min AFK (not counted)." : "."));
        rule.getStyleClass().add("rank-note");
        rule.setWrapText(true);

        VBox box = new VBox(10, title, top, new RankBar(pct, accent, false), rule);
        box.setPadding(new Insets(18, 24, 18, 24));
        return new Card(box);
    }

    private Node questsSection(RankSnapshot s) {
        VBox sec = new VBox(14);
        sec.getChildren().add(sectionTitle("Quests"));
        for (String type : new String[]{"DAILY", "WEEKLY", "SPECIAL"}) {
            List<QuestView> qs = s.quests().stream().filter(q -> q.type().equals(type)).toList();
            if (qs.isEmpty()) continue;
            String head = switch (type) { case "DAILY" -> "Daily"; case "WEEKLY" -> "Weekly"; default -> "Special"; };
            long ends = qs.stream().mapToLong(QuestView::endsAtEpochMs).filter(v -> v > 0).min().orElse(0);
            Label h = new Label(head + (ends > 0 ? "  \u00B7  resets in " + countdown(ends - System.currentTimeMillis()) : ""));
            h.getStyleClass().add("rank-caption-strong");
            VBox group = new VBox(8, h);
            for (QuestView q : qs) group.getChildren().add(questRow(q, RankBadge.accent(s.standing().tier())));
            sec.getChildren().add(group);
        }
        return sec;
    }

    private Node questRow(QuestView q, String accent) {
        Label t = new Label(q.title());
        t.getStyleClass().add("rank-quest-title");
        Label d = new Label(q.description());
        d.getStyleClass().add("rank-quest-desc");
        d.setWrapText(true);
        VBox text = new VBox(2, t, d);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label prog = new Label(q.complete() ? "Completed" : q.progressText());
        prog.getStyleClass().add("rank-quest-prog");
        VBox bar = new VBox(4, new RankBar(q.fraction(), accent, true), prog);
        bar.setMinWidth(200);
        bar.setPrefWidth(220);
        bar.setMaxWidth(220);
        bar.setAlignment(Pos.CENTER_LEFT);

        Label reward = new Label((q.complete() ? "\u2713 " : "+") + q.rewardAp() + " AP");
        reward.getStyleClass().add("rank-reward");
        if (q.complete()) reward.getStyleClass().add("rank-reward-done");
        reward.setMinWidth(84);
        reward.setPrefWidth(84);
        reward.setAlignment(Pos.CENTER);

        HBox row = new HBox(18, text, bar, reward);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("rank-quest");
        if (q.complete()) row.getStyleClass().add("rank-quest-done");
        return row;
    }

    private Node footer(RankSnapshot s) {
        String text = switch (s.sync()) {
            case SYNCED -> "Synced to your Astro account.";
            case PENDING -> s.pendingEvents() + (s.pendingEvents() == 1 ? " update is" : " updates are") + " waiting to sync to your Astro account.";
            case OFFLINE -> "Offline. Your progress is saved here and will sync automatically.";
            case LOCAL_ONLY -> "Progress is saved on this device. Account-wide sync isn't available yet, and will catch up automatically.";
            case SIGNED_OUT -> "";
        };
        Label l = new Label(text + "  AP never decreases from normal play.");
        l.getStyleClass().add("rank-note");
        l.setWrapText(true);
        return l;
    }

    // ------------------------------------------------------------------ helpers

    private static Label sectionTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("av-section-title");
        return l;
    }

    private static Region spring() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static Node logoNode() {
        Image img = logoImage();
        if (img == null) {
            Label l = new Label("A");
            l.getStyleClass().add("rank-brand");
            return l;
        }
        ImageView iv = new ImageView(img);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);
        iv.setFitWidth(44);
        iv.setFitHeight(44);
        return iv;
    }

    private static Image logoImage() {
        if (LOGO == null) {
            try {
                var url = RanksPage.class.getResource("/images/logo.png");
                if (url != null) {
                    Image im = new Image(url.toExternalForm(), 0, 96, true, true);
                    if (!im.isError()) LOGO = im;
                }
            } catch (Exception ignored) { }
        }
        return LOGO;
    }

    /** A stroke icon scaled into a fixed box (the 24-grid paths scale to {@code size}). */
    private static Node iconNode(SVGPath path, double size) {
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

    private static String rgba(String hex, double alpha) {
        Color c = Color.web(hex);
        return String.format(Locale.ROOT, "rgba(%d,%d,%d,%.2f)",
                (int) Math.round(c.getRed() * 255), (int) Math.round(c.getGreen() * 255),
                (int) Math.round(c.getBlue() * 255), alpha);
    }

    static String countdown(long ms) {
        long m = Math.max(0, ms) / 60_000L;
        long d = m / (60 * 24), h = (m / 60) % 24, mm = m % 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + mm + "m";
        return Math.max(1, mm) + "m";
    }
}
