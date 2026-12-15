package com.astrolauncher.ui.pages;

import com.astrolauncher.diagnostics.DiagnosticsSupport;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.kit.AvButton;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Exports resource packs and {@code options.txt} into a single portable bundle, and imports one back. This
 * is deliberately manual (export on one install, carry the file over, import on another) rather than
 * automatic: there's no server for this launcher to sync through yet, so "automatic, cross-device sync"
 * would be a promise this can't keep. See Astro Cloud for what that would need.
 */
final class LabsSync {

    private static final String TAG = "LabsSync";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String MANIFEST_NAME = "astro-sync.json";

    private static final class Manifest {
        String exportedAt;
        boolean hasOptions;
        int resourcePackFiles;
    }

    private final AppContext ctx;
    private final Label status = new Label();

    LabsSync(AppContext ctx) {
        this.ctx = ctx;
    }

    Node build() {
        Label kicker = new Label("ASTRO SYNC");
        kicker.getStyleClass().add("labs-kicker");
        Label blurb = new Label("Pack your resource packs and video/key settings into one file you can carry "
                + "to another install, or load one back in. Worlds, mods and full configs aren't included \u2014 "
                + "use Backups for worlds.");
        blurb.setWrapText(true);
        blurb.getStyleClass().add("labs-sub");
        status.getStyleClass().add("labs-sub");

        AvButton export = new AvButton("Export sync bundle\u2026", AvButton.Kind.PRIMARY);
        export.setOnAction(e -> export(export));
        AvButton importBtn = new AvButton("Import sync bundle\u2026", AvButton.Kind.GHOST);
        importBtn.setOnAction(e -> doImport(importBtn));

        javafx.scene.layout.HBox actions = new javafx.scene.layout.HBox(10, export, importBtn);

        VBox box = new VBox(14, kicker, blurb, actions, status);
        box.setPadding(new Insets(4));
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        sp.getStyleClass().addAll("page-scroll", "av-page-scroll");
        sp.setStyle("-fx-background-color: transparent;");
        return sp;
    }

    private Window owner(Node n) {
        return n.getScene() == null ? null : n.getScene().getWindow();
    }

    private void export(Node anchor) {
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        if (mc == null) { status.setText("Choose your Minecraft folder in Settings first."); return; }

        FileChooser fc = new FileChooser();
        fc.setTitle("Export Astro Sync bundle");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Astro Sync bundle", "*.astrosync.zip"));
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(java.time.LocalDateTime.now());
        fc.setInitialFileName("astro-sync-" + stamp + ".astrosync.zip");
        Path dest = toPath(fc.showSaveDialog(owner(anchor)));
        if (dest == null) return;

        status.setText("Exporting\u2026");
        CompletableFuture.supplyAsync(() -> doExport(mc, dest)).whenComplete((ok, err) ->
                Platform.runLater(() -> status.setText(err != null || !ok
                        ? "Export failed. See the log for details."
                        : "Saved " + dest.getFileName())));
    }

