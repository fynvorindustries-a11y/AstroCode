package com.astrolauncher.ui.pages;

import com.astrolauncher.backup.BackupService;
import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.rank.RankService;
import com.astrolauncher.rank.RankSnapshot;
import com.astrolauncher.repository.ServerRepository;
import com.astrolauncher.ui.AppContext;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.Locale;

/**
 * A snapshot of every real counter Astro already keeps, in one place. There is no trend line here \u2014
 * nothing in this launcher yet records daily/monthly history, so this is today's totals only, not a chart.
 */
final class LabsStats {

    private final AppContext ctx;

    LabsStats(AppContext ctx) {
        this.ctx = ctx;
    }

    Node build() {
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        RankService.Lifetime life = RankService.get().lifetime();
        RankSnapshot snap = RankService.get().snapshot();
        long backups = new BackupService(DiagnosticsSupport.backupRoot(ctx.settings)).listAll().size();
        long servers = new ServerRepository().load().size();
        long versions = DiagnosticsSupport.installedVersionIds(mc).size();
        long screenshots = DiagnosticsSupport.screenshotCount(mc);
        long[] achievementProgress = LabsAchievements.progress(ctx);
        double hours = life.verifiedMs() / 3_600_000.0;

        Label kicker = new Label("ASTRO STATS");
        kicker.getStyleClass().add("labs-kicker");
        Label note = new Label("Lifetime totals, as of right now \u2014 a day-by-day trend isn't tracked yet.");
        note.getStyleClass().add("labs-sub");

        FlowPane grid = new FlowPane(14, 14);
        grid.getChildren().addAll(
                tile(formatHours(hours), "Hours played"),
                tile(String.valueOf(life.sessions()), "Sessions"),
                tile(String.valueOf(life.questsDone()), "Quests done"),
                tile(snap.signedIn() ? snap.standing().label() : "\u2014", "Rank"),
                tile(snap.signedIn() ? String.format(Locale.US, "%,d", snap.ap()) : "\u2014", "Astro Credits"),
                tile(String.valueOf(backups), "Backups kept"),
                tile(String.valueOf(servers), "Saved servers"),
                tile(String.valueOf(versions), "Installed versions"),
                tile(String.valueOf(screenshots), "Screenshots"),
                tile(achievementProgress[0] + " / " + achievementProgress[1], "Achievements"));

        VBox box = new VBox(14, kicker, note, grid);
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private static String formatHours(double h) {
        return h >= 100 ? Math.round(h) + "h" : String.format(Locale.US, "%.1fh", h);
    }

    private Node tile(String value, String label) {
        Label v = new Label(value);
        v.setStyle("-fx-font-size: 24px; -fx-font-weight: bold; -fx-text-fill: #f2f6ff;");
        Label l = new Label(label.toUpperCase(Locale.ROOT));
        l.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #8ea0c6; -fx-letter-spacing: 0.6px;");
        VBox box = new VBox(6, v, l);
        box.setPadding(new Insets(16));
        box.setPrefWidth(160);
        box.setStyle("-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 14;"
                + "-fx-border-color: rgba(160,200,255,0.12); -fx-border-radius: 14;");
        return box;
    }
}
