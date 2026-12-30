package com.astrolauncher.ui.pages;

import com.astrolauncher.instances.InstanceManager;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.model.LauncherSettings;
import com.astrolauncher.repository.InstanceRepository;
import com.astrolauncher.ui.AppContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;

/**
 * Playtime statistics across all instances: totals, most-played instance and version,
 * a per-instance bar chart, and the most recently played setups. Read-only; instance
 * playtime/last-played are tracked by the Instance Manager.
 */
public class StatsPage {

    private static final DateTimeFormatter DAY_FMT =
            DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault());

    private final AppContext appContext;
    private final InstanceRepository repository = new InstanceRepository();

    public StatsPage(AppContext appContext) {
        this.appContext = appContext;
    }

    public VBox build() {
        VBox root = new VBox(18);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(28));

        Label title = new Label("Stats");
        title.getStyleClass().add("section-header");
        Label sub = new Label("Your playtime across every instance — where the hours went.");
        sub.getStyleClass().add("play-card-hint");
        sub.setWrapText(true);
        VBox titles = new VBox(4, title, sub);

        List<LauncherInstance> instances = repository.load();
        root.getChildren().add(titles);

        if (instances.isEmpty()) {
            Label empty = new Label("No instances yet. Create one in the Instances page and your "
                    + "stats will show up here as you play.");
            empty.getStyleClass().add("play-card-hint");
            empty.setWrapText(true);
            root.getChildren().add(empty);
            return root;
        }

        long totalSeconds = 0;
        int totalMods = 0;
        Map<String, Long> byVersion = new HashMap<>();
        LauncherInstance mostPlayed = null;
        for (LauncherInstance inst : instances) {
            totalSeconds += Math.max(0, inst.playtimeSeconds);
            byVersion.merge(inst.versionId == null || inst.versionId.isBlank() ? "(no version)" : inst.versionId,
                    Math.max(0, inst.playtimeSeconds), Long::sum);
            if (mostPlayed == null || inst.playtimeSeconds > mostPlayed.playtimeSeconds) mostPlayed = inst;
            try {
                totalMods += InstanceManager.modCount(inst);
            } catch (Throwable ignored) {
                // cosmetic total only
            }
        }
        String favoriteVersion = byVersion.entrySet().stream()
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("\u2014");

        // ---- summary tiles ----
        HBox tiles = new HBox(12,
                statTile("Total playtime", formatPlaytime(totalSeconds)),
                statTile("Instances", String.valueOf(instances.size())),
                statTile("Most played", mostPlayed == null ? "\u2014" : displayName(mostPlayed)),
                statTile("Favorite version", favoriteVersion),
                statTile("Mods installed", String.valueOf(totalMods)));
        tiles.setAlignment(Pos.CENTER_LEFT);
        root.getChildren().add(tiles);

        // ---- daily seed challenge ----
        LauncherSettings settings = appContext.settings;
        String today = LocalDate.now().toString();
        boolean todays = today.equals(settings.dailyChallengeDate);
        LauncherInstance challengeInst = null;
        if (todays && settings.dailyChallengeInstanceId != null) {
            for (LauncherInstance inst : instances) {
                if (settings.dailyChallengeInstanceId.equals(inst.id)) {
                    challengeInst = inst;
                    break;
                }
            }
        }
        String challengeStatus;
        if (todays && settings.dailyChallengeClaimed) {
            challengeStatus = "Completed today \u2713";
        } else if (challengeInst != null) {
            challengeStatus = "In progress on \u201c" + displayName(challengeInst)
                    + "\u201d \u2014 claim it from Instances \u2192 Daily Challenge";
        } else {
            challengeStatus = "Not started today \u2014 create today's instance from Instances \u2192 Daily Challenge";
        }
        Label challengeTitle = new Label("Daily Seed Challenge");
        challengeTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");
        Label seedLine = new Label("Today's seed: " + dailySeed(LocalDate.now()));
        seedLine.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 13px; -fx-font-weight: bold;");
        Label statusLine = new Label(challengeStatus);
        statusLine.getStyleClass().add("play-card-hint");
        statusLine.setWrapText(true);
        VBox challengeCard = new VBox(6, challengeTitle, seedLine, statusLine);
        challengeCard.getStyleClass().addAll("settings-section", "settings-panel");
        challengeCard.setPadding(new Insets(16, 18, 16, 18));
        challengeCard.setMinWidth(1);
        root.getChildren().add(challengeCard);

        // ---- bar chart: playtime per instance ----
        Label chartTitle = new Label("Playtime by instance");
        chartTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");
        List<LauncherInstance> ranked = new ArrayList<>(instances);
        ranked.sort(Comparator.comparingLong((LauncherInstance i) -> i.playtimeSeconds).reversed()
                .thenComparing(i -> displayName(i).toLowerCase(Locale.ROOT)));
        long maxSeconds = ranked.isEmpty() ? 0 : ranked.get(0).playtimeSeconds;
        VBox chart = new VBox(8);
        if (maxSeconds <= 0) {
            Label none = new Label("No playtime recorded yet \u2014 launch an instance and the hours will chart here.");
            none.getStyleClass().add("play-card-hint");
            chart.getChildren().add(none);
        } else {
            for (LauncherInstance inst : ranked.subList(0, Math.min(8, ranked.size()))) {
                Label name = new Label(displayName(inst));
                name.setPrefWidth(230);
                name.setMinWidth(230);
                name.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 12.5px;");
                double fraction = maxSeconds <= 0 ? 0 : (double) inst.playtimeSeconds / (double) maxSeconds;
                Region bar = new Region();
                bar.setMinHeight(16);
                bar.setPrefHeight(16);
                bar.setPrefWidth(Math.max(6, 420 * fraction));
                bar.setStyle("-fx-background-color: linear-gradient(to right, #7c5cff, #b44dff);"
                        + " -fx-background-radius: 8;");
                Label hours = new Label(formatPlaytime(inst.playtimeSeconds));
                hours.getStyleClass().add("play-card-hint");
                HBox row = new HBox(10, name, bar, hours);
                row.setAlignment(Pos.CENTER_LEFT);
                chart.getChildren().add(row);
            }
        }
        VBox chartCard = new VBox(12, chartTitle, chart);
        chartCard.getStyleClass().addAll("settings-section", "settings-panel");
        chartCard.setPadding(new Insets(16, 18, 16, 18));
        chartCard.setMinWidth(1);
        root.getChildren().add(chartCard);

        // ---- recently played ----
        Label recentTitle = new Label("Recently played");
        recentTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");
        List<LauncherInstance> recent = new ArrayList<>(instances);
        recent.sort(Comparator.comparingLong((LauncherInstance i) -> i.lastPlayedAtMs).reversed());
        VBox recentBox = new VBox(8);
        boolean anyRecent = false;
        for (LauncherInstance inst : recent) {
            if (inst.lastPlayedAtMs <= 0) continue;
            anyRecent = true;
            Label name = new Label(displayName(inst));
            name.setStyle("-fx-text-fill: #efeaff; -fx-font-size: 13px; -fx-font-weight: bold;");
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMinWidth(1);
            Label when = new Label(DAY_FMT.format(Instant.ofEpochMilli(inst.lastPlayedAtMs)));
            when.getStyleClass().add("play-card-hint");
            Label time = new Label(formatPlaytime(inst.playtimeSeconds));
            time.getStyleClass().add("play-card-hint");
            time.setPrefWidth(90);
            HBox row = new HBox(10, name, when, time);
            row.setAlignment(Pos.CENTER_LEFT);
            recentBox.getChildren().add(row);
            if (recentBox.getChildren().size() >= 5) break;
        }
        if (!anyRecent) {
            Label none = new Label("Nothing played yet.");
            none.getStyleClass().add("play-card-hint");
            recentBox.getChildren().add(none);
        }
        VBox recentCard = new VBox(12, recentTitle, recentBox);
        recentCard.getStyleClass().addAll("settings-section", "settings-panel");
        recentCard.setPadding(new Insets(16, 18, 16, 18));
        recentCard.setMinWidth(1);
        root.getChildren().add(recentCard);

        return root;
    }

    private static VBox statTile(String caption, String value) {
        Label v = new Label(value == null || value.isBlank() ? "\u2014" : value);
        v.setStyle("-fx-font-size: 17px; -fx-font-weight: bold; -fx-text-fill: #f4efff;");
        v.setWrapText(true);
        Label c = new Label(caption);
        c.getStyleClass().add("play-card-hint");
        VBox tile = new VBox(3, v, c);
        tile.getStyleClass().addAll("settings-section", "settings-panel");
        tile.setPadding(new Insets(13, 16, 13, 16));
        tile.setMinWidth(1);
        HBox.setHgrow(tile, Priority.ALWAYS);
        return tile;
    }

    /** Same deterministic daily seed as the Instances page challenge. */
    private static long dailySeed(LocalDate date) {
        long x = date.toEpochDay() * 0x9E3779B97F4A7C15L;
        x ^= x >>> 33;
        x *= 0xFF51AFD7ED558CCDL;
        x ^= x >>> 33;
        return x;
    }

    private static String displayName(LauncherInstance inst) {
        return inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name;
    }

    private static String formatPlaytime(long seconds) {
        if (seconds <= 0) return "0m";
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours >= 24) {
            long days = hours / 24;
            long remHours = hours % 24;
            return remHours > 0 ? days + "d " + remHours + "h" : days + "d";
        }
        if (hours > 0) return minutes > 0 ? hours + "h " + minutes + "m" : hours + "h";
        return minutes + "m";
    }
}