    private boolean doExport(Path mc, Path dest) {
        Path resourcepacks = mc.resolve("resourcepacks");
        Path options = mc.resolve("options.txt");
        Manifest m = new Manifest();
        m.exportedAt = Instant.now().toString();
        m.hasOptions = Files.isRegularFile(options);

        Path partial = dest.resolveSibling(dest.getFileName() + ".partial");
        try {
            Files.createDirectories(dest.getParent());
            try (OutputStream os = Files.newOutputStream(partial); ZipOutputStream zip = new ZipOutputStream(os)) {
                zip.setLevel(6);
                int packFiles = 0;
                if (Files.isDirectory(resourcepacks)) {
                    try (Stream<Path> walk = Files.walk(resourcepacks)) {
                        for (Path p : walk.filter(Files::isRegularFile).toList()) {
                            String entry = "resourcepacks/" + resourcepacks.relativize(p).toString().replace('\\', '/');
                            zip.putNextEntry(new ZipEntry(entry));
                            Files.copy(p, zip);
                            zip.closeEntry();
                            packFiles++;
                        }
                    }
                }
                m.resourcePackFiles = packFiles;
                if (m.hasOptions) {
                    zip.putNextEntry(new ZipEntry("options.txt"));
                    Files.copy(options, zip);
                    zip.closeEntry();
                }
                zip.putNextEntry(new ZipEntry(MANIFEST_NAME));
                zip.write(GSON.toJson(m).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            Files.move(partial, dest, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Export failed: " + e.getMessage());
            try { Files.deleteIfExists(partial); } catch (IOException ignored) { }
            return false;
        }
    }

    private void doImport(Node anchor) {
        Path mc = DiagnosticsSupport.minecraftDir(ctx.settings);
        if (mc == null) { status.setText("Choose your Minecraft folder in Settings first."); return; }

        FileChooser fc = new FileChooser();
        fc.setTitle("Import Astro Sync bundle");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Astro Sync bundle", "*.zip", "*.astrosync.zip"));
        Path file = toPath(fc.showOpenDialog(owner(anchor)));
        if (file == null) return;

        Manifest m;
        List<String> packEntries = new ArrayList<>();
        boolean hasOptions;
        try (ZipFile zf = new ZipFile(file.toFile())) {
            ZipEntry me = zf.getEntry(MANIFEST_NAME);
            m = me == null ? null : GSON.fromJson(new String(zf.getInputStream(me).readAllBytes(), StandardCharsets.UTF_8), Manifest.class);
            var entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.getName().startsWith("resourcepacks/") && !e.isDirectory()) packEntries.add(e.getName());
            }
            hasOptions = zf.getEntry("options.txt") != null;
        } catch (IOException e) {
            status.setText("Could not read that file: " + e.getMessage());
            return;
        }
        if (m == null) {
            status.setText("That file doesn't look like an Astro Sync bundle.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "This bundle has " + packEntries.size() + " resource pack file" + (packEntries.size() == 1 ? "" : "s")
                        + (hasOptions ? " and video/key settings (options.txt)" : "")
                        + ".\n\nResource pack files will be added, overwriting any with the same name. "
                        + (hasOptions ? "You'll be asked separately before your options.txt is replaced." : ""),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(null);
        confirm.setTitle("Import sync bundle");
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;

        if (hasOptions) {
            Alert optConfirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Replace your current options.txt with the one in this bundle?",
                    ButtonType.YES, ButtonType.NO);
            optConfirm.setHeaderText(null);
            optConfirm.setTitle("Replace video/key settings?");
            hasOptions = optConfirm.showAndWait().filter(b -> b == ButtonType.YES).isPresent();
        }
        boolean applyOptions = hasOptions;

        status.setText("Importing\u2026");
        CompletableFuture.supplyAsync(() -> doImport(mc, file, applyOptions))
                .whenComplete((ok, err) -> Platform.runLater(() -> status.setText(err != null || !ok
                        ? "Import failed. See the log for details."
                        : "Imported " + file.getFileName())));
    }

    private boolean doImport(Path mc, Path bundle, boolean applyOptions) {
        Path resourcepacks = mc.resolve("resourcepacks").toAbsolutePath().normalize();
        try (ZipFile zf = new ZipFile(bundle.toFile())) {
            var entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) continue;
                if (e.getName().equals("options.txt")) {
                    if (!applyOptions) continue;
                    try (InputStream in = zf.getInputStream(e)) {
                        Files.copy(in, mc.resolve("options.txt"), StandardCopyOption.REPLACE_EXISTING);
                    }
                } else if (e.getName().startsWith("resourcepacks/")) {
                    Path rel = Path.of(e.getName().substring("resourcepacks/".length()));
                    Path out = resourcepacks.resolve(rel).normalize();
                    if (!out.startsWith(resourcepacks)) continue;   // zip-slip guard: skip anything that escapes the folder
                    Files.createDirectories(out.getParent());
                    try (InputStream in = zf.getInputStream(e)) {
                        Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            return true;
        } catch (IOException e) {
            AppLogger.get().warn(TAG, "Import failed: " + e.getMessage());
            return false;
        }
    }

    private static Path toPath(java.io.File f) {
        return f == null ? null : f.toPath();
    }
}
