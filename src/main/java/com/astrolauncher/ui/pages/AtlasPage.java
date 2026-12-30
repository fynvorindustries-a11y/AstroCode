package com.astrolauncher.ui.pages;

import com.astrolauncher.atlas.WorldAtlas;
import com.astrolauncher.model.LauncherInstance;
import com.astrolauncher.repository.InstanceRepository;
import com.astrolauncher.ui.AppContext;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * World Atlas: a top-down surface map of any instance world, rendered directly from the
 * save's region files (see {@link WorldAtlas}). Pick an instance + world + dimension,
 * hit Render, then pan/zoom around it — spawn and known player positions are marked.
 */
public class AtlasPage {

    private static final String TAG = "AtlasPage";

    private final AppContext appContext;
    private final InstanceRepository repository = new InstanceRepository();
    private final List<LauncherInstance> instances = new ArrayList<>();

    private ComboBox<String> instanceBox;
    private ComboBox<String> worldBox;
    private ComboBox<String> dimensionBox;
    private TextField centerXField;
    private TextField centerZField;
    private ComboBox<String> sizeBox;
    private Slider zoomSlider;
    private Button renderBtn;
    private Button exportBtn;
    private Label statusLabel;
    private Label coordsLabel;

    private final List<Path> worldPaths = new ArrayList<>();
    private final List<String> dimensionKeys = new ArrayList<>();
    private WorldAtlas.WorldInfo currentWorldInfo;
    private WorldAtlas.RenderResult lastResult;
    private WritableImage currentImage;

    private final Pane mapPane = new Pane();
    private final ImageView imageView = new ImageView();
    private final List<Region> markerNodes = new ArrayList<>();

    private record MapMarker(double x, double z, String label, String style) { }

    public AtlasPage(AppContext appContext) {
        this.appContext = appContext;
        instances.addAll(repository.load());
    }

