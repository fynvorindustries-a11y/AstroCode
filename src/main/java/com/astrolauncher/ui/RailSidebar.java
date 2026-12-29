package com.astrolauncher.ui;

import com.astrolauncher.update.AppVersion;
import com.astrolauncher.util.AppAssets;
import com.astrolauncher.util.IconRegistry;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The launcher's only navigation: every page is one labelled click away, always in the same place.
 *
 * <p>Two widths. {@link #WIDE_W} shows icon + label; {@link #COMPACT_W} shows icons with tooltips, and is
 * used when the window is narrow or the player turned labels off in Settings (see {@link MainWindow}).
 * {@code :compact} is set on the node so the stylesheet can follow.
 */
public final class RailSidebar extends VBox {

    public static final double WIDE_W = 216;
    public static final double COMPACT_W = 72;

    // 34px rows (min 30) so the expanded sidebar fits a 720px window with the admin row visible;
    // at 40px the Preferences group, collapse button and account footer fell off the bottom.
    private static final double ITEM_H = 34;
    private static final PseudoClass KBD = PseudoClass.getPseudoClass("kbd");
    private static final PseudoClass COMPACT = PseudoClass.getPseudoClass("compact");

    private final ToggleGroup group = new ToggleGroup();
    private final Map<NavPage, ToggleButton> buttons = new EnumMap<>(NavPage.class);
    private final List<ToggleButton> order = new ArrayList<>();
    private final Label wordmark = new Label("Astro");
    private final Label versionLabel = new Label("v" + AppVersion.CURRENT);
    private final Button collapseBtn = new Button();
    private final javafx.scene.shape.SVGPath collapseChevron = IconRegistry.chevronLeft();
    private final List<Label> captions = new ArrayList<>();
    private final HBox brand;
    private boolean compact;
    private boolean clearing;   // true while select() deliberately deselects everything
    private Runnable logoHandler;

    /**
     * @param footer the account area pinned to the bottom (built by MainWindow, which owns its state)
     * @param onToggleCompact collapse/expand the sidebar (MainWindow flips the pinned setting)
     */
    private VBox adminSection;

    public RailSidebar(Consumer<NavPage> onNavigate, Runnable onEscape, Node footer, Runnable onToggleCompact) {
        getStyleClass().add("av-rail");
        setMaxHeight(Double.MAX_VALUE);

        wordmark.getStyleClass().add("av-rail-brand");
        versionLabel.getStyleClass().add("av-rail-version");
        VBox brandText = new VBox(1, wordmark, versionLabel);
        brandText.setAlignment(Pos.CENTER_LEFT);
        brand = new HBox(10, AppAssets.buildLogoMark("brand-mark", "A", 38), brandText);
        brand.getStyleClass().add("av-rail-brand-row");
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.setOnMouseClicked(e -> {
            if (logoHandler != null) logoHandler.run();
        });

        collapseBtn.getStyleClass().add("av-rail-collapse");
        collapseBtn.setGraphic(collapseChevron);
        collapseBtn.setMaxWidth(Double.MAX_VALUE);
        collapseBtn.setOnAction(e -> { if (onToggleCompact != null) onToggleCompact.run(); });

        Region spring = new Region();
        VBox.setVgrow(spring, Priority.ALWAYS);
        List<NavPage.Group> groups = NavPage.groups();
        List<Node> kids = new ArrayList<>();
        kids.add(brand);
        for (int i = 0; i < groups.size() - 1; i++) kids.add(section(groups.get(i), onNavigate));
        // Admin row: built like any group but only shown to allowlisted admin accounts
        // (MainWindow flips it via setAdminVisible as the signed-in identity changes).
        adminSection = section(new NavPage.Group("Admin", List.of(NavPage.ADMIN)), onNavigate);
        adminSection.setVisible(false);
        adminSection.setManaged(false);
        kids.add(adminSection);
        kids.add(spring);
        kids.add(section(groups.get(groups.size() - 1), onNavigate));
        kids.add(collapseBtn);
        kids.add(footer);
        getChildren().addAll(kids);

        // A selected ToggleButton can be toggled off by clicking it again; navigation never wants that.
        group.selectedToggleProperty().addListener((o, was, now) -> {
            if (now == null && was != null && !clearing) was.setSelected(true);
        });

        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                if (onEscape != null) onEscape.run();
                e.consume();
            }
        });
        // On short windows the group captions hide (like compact mode) so every row stays on screen.
        heightProperty().addListener((o, was, now) -> {
            boolean show = !compact && now.doubleValue() >= 660;
            for (Label c : captions) { c.setVisible(show); c.setManaged(show); }
        });
        applyWidth();
    }

    /** Hidden hook: called on every click of the logo. */
    public void setOnLogoClick(Runnable r) {
        this.logoHandler = r;
    }

    private VBox section(NavPage.Group group, Consumer<NavPage> onNavigate) {
        Label caption = new Label(group.title().toUpperCase(Locale.ROOT));
        caption.getStyleClass().add("av-rail-caption");
        captions.add(caption);
        VBox box = new VBox();
        box.getStyleClass().add("av-rail-section");
        box.getChildren().add(caption);
        for (NavPage p : group.pages()) box.getChildren().add(createItem(p, onNavigate));
        return box;
    }

    private ToggleButton createItem(NavPage page, Consumer<NavPage> onNavigate) {
        ToggleButton b = new ToggleButton(page.label());
        b.getStyleClass().add("av-rail-item");
        b.setToggleGroup(group);
        b.setMnemonicParsing(false);
        b.setMinHeight(ITEM_H - 4); // compress a little on short windows instead of overflowing
        b.setPrefHeight(ITEM_H);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAccessibleText(page.label());   // the label is hidden in compact mode

        // Fixed-size cell: the glyphs have different bounds, and labels must still line up.
        StackPane icon = new StackPane(IconRegistry.icon(page));
        icon.setMinSize(24, 24);
        icon.setPrefSize(24, 24);
        icon.setMaxSize(24, 24);
        b.setGraphic(icon);
        icon.setMouseTransparent(true);
        // The icon lifts and grows a touch while the item is hovered.
        b.setOnMouseEntered(e -> {
            Motion.animate(icon.translateYProperty(), -2.0, Motion.HOVER);
            Motion.animate(icon.scaleXProperty(), 1.14, Motion.HOVER);
            Motion.animate(icon.scaleYProperty(), 1.14, Motion.HOVER);
        });
        b.setOnMouseExited(e -> {
            Motion.animate(icon.translateYProperty(), 0.0, Motion.HOVER);
            Motion.animate(icon.scaleXProperty(), 1.0, Motion.HOVER);
            Motion.animate(icon.scaleYProperty(), 1.0, Motion.HOVER);
        });

        b.setOnAction(e -> onNavigate.accept(page));
        b.addEventFilter(KeyEvent.KEY_PRESSED, e -> onKey(e, b));
        buttons.put(page, b);
        order.add(b);
        return b;
    }

    /** Marks {@code page} as current. Pages without a row (Accounts) leave nothing selected. */
    public void select(NavPage page) {
        ToggleButton b = buttons.get(page);
        if (b != null) {
            b.setSelected(true);
            return;
        }
        clearing = true;
        try { group.selectToggle(null); } finally { clearing = false; }
    }

    /** Shows or hides the Admin row (only allowlisted admin accounts get it; see MainWindow). */
    public void setAdminVisible(boolean visible) {
        if (adminSection == null) return;
        adminSection.setVisible(visible);
        adminSection.setManaged(visible);
    }

    public boolean isCompact() {
        return compact;
    }

    public void setCompact(boolean value) {
        if (compact == value) return;
        compact = value;
        applyWidth();
    }

    private void applyWidth() {
        double w = compact ? COMPACT_W : WIDE_W;
        setMinWidth(w);
        setPrefWidth(w);
        setMaxWidth(w);
        pseudoClassStateChanged(COMPACT, compact);
        wordmark.setVisible(!compact);
        wordmark.setManaged(!compact);
        versionLabel.setVisible(!compact);
        versionLabel.setManaged(!compact);
        boolean showCaptions = !compact && (getHeight() == 0 || getHeight() >= 660);
        for (Label c : captions) { c.setVisible(showCaptions); c.setManaged(showCaptions); }
        collapseBtn.setText(compact ? "" : "Collapse sidebar");
        collapseBtn.setAccessibleText(compact ? "Expand sidebar" : "Collapse sidebar");
        collapseBtn.setTooltip(compact ? new Tooltip("Expand sidebar") : null);
        collapseChevron.setRotate(compact ? 180 : 0);
        brand.setAlignment(compact ? Pos.CENTER : Pos.CENTER_LEFT);
        for (Map.Entry<NavPage, ToggleButton> e : buttons.entrySet()) {
            ToggleButton b = e.getValue();
            b.setContentDisplay(compact ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT);
            b.setAlignment(compact ? Pos.CENTER : Pos.CENTER_LEFT);
            b.setTooltip(compact ? new Tooltip(e.getKey().label()) : null);
        }
    }

    /** Keyboard entry point (Ctrl+B): focuses the current item. */
    public void focusNav() {
        if (getScene() != null && getScene().getRoot() != null) {
            getScene().getRoot().pseudoClassStateChanged(KBD, true); // draw focus styling
        }
        ToggleButton target = group.getSelectedToggle() instanceof ToggleButton t ? t : order.get(0);
        target.requestFocus();
    }

    private void onKey(KeyEvent e, ToggleButton b) {
        switch (e.getCode()) {
            case DOWN -> { focusRelative(b, 1); e.consume(); }
            case UP -> { focusRelative(b, -1); e.consume(); }
            case HOME -> { order.get(0).requestFocus(); e.consume(); }
            case END -> { order.get(order.size() - 1).requestFocus(); e.consume(); }
            case ENTER -> { b.fire(); e.consume(); } // Space already fires a ToggleButton
            default -> { }
        }
    }

    private void focusRelative(ToggleButton from, int delta) {
        int n = order.size();
        order.get(((order.indexOf(from) + delta) % n + n) % n).requestFocus();
    }
}
