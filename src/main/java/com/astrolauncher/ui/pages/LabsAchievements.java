package com.astrolauncher.ui.pages;

import com.astrolauncher.backup.BackupService;
import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.rank.RankService;
import com.astrolauncher.repository.ServerRepository;
import com.astrolauncher.ui.AppContext;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * Milestones evaluated against counters this launcher already keeps for real (playtime, sessions, quests,
 * backups, saved servers, installed versions, screenshots). There is deliberately no separate "unlocked"
 * record: every badge is recomputed live from the real counter each time this opens, so it can never say
 * something is unlocked that the underlying data doesn't actually support.
 */
final class LabsAchievements {

    private record Def(String icon, String title, String description, long target, LongSupplier current, String unit) {}

    private final AppContext ctx;

    LabsAchievements(AppContext ctx) {
        this.ctx = ctx;
    }

    /** {unlocked, total} \u2014 lets Stats show a count without duplicating the definitions below. */
    static long[] progress(AppContext ctx) {
        List<Def> defs = defs(ctx);
        long unlocked = defs.stream().filter(d -> d.current().getAsLong() >= d.target()).count();
        return new long[]{unlocked, defs.size()};
    }

    record Highlight(String icon, String title, String description, long current, long target, boolean done) {}

    /** The achievement closest to unlocking (or, if everything's unlocked, the last one) \u2014 a real pick for
     *  the Overview card's badge, not an invented one. Null only if there are no achievements defined at all. */
    static Highlight highlight(AppContext ctx) {
        List<Def> defs = defs(ctx);
        Def best = null;
        double bestFrac = -1;
        for (Def d : defs) {
            long cur = d.current().getAsLong();
            if (cur >= d.target()) continue;
            double frac = d.target() <= 0 ? 0 : cur / (double) d.target();
            if (frac > bestFrac) { bestFrac = frac; best = d; }
        }
        if (best == null && !defs.isEmpty()) best = defs.get(defs.size() - 1);   // everything unlocked
        if (best == null) return null;
        long cur = best.current().getAsLong();
        return new Highlight(best.icon(), best.title(), best.description(), cur, best.target(), cur >= best.target());
    }

    private static List<Def> defs(AppContext ctx) {
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        RankService.Lifetime life = RankService.get().lifetime();
        long backups = new BackupService(DiagnosticsSupport.backupRoot(ctx.settings)).listAll().size();
        long servers = new ServerRepository().load().size();
        long versions = DiagnosticsSupport.installedVersionIds(mc).size();
        long screenshots = DiagnosticsSupport.screenshotCount(mc);
        long hours = Math.round(life.verifiedMs() / 3_600_000.0);

        return List.of(
                new Def("\uD83D\uDC63", "First Steps", "Play for 1 hour", 1, () -> hours, "h"),
                new Def("\u23F3", "Getting Comfortable", "Play for 10 hours", 10, () -> hours, "h"),
                new Def("\uD83D\uDCAF", "Century Club", "Play for 100 hours", 100, () -> hours, "h"),
                new Def("\uD83D\uDD01", "Regular", "Launch 10 play sessions", 10, life::sessions, ""),
                new Def("\uD83C\uDFC5", "Dedicated", "Launch 50 play sessions", 50, life::sessions, ""),
                new Def("\u2705", "Quest Taker", "Finish 1 quest", 1, () -> (long) life.questsDone(), ""),
                new Def("\uD83C\uDFC6", "Quest Master", "Finish 10 quests", 10, () -> (long) life.questsDone(), ""),
                new Def("\uD83D\uDCBE", "Backup Buddy", "Make your first backup", 1, () -> backups, ""),
                new Def("\uD83D\uDDC4", "Vault Keeper", "Keep 5 backups on hand", 5, () -> backups, ""),
                new Def("\uD83C\uDF10", "Server Hopper", "Save 3 servers", 3, () -> servers, ""),
                new Def("\uD83D\uDCDA", "Collector", "Install 2 different versions", 2, () -> versions, ""),
                new Def("\uD83D\uDDBC", "Memory Keeper", "Take 10 screenshots", 10, () -> screenshots, ""),
                new Def("\uD83D\uDCF8", "Shutterbug", "Take 50 screenshots", 50, () -> screenshots, ""));
    }

    Node build() {
        List<Def> defs = defs(ctx);
        long unlocked = defs.stream().filter(d -> d.current().getAsLong() >= d.target()).count();

        Label kicker = new Label("ASTRO ACHIEVEMENTS");
        kicker.getStyleClass().add("labs-kicker");
        Label summary = new Label(unlocked + " of " + defs.size() + " unlocked");
        summary.getStyleClass().add("labs-sub");
        Label note = new Label("These are evaluated from what this launcher already tracks \u2014 no separate "
                + "achievement history yet, so nothing here remembers when you earned one.");
        note.setWrapText(true);
        note.getStyleClass().add("labs-sub");

        FlowPane grid = new FlowPane(14, 14);
        for (Def d : defs) grid.getChildren().add(card(d));

        VBox box = new VBox(14, kicker, summary, note, grid);
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private Node card(Def d) {
        long current = d.current().getAsLong();
        boolean done = current >= d.target();
        double progress = d.target() <= 0 ? 1.0 : Math.min(1.0, current / (double) d.target());

        Label icon = new Label(d.icon());
        icon.setStyle("-fx-font-size: 26px;" + (done ? "" : " -fx-opacity: 0.45;"));
        Label title = new Label(d.title());
        title.getStyleClass().add("labs-row-title");
        Label desc = new Label(d.description());
        desc.setWrapText(true);
        desc.getStyleClass().add("labs-sub");

        ProgressBar bar = new ProgressBar(progress);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setStyle(done ? "-fx-accent: #5eead4;" : "-fx-accent: #8864ff;");
        Label count = new Label(String.format(Locale.US, "%,d / %,d%s",
                Math.min(current, d.target()), d.target(), d.unit().isBlank() ? "" : " " + d.unit()));
        count.getStyleClass().add("labs-sub");

        VBox box = new VBox(8, icon, title, desc, bar, count);
        box.setPadding(new Insets(16));
        box.setPrefWidth(220);
        box.setMaxWidth(220);
        box.setStyle("-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 14;"
                + "-fx-border-color: " + (done ? "rgba(94,234,212,0.4)" : "rgba(160,200,255,0.12)") + "; -fx-border-radius: 14;");
        return box;
    }
}
