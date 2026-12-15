package com.astrolauncher.ui.pages;

import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.kit.AvButton;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * A gallery over Minecraft's own {@code screenshots} folder: discover, search, favorite, open in the
 * system file manager. Nothing here is copied or moved — screenshots stay exactly where Minecraft put them.
 */
final class LabsScreenshots {

    private static final String TAG = "LabsScreenshots";

    private final AppContext ctx;
    private final FlowPane grid = new FlowPane(14, 14);
    private final Label status = new Label();
    private final TextField search = new TextField();
    private boolean favoritesOnly = false;
    private List<Path> all = List.of();

    LabsScreenshots(AppContext ctx) {
        this.ctx = ctx;
    }

    Node build() {
        Label kicker = new Label("ASTRO SCREENSHOTS");
        kicker.getStyleClass().add("labs-kicker");
        status.getStyleClass().add("labs-sub");

        search.setPromptText("Search by file name\u2026");
        search.textProperty().addListener((o, a, b) -> render());
        HBox.setHgrow(search, Priority.ALWAYS);

        AvButton favToggle = new AvButton("\u2605 Favorites only", AvButton.Kind.GHOST);
        favToggle.setOnAction(e -> {
            favoritesOnly = !favoritesOnly;
            favToggle.setText(favoritesOnly ? "\u2605 Showing favorites" : "\u2605 Favorites only");
            render();
        });
        AvButton refresh = new AvButton("Refresh", AvButton.Kind.GHOST);
        refresh.setOnAction(e -> scan());
        AvButton openFolder = new AvButton("Open folder", AvButton.Kind.GHOST);
        openFolder.setOnAction(e -> openInFileManager(screenshotsDir()));

        HBox toolbar = new HBox(10, search, favToggle, refresh, openFolder);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(14, kicker, status, toolbar, grid);
        scan();

        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private Path screenshotsDir() {
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        return mc == null ? null : mc.resolve("screenshots");
    }

    private void scan() {
        Path dir = screenshotsDir();
        if (dir == null || !Files.isDirectory(dir)) {
            all = List.of();
            render();
            return;
        }
        try (Stream<Path> s = Files.list(dir)) {
            all = s.filter(LabsScreenshots::isImage)
                    .sorted(Comparator.comparingLong(LabsScreenshots::modified).reversed())
                    .toList();
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Could not list screenshots: " + e.getMessage());
            all = List.of();
        }
        render();
    }

    private static boolean isImage(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(p) && (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"));
    }

    private static long modified(Path p) {
        try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0; }
    }

    private void render() {
        grid.getChildren().clear();
        Path dir = screenshotsDir();
        if (dir == null) {
            status.setText("Choose your Minecraft folder in Settings first.");
            return;
        }
        if (all.isEmpty()) {
            status.setText("No screenshots found in " + dir + ". Press F2 in-game to take one.");
            return;
        }
        String q = search.getText() == null ? "" : search.getText().toLowerCase(Locale.ROOT).strip();
        List<Path> shown = all.stream()
                .filter(p -> q.isBlank() || p.getFileName().toString().toLowerCase(Locale.ROOT).contains(q))
                .filter(p -> !favoritesOnly || isFavorite(p))
                .toList();
        status.setText(shown.size() + (shown.size() == 1 ? " screenshot" : " screenshots")
                + (shown.size() == all.size() ? "" : " of " + all.size()));
        for (Path p : shown) grid.getChildren().add(tile(p));
    }

    private boolean isFavorite(Path p) {
        return ctx.settings.favoriteScreenshots.contains(p.toAbsolutePath().toString());
    }

    private Node tile(Path p) {
        ImageView iv = new ImageView();
        try {
            // Background-loaded, downscaled thumbnail: a folder of thousands of screenshots must not
            // decode them all full-size on the FX thread.
            iv.setImage(new Image(p.toUri().toString(), 220, 0, true, true, true));
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not load " + p.getFileName() + ": " + e.getMessage());
        }
        iv.setFitWidth(220);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);
        StackPane imgWrap = new StackPane(iv);
        imgWrap.setMinSize(220, 124);
        imgWrap.setStyle("-fx-background-radius: 10; -fx-background-color: rgba(0,0,0,0.25);");
        imgWrap.setOnMouseClicked(e -> openInFileManager(p));
        imgWrap.setStyle(imgWrap.getStyle() + " -fx-cursor: hand;");

        Label name = new Label(p.getFileName().toString());
        name.getStyleClass().add("labs-sub");
        name.setMaxWidth(220);
        name.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);

        AvButton star = new AvButton(isFavorite(p) ? "\u2605" : "\u2606", AvButton.Kind.GHOST);
        star.setOnAction(e -> toggleFavorite(p));
        HBox actions = new HBox(8, name, star);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);

        VBox card = new VBox(8, imgWrap, actions);
        card.setPadding(new Insets(10));
        card.setMaxWidth(240);
        card.setStyle("-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 14;"
                + "-fx-border-color: rgba(160,200,255,0.12); -fx-border-radius: 14;");
        return card;
    }

    private void toggleFavorite(Path p) {
        String key = p.toAbsolutePath().toString();
        if (!ctx.settings.favoriteScreenshots.remove(key)) ctx.settings.favoriteScreenshots.add(key);
        ctx.settingsRepository.save(ctx.settings);
        render();
    }

    private void openInFileManager(Path p) {
        if (p == null) return;
        try {
            Path target = Files.isDirectory(p) ? p : p.getParent();
            if (target != null && Files.exists(target) && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(target.toFile());
            }
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not open " + p + ": " + e.getMessage());
        }
    }
}