    public VBox build() {
        VBox root = new VBox(16);
        root.getStyleClass().add("page");
        root.setPadding(new Insets(28));

        Label title = new Label("World Atlas");
        title.getStyleClass().add("section-header");
        Label sub = new Label("A bird's-eye map of any world, rendered from the save files themselves. "
                + "Spawn and player positions are marked.");
        sub.getStyleClass().add("play-card-hint");
        sub.setWrapText(true);
        VBox titles = new VBox(4, title, sub);

        instanceBox = new ComboBox<>();
        worldBox = new ComboBox<>();
        dimensionBox = new ComboBox<>();
        centerXField = new TextField("0");
        centerZField = new TextField("0");
        centerXField.setPrefWidth(110);
        centerZField.setPrefWidth(110);
        sizeBox = new ComboBox<>();
        sizeBox.getItems().addAll("128 blocks", "256 blocks", "512 blocks");
        sizeBox.setValue("256 blocks");
        zoomSlider = new Slider(1, 4, 2.5);
        zoomSlider.setShowTickMarks(false);
        zoomSlider.setPrefWidth(140);

        renderBtn = new Button("Render map");
        renderBtn.getStyleClass().add("button");
        renderBtn.setOnAction(e -> renderWorld());
        exportBtn = new Button("Export PNG");
        exportBtn.getStyleClass().add("secondary-button");
        exportBtn.setDisable(true);
        exportBtn.setOnAction(e -> exportPng());

        HBox row1 = new HBox(12,
                labeled("Instance", instanceBox),
                labeled("World", worldBox),
                labeled("Dimension", dimensionBox));
        row1.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(row1.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(row1.getChildren().get(1), Priority.ALWAYS);

        HBox row2 = new HBox(12,
                labeled("Center X", centerXField),
                labeled("Center Z", centerZField),
                labeled("Area", sizeBox),
                labeled("Zoom", zoomSlider),
                spacer(), renderBtn, exportBtn);
        row2.setAlignment(Pos.CENTER_LEFT);

        VBox controls = new VBox(12, row1, row2);
        controls.getStyleClass().addAll("settings-section", "settings-panel");
        controls.setPadding(new Insets(16, 18, 16, 18));
        controls.setMinWidth(1);

        statusLabel = new Label();
        statusLabel.getStyleClass().add("play-card-hint");
        statusLabel.setWrapText(true);
        coordsLabel = new Label();
        coordsLabel.setStyle("-fx-text-fill: #6f6699; -fx-font-size: 11.5px;");

        imageView.setPreserveRatio(true);
        imageView.setOnMouseClicked(e -> {
            if (lastResult == null || imageView.getImage() == null) return;
            double fitW = imageView.getFitWidth();
            double fitH = imageView.getFitHeight();
            if (fitW <= 0 || fitH <= 0) return;
            int bx = lastResult.minBlockX() + (int) (e.getX() / fitW * lastResult.width());
            int bz = lastResult.minBlockZ() + (int) (e.getY() / fitH * lastResult.height());
            centerXField.setText(String.valueOf(bx));
            centerZField.setText(String.valueOf(bz));
            coordsLabel.setText("Clicked: " + bx + ", " + bz + " \u2014 press Render map to re-center there.");
        });
        mapPane.getChildren().add(imageView);
        mapPane.setMinSize(400, 320);
        mapPane.setPrefSize(400, 320);
        mapPane.setStyle("-fx-background-color: #141126; -fx-background-radius: 12;");

        ScrollPane scroll = new ScrollPane(mapPane);
        scroll.setFitToWidth(false);
        scroll.setFitToHeight(false);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        scroll.setMinHeight(320);

        root.getChildren().addAll(titles, controls, statusLabel, coordsLabel, scroll);

        instanceBox.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> onInstanceChanged());
        worldBox.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> onWorldChanged());
        dimensionBox.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> onDimensionChanged());
        zoomSlider.valueProperty().addListener((o, a, b) -> {
            if (lastResult != null) {
                layoutMap();
                positionMarkers();
            }
        });

        populateInstances();
        return root;
    }

    // ------------------------------------------------------------------ selection

    private void populateInstances() {
        if (instances.isEmpty()) {
            instanceBox.setDisable(true);
            worldBox.setDisable(true);
            dimensionBox.setDisable(true);
            renderBtn.setDisable(true);
            setStatus("No instances yet \u2014 create one in the Instances page, play a world, then come back to see it from above.");
            return;
        }
        for (LauncherInstance inst : instances) {
            String version = inst.versionId == null || inst.versionId.isBlank() ? "no version" : inst.versionId;
            instanceBox.getItems().add((inst.name == null || inst.name.isBlank() ? "(unnamed instance)" : inst.name)
                    + "  (" + version + ")");
        }
        instanceBox.getSelectionModel().select(0);
        onInstanceChanged();
    }

    private LauncherInstance currentInstance() {
        int idx = instanceBox.getSelectionModel().getSelectedIndex();
        return idx >= 0 && idx < instances.size() ? instances.get(idx) : null;
    }

    private void onInstanceChanged() {
        worldPaths.clear();
        worldBox.getItems().clear();
        currentWorldInfo = null;
        clearMap();
        LauncherInstance inst = currentInstance();
        if (inst == null || inst.gameDirectory == null) {
            setStatus("Pick an instance to see its worlds.");
            return;
        }
        Path savesDir = Path.of(inst.gameDirectory).resolve("saves");
        if (Files.isDirectory(savesDir)) {
            try (var stream = Files.list(savesDir)) {
                stream.filter(Files::isDirectory)
                        .filter(dir -> Files.isDirectory(dir.resolve("region"))
                                || Files.isRegularFile(dir.resolve("level.dat")))
                        .sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
                        .forEach(dir -> {
                            worldPaths.add(dir);
                            worldBox.getItems().add(dir.getFileName().toString());
                        });
            } catch (IOException ignored) {
                // status below covers it
            }
        }
        if (worldPaths.isEmpty()) {
            setStatus("No saved worlds in this instance yet \u2014 play once and your worlds will appear here.");
            worldBox.setDisable(true);
            dimensionBox.setDisable(true);
            renderBtn.setDisable(true);
            return;
        }
        worldBox.setDisable(false);
        renderBtn.setDisable(false);
        worldBox.getSelectionModel().select(0);
        onWorldChanged();
    }

    private Path currentWorldDir() {
        int idx = worldBox.getSelectionModel().getSelectedIndex();
        return idx >= 0 && idx < worldPaths.size() ? worldPaths.get(idx) : null;
    }

    private void onWorldChanged() {
        Path worldDir = currentWorldDir();
        dimensionKeys.clear();
        dimensionBox.getItems().clear();
        currentWorldInfo = null;
        clearMap();
        if (worldDir == null) {
            return;
        }
        dimensionKeys.add("");
        dimensionBox.getItems().add("Overworld");
        if (Files.isDirectory(worldDir.resolve("DIM-1"))) {
            dimensionKeys.add("DIM-1");
            dimensionBox.getItems().add("The Nether");
        }
        if (Files.isDirectory(worldDir.resolve("DIM1"))) {
            dimensionKeys.add("DIM1");
            dimensionBox.getItems().add("The End");
        }
        dimensionBox.setDisable(false);
        dimensionBox.getSelectionModel().select(0);

        // level.dat is small; reading it on the FX thread is fine and keeps spawn handy.
        currentWorldInfo = WorldAtlas.loadWorldInfo(worldDir);
        centerXField.setText(String.valueOf(currentWorldInfo.spawnX()));
        centerZField.setText(String.valueOf(currentWorldInfo.spawnZ()));
        int playerCount = currentWorldInfo.players().size();
        setStatus("World \u201c" + currentWorldInfo.name() + "\u201d \u00b7 spawn at "
                + currentWorldInfo.spawnX() + ", " + currentWorldInfo.spawnZ()
                + " \u00b7 " + playerCount + (playerCount == 1 ? " player" : " players")
                + " known. Press Render map.");
        coordsLabel.setText("");
        onDimensionChanged();
    }

    private String currentDimensionKey() {
        int idx = dimensionBox.getSelectionModel().getSelectedIndex();
        return idx >= 0 && idx < dimensionKeys.size() ? dimensionKeys.get(idx) : "";
    }

    private void onDimensionChanged() {
        // Markers/spawn are recomputed at render time; just drop the stale picture.
        if (lastResult != null) {
            clearMap();
            setStatus("Dimension changed \u2014 press Render map.");
        }
    }

    // ------------------------------------------------------------------ rendering

    private void renderWorld() {
        LauncherInstance inst = currentInstance();
        Path worldDir = currentWorldDir();
        if (inst == null || worldDir == null) {
            setStatus("Pick an instance and a world first.");
            return;
        }
        int centerX;
        int centerZ;
        try {
            centerX = Integer.parseInt(centerXField.getText().trim());
            centerZ = Integer.parseInt(centerZField.getText().trim());
        } catch (NumberFormatException e) {
            setStatus("Center X/Z must be whole numbers (block coordinates).");
            return;
        }
        String sizeText = sizeBox.getValue() == null ? "256 blocks" : sizeBox.getValue();
        int sizeBlocks = sizeText.startsWith("128") ? 128 : sizeText.startsWith("512") ? 512 : 256;
        String dimKey = currentDimensionKey();
        Path dimensionDir = dimKey.isBlank() ? worldDir : worldDir.resolve(dimKey);
        if (!Files.isDirectory(dimensionDir.resolve("region"))) {
            setStatus("No generated terrain in this dimension yet \u2014 explore a little in game, then render.");
            return;
        }

        renderBtn.setDisable(true);
        long started = System.currentTimeMillis();
        setStatus("Rendering\u2026");
        appContext.launchService.getBackgroundExecutor().execute(() -> {
            try {
                AtomicReference<String> lastProgress = new AtomicReference<>("");
                WorldAtlas.RenderResult result = WorldAtlas.render(dimensionDir, centerX, centerZ, sizeBlocks,
                        (done, total) -> {
                            String msg = "Rendering chunks " + done + "/" + total + "\u2026";
                            if (!msg.equals(lastProgress.get())) {
                                lastProgress.set(msg);
                                Platform.runLater(() -> setStatus(msg));
                            }
                        });
                Platform.runLater(() -> {
                    lastResult = result;
                    currentImage = toImage(result);
                    imageView.setImage(currentImage);
                    layoutMap();
                    positionMarkers();
                    exportBtn.setDisable(false);
                    renderBtn.setDisable(false);
                    long secs = (System.currentTimeMillis() - started) / 1000;
                    setStatus("Rendered " + result.chunksRendered() + " chunks (" + result.chunksMissing()
                            + " not generated) in " + secs + "s. Drag the scroll bars to pan, "
                            + "slider to zoom, click the map to move the center.");
                    coordsLabel.setText("Showing blocks X " + result.minBlockX() + " to "
                            + (result.minBlockX() + result.width() - 1) + ", Z " + result.minBlockZ()
                            + " to " + (result.minBlockZ() + result.height() - 1));
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    renderBtn.setDisable(false);
                    setStatus("Render failed: " + e.getMessage());
                });
            }
        });
    }

    private static WritableImage toImage(WorldAtlas.RenderResult result) {
        WritableImage image = new WritableImage(result.width(), result.height());
        PixelWriter writer = image.getPixelWriter();
        int[] pixels = result.pixels();
        for (int y = 0; y < result.height(); y++) {
            int row = y * result.width();
            for (int x = 0; x < result.width(); x++) {
                writer.setArgb(x, y, pixels[row + x]);
            }
        }
        return image;
    }

    private double currentScale() {
        return zoomSlider.getValue();
    }

    private void layoutMap() {
        if (lastResult == null) return;
        double display = lastResult.width() * currentScale();
        imageView.setFitWidth(display);
        imageView.setFitHeight(display);
        mapPane.setMinSize(display, display);
        mapPane.setPrefSize(display, display);
    }

    private void positionMarkers() {
        for (Region node : markerNodes) {
            mapPane.getChildren().remove(node);
        }
        markerNodes.clear();
        if (lastResult == null || currentWorldInfo == null) return;
        String dimKey = currentDimensionKey();
        double scale = currentScale();
        for (MapMarker marker : buildMarkers(dimKey)) {
            double blockX = marker.x() - lastResult.minBlockX();
            double blockZ = marker.z() - lastResult.minBlockZ();
            if (blockX < 0 || blockZ < 0 || blockX >= lastResult.width() || blockZ >= lastResult.height()) {
                continue;
            }
            double displayX = blockX * scale;
            double displayY = blockZ * scale;
            Region dot = new Region();
            dot.setPrefSize(13, 13);
            dot.setMinSize(13, 13);
            dot.setStyle(marker.style());
            dot.setLayoutX(displayX - 6);
            dot.setLayoutY(displayY - 6);
            Label text = new Label(marker.label());
            text.setStyle("-fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold;");
            text.setLayoutX(displayX + 10);
            text.setLayoutY(displayY - 7);
            mapPane.getChildren().addAll(dot, text);
            markerNodes.add(dot);
            markerNodes.add(text);
        }
    }

    private List<MapMarker> buildMarkers(String dimensionKey) {
        List<MapMarker> out = new ArrayList<>();
        if (currentWorldInfo == null) return out;
        String spawnStyle = "-fx-background-color: #57d9a3; -fx-border-color: white; -fx-border-width: 2;"
                + " -fx-background-radius: 12; -fx-border-radius: 12;";
        String playerStyle = "-fx-background-color: #b44dff; -fx-border-color: white; -fx-border-width: 2;"
                + " -fx-background-radius: 12; -fx-border-radius: 12;";
        if (dimensionKey.isBlank()) {
            out.add(new MapMarker(currentWorldInfo.spawnX(), currentWorldInfo.spawnZ(), "Spawn", spawnStyle));
        }
        for (WorldAtlas.PlayerMarker player : currentWorldInfo.players()) {
            String dim = player.dimension() == null ? "" : player.dimension().toLowerCase(Locale.ROOT);
            boolean matches;
            if (dim.contains("nether")) {
                matches = dimensionKey.equals("DIM-1");
            } else if (dim.contains("end")) {
                matches = dimensionKey.equals("DIM1");
            } else {
                matches = dimensionKey.isBlank();
            }
            if (!matches) continue;
            String label = player.name();
            if (label.length() == 36 && label.chars().filter(ch -> ch == '-').count() == 4) {
                label = "Player";
            }
            out.add(new MapMarker(player.x(), player.z(), label, playerStyle));
        }
        return out;
    }

    private void clearMap() {
        lastResult = null;
        currentImage = null;
        imageView.setImage(null);
        imageView.setFitWidth(0);
        imageView.setFitHeight(0);
        for (Region node : markerNodes) {
            mapPane.getChildren().remove(node);
        }
        markerNodes.clear();
        exportBtn.setDisable(true);
    }

    // ------------------------------------------------------------------ export

    private void exportPng() {
        if (currentImage == null) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export map PNG");
        chooser.setInitialFileName("world-atlas.png");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
        File picked = chooser.showSaveDialog(mapPane.getScene() == null ? null : mapPane.getScene().getWindow());
        if (picked == null) return;
        try {
            int w = (int) currentImage.getWidth();
            int h = (int) currentImage.getHeight();
            BufferedImage buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader reader = currentImage.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    buffered.setRGB(x, y, reader.getArgb(x, y));
                }
            }
            if (!ImageIO.write(buffered, "png", picked)) {
                setStatus("Could not write that PNG.");
                return;
            }
            setStatus("Map exported to " + picked.getName() + ".");
        } catch (IOException e) {
            setStatus("Export failed: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ small helpers

    private static VBox labeled(String text, javafx.scene.Node node) {
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: #b3a6e0; -fx-font-size: 12px; -fx-font-weight: bold;");
        VBox box = new VBox(5, label, node);
        box.setMinWidth(1);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static Region spacer() {
        Region region = new Region();
        region.setMinWidth(1);
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    private void setStatus(String text) {
        statusLabel.setText(text == null ? "" : text);
    }
}
