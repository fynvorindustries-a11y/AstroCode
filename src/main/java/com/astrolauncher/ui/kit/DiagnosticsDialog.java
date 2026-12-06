package com.astrolauncher.ui.kit;

import com.astrolauncher.diagnostics.AstroHealth;
import com.astrolauncher.diagnostics.CrashAnalyzer;
import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.ui.DialogStyler;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Shows a crash analysis or an Astro Health report, with Copy and Save so it can be shared. */
public final class DiagnosticsDialog {

    private DiagnosticsDialog() {}

    private static final String TAG = "DiagnosticsDialog";
    private static final String OK = "#46c46e", WARN = "#e0b341", BAD = "#e5534b", INFO = "#8f8aff";

    // ── crash ───────────────────────────────────────────────────────────────────

    public static void showCrash(CrashAnalyzer.Report report, Path crashReportFile) {
        VBox body = new VBox(12);
        String intro = report.findings().stream().anyMatch(f -> !f.id().equals("unknown"))
                ? "Minecraft stopped unexpectedly. Here is what the logs suggest. These are likely or possible causes, not certainties."
                : "Minecraft stopped unexpectedly, and the logs did not match any known problem.";
        body.getChildren().add(wrapped(intro, "-fx-text-fill: -av-text-dim;"));
        if (report.crashDescription() != null && !report.crashDescription().isBlank()) {
            body.getChildren().add(wrapped("Minecraft says: " + report.crashDescription(), "-fx-text-fill: -av-text-dim; -fx-font-style: italic;"));
        }
        for (CrashAnalyzer.Finding f : report.findings()) {
            boolean likely = f.confidence() == CrashAnalyzer.Confidence.LIKELY;
            VBox card = card(likely ? BAD : WARN, likely ? "LIKELY" : "POSSIBLE", f.title());
            card.getChildren().add(wrapped(f.explanation(), ""));
            if (!f.suspectedMods().isEmpty()) {
                card.getChildren().add(wrapped("Mods involved: " + String.join(", ", f.suspectedMods()), "-fx-font-weight: bold;"));
            }
            for (String a : f.actions()) card.getChildren().add(wrapped("\u2022 " + a, ""));
            for (String e : f.evidence()) card.getChildren().add(wrapped(e, "-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-text-fill: -av-text-dim;"));
            body.getChildren().add(card);
        }
        show("Why did Minecraft stop?", body, report.toText(), crashReportFile);
    }

    // ── health ──────────────────────────────────────────────────────────────────

    public static void showHealth(List<AstroHealth.Check> checks) {
        VBox body = new VBox(12);
        AstroHealth.Status overall = AstroHealth.overall(checks);
        body.getChildren().add(wrapped(switch (overall) {
            case OK -> "Everything looks healthy.";
            case WARN -> "Nothing is broken, but a few things are worth a look.";
            case FAIL -> "Something needs fixing before the game will run reliably.";
        }, "-fx-font-weight: bold;"));
        for (AstroHealth.Check c : checks) {
            String color = switch (c.status()) { case OK -> OK; case WARN -> WARN; case FAIL -> BAD; };
            VBox card = card(color, c.status().name(), c.title());
            card.getChildren().add(wrapped(c.detail(), ""));
            if (c.recommendation() != null && !c.recommendation().isBlank()) {
                card.getChildren().add(wrapped("What to do: " + c.recommendation(), "-fx-text-fill: -av-text-dim;"));
            }
            body.getChildren().add(card);
        }
        show("Astro Health", body, AstroHealth.toText(checks), null);
    }

    // ── plumbing ────────────────────────────────────────────────────────────────

    private static void show(String title, VBox body, String reportText, Path crashFile) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(null);

        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setPrefSize(660, 460);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        body.setPadding(new Insets(4, 8, 4, 4));
        dialog.getDialogPane().setContent(sp);

        ButtonType copy = new ButtonType("Copy report", ButtonBar.ButtonData.LEFT);
        ButtonType save = new ButtonType("Save report\u2026", ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(copy, save);
        ButtonType open = null;
        if (crashFile != null) {
            open = new ButtonType("Open crash report folder", ButtonBar.ButtonData.LEFT);
            dialog.getDialogPane().getButtonTypes().add(open);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(dialog);

        // These buttons must not close the dialog.
        keepOpen(dialog, copy, e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(reportText);
            Clipboard.getSystemClipboard().setContent(cc);
            ((javafx.scene.control.Button) dialog.getDialogPane().lookupButton(copy)).setText("Copied \u2713");
        });
        keepOpen(dialog, save, e -> saveToFile(dialog.getDialogPane().getScene().getWindow(), reportText));
        if (open != null) keepOpen(dialog, open, e -> openFolder(crashFile.getParent()));

        dialog.showAndWait();
    }

    private static void keepOpen(Dialog<?> d, ButtonType type, javafx.event.EventHandler<ActionEvent> handler) {
        Node b = d.getDialogPane().lookupButton(type);
        if (b != null) b.addEventFilter(ActionEvent.ACTION, e -> { e.consume(); handler.handle(e); });
    }

    private static void saveToFile(Window owner, String text) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Save report");
        fc.setInitialFileName("astro-report.txt");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Text file", "*.txt"));
        File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), text, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            AppLogger.get().warn(TAG, "Could not save report: " + ex.getMessage());
        }
    }

    private static void openFolder(Path dir) {
        if (dir == null) return;
        Thread t = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(dir.toFile());
            } catch (IOException | RuntimeException ex) {
                AppLogger.get().warn(TAG, "Could not open folder: " + ex.getMessage());
            }
        }, "open-folder");
        t.setDaemon(true);
        t.start();
    }

    private static VBox card(String color, String badge, String title) {
        Label b = new Label(badge);
        b.setStyle("-fx-background-color: " + color + "; -fx-text-fill: #101018; -fx-font-weight: bold; -fx-font-size: 10px;"
                + "-fx-padding: 2 8 2 8; -fx-background-radius: 99;");
        Label t = new Label(title);
        t.setWrapText(true);
        t.setStyle("-fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: -av-text;");
        HBox head = new HBox(10, b, t);
        head.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(t, Priority.ALWAYS);
        VBox card = new VBox(6, head);
        card.setPadding(new Insets(12, 14, 12, 14));
        card.setStyle("-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 10;"
                + "-fx-border-color: " + color + "; -fx-border-width: 0 0 0 3; -fx-border-radius: 10;");
        return card;
    }

    private static Label wrapped(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setStyle("-fx-text-fill: -av-text; " + style);
        return l;
    }
}
