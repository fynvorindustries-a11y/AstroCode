package com.astrolauncher.ui.pages;

import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.ui.kit.AvButton;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Every Minecraft version installed in this launcher's game directory, with its mod loader and the Java
 * version it needs. This launcher uses one shared game directory rather than isolated per-instance folders
 * (unlike MultiMC/Prism-style launchers), so "library" here means installed versions, and the mods count
 * shown is the one shared {@code mods} folder, not a per-version count \u2014 that distinction is called out
 * in the UI rather than implied away.
 */
final class LabsLibrary {

    private final AppContext ctx;
    private final Consumer<NavPage> navigate;
    private final VBox list = new VBox(10);
    private final Label status = new Label();

    LabsLibrary(AppContext ctx, Consumer<NavPage> navigate) {
        this.ctx = ctx;
        this.navigate = navigate;
    }

    Node build() {
        Label kicker = new Label("ASTRO LIBRARY");
        kicker.getStyleClass().add("labs-kicker");
        status.getStyleClass().add("labs-sub");

        Label modsNote = new Label();
        modsNote.getStyleClass().add("labs-sub");
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        List<String> mods = DiagnosticsSupport.modFiles(mc);
        modsNote.setText(mods.isEmpty() ? "No mods installed (shared mods folder)."
                : mods.size() + " mod" + (mods.size() == 1 ? "" : "s") + " installed, shared across every version below.");

        VBox box = new VBox(14, kicker, status, modsNote, list);
        refresh();

        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private record Installed(String id, java.time.Instant installedAt) {}

    private void refresh() {
        list.getChildren().clear();
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        if (mc == null) {
            status.setText("Choose your Minecraft folder in Settings first.");
            return;
        }
        Path versions = mc.resolve("versions");
        List<Installed> found = new java.util.ArrayList<>();
        for (String id : DiagnosticsSupport.installedVersionIds(mc)) {
            Path json = versions.resolve(id).resolve(id + ".json");
            java.time.Instant at;
            try { at = Files.getLastModifiedTime(json).toInstant(); } catch (IOException e) { at = java.time.Instant.EPOCH; }
            found.add(new Installed(id, at));
        }
        found.sort(Comparator.comparing(Installed::installedAt).reversed());
        status.setText(found.isEmpty() ? "No installed versions found in " + versions
                : found.size() + " installed version" + (found.size() == 1 ? "" : "s"));
        for (Installed i : found) list.getChildren().add(row(mc, i));
    }

    private Node row(Path mc, Installed i) {
        String loader = DiagnosticsSupport.loaderOf(i.id());
        Integer requiredJava = DiagnosticsSupport.requiredJava(mc, i.id());
        boolean isDefault = i.id().equals(ctx.settings.defaultVersionId);

        Label name = new Label(i.id());
        name.getStyleClass().add("labs-row-title");
        Label badge = new Label(loader.toUpperCase(java.util.Locale.ROOT));
        badge.setStyle("-fx-text-fill: #c9b8ff; -fx-font-size: 11px; -fx-font-weight: bold;"
                + "-fx-background-color: rgba(136,100,255,0.18); -fx-background-radius: 99;"
                + "-fx-padding: 3 10 3 10; -fx-border-color: rgba(160,200,255,0.25); -fx-border-radius: 99;");
        Label javaLabel = new Label(requiredJava == null ? "Java version unknown" : "Needs Java " + requiredJava);
        javaLabel.getStyleClass().add("labs-sub");

        VBox textCol = new VBox(4, new HBox(8, name, badge), javaLabel);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        AvButton action = isDefault ? new AvButton("Default \u2713", AvButton.Kind.GHOST)
                : new AvButton("Set as default", AvButton.Kind.GHOST);
        action.setDisable(isDefault);
        action.setOnAction(e -> {
            ctx.settings.defaultVersionId = i.id();
            ctx.settingsRepository.save(ctx.settings);
            refresh();
        });
        AvButton play = new AvButton("Play", AvButton.Kind.PRIMARY);
        play.setOnAction(e -> {
            ctx.settings.defaultVersionId = i.id();
            ctx.settingsRepository.save(ctx.settings);
            if (navigate != null) navigate.accept(NavPage.PLAY);
        });

        HBox row = new HBox(14, textCol, action, play);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(14));
        row.setStyle("-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 14;"
                + "-fx-border-color: rgba(160,200,255,0.12); -fx-border-radius: 14;");
        return row;
    }
}
