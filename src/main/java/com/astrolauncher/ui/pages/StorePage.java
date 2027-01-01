package com.astrolauncher.ui.pages;

import com.astrolauncher.logging.AppLogger;
import com.astrolauncher.store.AstroId;
import com.astrolauncher.store.StoreApi;
import com.astrolauncher.store.StoreApi.CapeItem;
import com.astrolauncher.store.StoreApi.Wardrobe;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.Motion;
import com.astrolauncher.ui.NavPage;
import com.astrolauncher.util.IconRegistry;
import com.astrolauncher.ui.DialogStyler;
import com.astrolauncher.ui.kit.AvButton;
import com.astrolauncher.ui.kit.CapePreview;
import com.astrolauncher.ui.kit.Card;
import com.astrolauncher.ui.kit.EmptyState;
import com.astrolauncher.ui.kit.ErrorState;
import com.astrolauncher.ui.kit.Skeleton;
import com.astrolauncher.ui.kit.StepProgress;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.awt.Desktop;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Cape store. The gallery comes first: a large featured preview with the action for the selected cape
 * (Equip / Remove / Buy / Get free / Sign in), then a grid of cape tiles whose state reads at a glance
 * (EQUIPPED, OWNED, or the price). A side column holds the compact Astro ID panel (full profile
 * management lives on the Accounts page), the gift-code box and the in-game cape mod switch.
 *
 * <p>Presentation only: the catalog/wardrobe calls, buy (checkout in the browser + polling), equip,
 * redeem and the cape-mod setting are the same code as before. The page is cached by MainWindow, so it
 * reloads the catalog and wardrobe when shown again (the player may have signed in on Accounts).
 */
public class StorePage {

    private static final String TAG = "StorePage";
    private static final double TILE_W = 186;
    // The backgrounds list is long, so it sits in its own scroll area about two rows tall (the page itself
    // stays short) and is filtered by category chips above it.
    private static final double THEME_ART_H = 132;
    private static final double VIEW_H = 480; // about two rows of tiles, with the third peeking to show it scrolls

    private final AppContext appContext;
    private final Consumer<NavPage> navigate;
    private final AstroId astro = AstroId.get();
    private final StoreApi api = astro.api();

    // ── state ──
    private List<CapeItem> catalog = new ArrayList<>();
    private Wardrobe wardrobe = new Wardrobe();
    private boolean loading = true;
    private Throwable loadError;
    private String featuredId;
    private boolean stale;
    // Astro Labs card backgrounds — sold through this same store (kind "theme", ids like "bg_forest-spirit")
    // but not wearable, so they get their own small section here instead of the cape gallery/stage above.
    // Ownership lives in the same wardrobe.owned list the capes use; selecting one still happens on Labs.
    private List<CapeItem> themeCatalog = new ArrayList<>();
    private boolean themesLoading = true;
    private Throwable themesError;
    // Set right before a checkout opens, so the poll's "purchase complete" message is worded correctly
    // for whichever kind of item (cape or background) the person just bought.
    private boolean pendingPurchaseIsTheme;
    // The checkout poll is a timer, not an animation: it must keep running in Low-End Mode, so it is
    // deliberately NOT routed through Motion. It only runs while the page is on screen.
    private Timeline poll;
    private int pollTicks;

    // ── layout pieces ──
    private final Label statusLabel = new Label();
    private final VBox galleryBody = new VBox();
    private final FlowPane grid = new FlowPane();
    private final VBox themeBody = new VBox();
    private final FlowPane themeGrid = new FlowPane();
    private final FlowPane themeChips = new FlowPane(6, 6);
    private final ScrollPane themeScroll = CategoryUi.shortScroll(themeGrid, VIEW_H);
    private Object themeFilter; // null = All, else a ThemeArt.Category
    private final FlowPane capeChips = new FlowPane(6, 6);
    private final ScrollPane capeScroll = CategoryUi.shortScroll(grid, VIEW_H);
    private Object capeFilter;  // null = All, LIMITED, else a ThemeArt.CapeCategory
    private static final String LIMITED = "limited";
    private static final String FREE = "free";
    private final VBox categoriesBody = new VBox(10);
    private Node freeBanner;
    private boolean built;
    private String storeQuery = ""; // lower-cased top-bar store search ("" = off)

    // featured stage
    private StackPane stagePane;
    private CapePreview featuredPreview;
    private VBox featuredDetails;
    private VBox featuredSkeleton;
    private Label stateChip;
    private Label featuredName;
    private Label featuredDesc;
    private FlowPane featuredChips;
    private AvButton primaryBtn;
    private AvButton ghostBtn;
    private StepProgress waitProgress;

    // side column
    private Label idName;
    private Label idSub;
    private Label idChip;
    private AvButton idButton;
    private TextField codeField;
    private AvButton redeemBtn;
    private ToggleButton capesSwitch;

    public StorePage(AppContext appContext, Consumer<NavPage> navigate) {
        this.appContext = appContext;
        this.navigate = navigate;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Build
    // ─────────────────────────────────────────────────────────────────────────

    public VBox build() {
        // Direct children are the page's sections so PageTransition can stagger them in.
        VBox root = new VBox();
        root.getStyleClass().addAll("av-page-body", "gap-16");

        if (api.isDemo()) {
            Label demo = new Label("DEMO MODE \u2014 no store server is configured. Purchases are local and reset on "
                    + "restart. Set ASTRO_STORE_API to your server URL.");
            demo.getStyleClass().add("store-notice-text");
            demo.setWrapText(true);
            HBox notice = new HBox(demo);
            notice.getStyleClass().add("store-notice");
            root.getChildren().add(notice);
        }

        statusLabel.getStyleClass().add("store-status");
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        setStatus("");
        root.getChildren().add(statusLabel);

        // \u2500\u2500 featured stage (left, grows) + categories (right) \u2500\u2500
        Node stage = buildStage();
        HBox.setHgrow(stage, Priority.ALWAYS);
        HBox topRow = new HBox(16, stage, buildCategories());
        topRow.setAlignment(Pos.TOP_LEFT);

        // \u2500\u2500 cape gallery (full width) \u2500\u2500
        grid.getStyleClass().add("gap-12");
        galleryBody.getStyleClass().add("gap-12");
        Label galleryTitle = new Label("Capes");
        galleryTitle.getStyleClass().addAll("av-section-title", "store-section-title");
        Label capeViewAll = viewAllLabel(() -> { capeFilter = null; renderGallery(); });
        HBox capeHead = new HBox(12, sectionIcon(IconRegistry.capeGlyph()), galleryTitle, capeChips, capeViewAll);
        capeHead.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(capeChips, Priority.ALWAYS);

        // \u2500\u2500 backgrounds (full width) \u2500\u2500
        themeGrid.getStyleClass().add("gap-12");
        themeBody.getStyleClass().add("gap-12");
        themeChips.getStyleClass().add("store-cat-row");
        capeChips.getStyleClass().add("store-cat-row");
        Label themeTitle = new Label("Backgrounds");
        themeTitle.getStyleClass().addAll("av-section-title", "store-section-title");
        Label themeHint = new Label("Astro Labs card backgrounds. Buy here; pick which one is active on the Labs page.");
        themeHint.getStyleClass().add("store-side-sub");
        themeHint.setWrapText(true);
        Label themeViewAll = viewAllLabel(() -> { themeFilter = null; renderThemes(); });
        HBox themeHead = new HBox(12, sectionIcon(IconRegistry.imageGlyph()), themeTitle, themeChips, themeViewAll);
        themeHead.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(themeChips, Priority.ALWAYS);

        Node freeBanner = buildFreeBanner();
        Node sideCards = buildSideCards();

        root.getChildren().addAll(topRow, capeHead, galleryBody, themeHead, themeHint, themeBody,
                freeBanner, sideCards);
        built = true;

        // Cached page: stop the poll when leaving; reload (catalog, wardrobe, sign-in state) on return.
        root.sceneProperty().addListener((o, was, now) -> {
            if (now == null) {
                stale = true;
                stopPolling();
            } else if (stale) {
                stale = false;
                capesSwitch.setSelected(appContext.settings.astroCapesEnabled);
                load();
            }
        });

        renderAll();
        load();
        return root;
    }

    // ── featured stage ──────────────────────────────────────────────────────

    private StackPane buildStage() {
        StackPane stage = new StackPane();
        stagePane = stage;
        stage.getStyleClass().add("store-stage");

        Region art = new Region();
        art.getStyleClass().add("store-stage-art");
        Region scrim = new Region();
        scrim.getStyleClass().add("store-stage-scrim");

        // Opaque preview card (bright top bar, chamfered V bottom) — same language as the Play stage.
        featuredPreview = new CapePreview(220, 300);
        VBox previewCard = new VBox(featuredPreview);
        previewCard.getStyleClass().add("store-feature-card");
        previewCard.setAlignment(Pos.TOP_CENTER);
        previewCard.setMinWidth(Region.USE_PREF_SIZE);
        previewCard.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        Polygon cut = new Polygon();
        InvalidationListener recut = o -> {
            double w = previewCard.getWidth(), h = previewCard.getHeight(), c = Math.min(26, h / 6);
            if (w <= 0 || h <= 0) return;
            cut.getPoints().setAll(0.0, 0.0, w, 0.0, w, h - c, w / 2, h, 0.0, h - c);
        };
        previewCard.widthProperty().addListener(recut);
        previewCard.heightProperty().addListener(recut);
        previewCard.setClip(cut);

        stateChip = new Label();
        stateChip.getStyleClass().add("av-chip");
        featuredName = new Label();
        featuredName.getStyleClass().add("store-feature-name");
        featuredName.setTextOverrun(OverrunStyle.ELLIPSIS);
        featuredName.setMaxWidth(Double.MAX_VALUE);
        featuredChips = new FlowPane();
        featuredChips.getStyleClass().add("gap-8");
        featuredDesc = new Label();
        featuredDesc.getStyleClass().add("store-feature-desc");
        featuredDesc.setWrapText(true);
        featuredDesc.setMaxWidth(460);

        primaryBtn = new AvButton("Equip", AvButton.Kind.PRIMARY);
        ghostBtn = new AvButton("Remove cape", AvButton.Kind.GHOST);
        HBox actions = new HBox(10, primaryBtn, ghostBtn);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(actions, new Insets(8, 0, 0, 0));

        waitProgress = new StepProgress();
        waitProgress.setStep("Waiting for your purchase to finish in the browser");
        waitProgress.setMaxWidth(420);
        setShown(waitProgress, false);

        SVGPath featuredStar = IconRegistry.star();
        featuredStar.getStyleClass().add("store-featured-star");
        Label featuredLabel = new Label("Featured");
        featuredLabel.getStyleClass().add("store-featured-label");
        HBox featuredHead = new HBox(8, iconNode(featuredStar, 16), featuredLabel, spring(), stateChip);
        featuredHead.setAlignment(Pos.CENTER_LEFT);

        featuredDetails = new VBox(8, featuredHead, featuredName, featuredChips, featuredDesc, actions, waitProgress);
        featuredDetails.setAlignment(Pos.CENTER_LEFT);

        featuredSkeleton = new VBox(12, Skeleton.line(90), Skeleton.block(260, 34), Skeleton.lines(3), Skeleton.block(160, 44));
        featuredSkeleton.setAlignment(Pos.CENTER_LEFT);
        featuredSkeleton.setMaxWidth(460);
        StackPane detailsSlot = new StackPane(featuredDetails, featuredSkeleton);
        detailsSlot.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(detailsSlot, Priority.ALWAYS);

        HBox row = new HBox(32, detailsSlot, previewCard);
        row.getStyleClass().add("store-stage-content");
        row.setAlignment(Pos.CENTER_LEFT);

        stage.getChildren().addAll(art, scrim, row);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(stage.widthProperty());
        clip.heightProperty().bind(stage.heightProperty());
        stage.setClip(clip);
        return stage;
    }

    // ── side column ─────────────────────────────────────────────────────────

    private HBox buildSideCards() {
        // Astro ID (compact: full profile management lives on Accounts)
        Label idTitle = new Label("Astro ID");
        idTitle.getStyleClass().add("av-section-title");
        idName = new Label();
        idName.getStyleClass().add("store-side-big");
        idName.setTextOverrun(OverrunStyle.ELLIPSIS);
        idChip = new Label();
        idChip.getStyleClass().add("av-chip");
        idSub = new Label();
        idSub.getStyleClass().add("store-side-sub");
        idSub.setWrapText(true);
        idSub.setPrefWidth(216); // wrap at card width (1px here wrapped one letter per line;
        // the unwrapped text width would instead inflate the card past its siblings
        idButton = new AvButton("Manage in Accounts", AvButton.Kind.GHOST);
        idButton.setMaxWidth(Double.MAX_VALUE);
        idButton.setOnAction(e -> navigate.accept(NavPage.ACCOUNTS));
        VBox idBox = sideCard(idTitle, new HBox(8, idName, idChip), idSub, idButton);

        // Redeem a code
        Label codeTitle = new Label("Gift or promo code");
        codeTitle.getStyleClass().add("av-section-title");
        codeField = new TextField();
        codeField.getStyleClass().add("store-field");
        codeField.setPromptText("Enter code");
        codeField.setAccessibleText("Gift or promo code");
        redeemBtn = new AvButton("Redeem code", AvButton.Kind.GHOST);
        redeemBtn.setMaxWidth(Double.MAX_VALUE);
        redeemBtn.setOnAction(e -> redeem(codeField));
        codeField.setOnAction(e -> redeemBtn.fire());
        VBox codeBox = sideCard(codeTitle, codeField, redeemBtn);

        // In-game rendering
        Label modTitle = new Label("In-game capes");
        modTitle.getStyleClass().add("av-section-title");
        capesSwitch = new ToggleButton();
        capesSwitch.getStyleClass().add("store-switch");
        capesSwitch.setAccessibleText("Add the Astro cape mod when launching a Fabric profile");
        capesSwitch.setSelected(appContext.settings.astroCapesEnabled);
        capesSwitch.textProperty().bind(javafx.beans.binding.Bindings.when(capesSwitch.selectedProperty()).then("On").otherwise("Off"));
        capesSwitch.setOnAction(e -> {
            appContext.settings.astroCapesEnabled = capesSwitch.isSelected();
            appContext.settingsRepository.save(appContext.settings);
            setStatus(capesSwitch.isSelected()
                    ? "On — the mod is placed in your Fabric mods folder before the next launch."
                    : "Off — the mod will be removed from your Fabric mods folder on the next launch.");
        });
        Label modLabel = new Label("Add the Astro cape mod when launching a Fabric profile");
        modLabel.getStyleClass().add("store-side-label");
        modLabel.setWrapText(true);
        HBox.setHgrow(modLabel, Priority.ALWAYS);
        HBox modRow = new HBox(12, modLabel, capesSwitch);
        modRow.setAlignment(Pos.CENTER_LEFT);
        Label ingame = new Label("Microsoft accounts don’t allow custom capes in vanilla, so Astro’s small "
                + "cape mod renders your cape client-side for Fabric profiles. Players on Astro see it; "
                + "others see your normal Mojang cape.");
        ingame.getStyleClass().add("store-side-sub");
        ingame.setWrapText(true);
        VBox modBox = sideCard(modTitle, modRow, ingame);

        HBox row = new HBox(16, idBox, codeBox, modBox);
        row.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(idBox, Priority.ALWAYS);
        HBox.setHgrow(codeBox, Priority.ALWAYS);
        HBox.setHgrow(modBox, Priority.ALWAYS);
        // The capes card's long wrapping label reports its full unwrapped text width as its
        // preferred width, so in a shrinking row it hogged almost all the space and crushed
        // the Astro ID / redeem cards to slivers. Keep those two at their natural width and
        // let the capes card be the one that wraps and shrinks instead.
        idBox.setMinWidth(Region.USE_PREF_SIZE);
        codeBox.setMinWidth(Region.USE_PREF_SIZE);
        modBox.setMinWidth(1);
        modBox.setPrefWidth(360);
        return row;
    }

    private static VBox sideCard(Node... children) {
        VBox box = new VBox(10, children);
        box.getStyleClass().add("store-side");
        return box;
    }

    // \u2500\u2500 categories panel, free banner, store search \u2500\u2500

    /** Right-hand panel in the top row: real catalog groups as tiles (reference layout). */
    private VBox buildCategories() {
        Label head = new Label("Categories");
        head.getStyleClass().add("store-cat-head");

        AvButton refresh = new AvButton("", AvButton.Kind.GHOST);
        refresh.getStyleClass().add("store-icon-btn");
        refresh.setGraphic(iconNode(IconRegistry.refresh(), 15));
        refresh.setAccessibleText("Refresh the store");
        refresh.setTooltip(new Tooltip("Refresh"));
        refresh.setOnAction(e -> load());

        Label viewAll = viewAllLabel(() -> {
            capeFilter = null;
            themeFilter = null;
            renderGallery();
            renderThemes();
        });
        HBox headRow = new HBox(8, iconNode(IconRegistry.cube(), 18), head, spring(), refresh, viewAll);
        headRow.setAlignment(Pos.CENTER_LEFT);

        VBox panel = new VBox(14, headRow, categoriesBody);
        panel.getStyleClass().add("store-side");
        panel.setMinWidth(280);
        panel.setPrefWidth(280);
        panel.setMaxWidth(280);
        return panel;
    }

    /** Rebuilds the category tiles from what the catalogs actually contain (empty groups are hidden). */
    private void renderCategories() {
        long limited = catalog.stream().filter(c -> c.limited).count();
        long free = catalog.stream().filter(c -> c.priceCents <= 0).count()
                + themeCatalog.stream().filter(c -> c.priceCents <= 0).count();

        GridPane tiles = new GridPane();
        tiles.setHgap(10);
        tiles.setVgap(10);
        tiles.setMaxWidth(Double.MAX_VALUE);
        for (int c = 0; c < 2; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(50);
            tiles.getColumnConstraints().add(cc);
        }
        int i = 0;
        i = addCategoryTile(tiles, i, IconRegistry.capeGlyph(), "Capes", false,
                () -> { capeFilter = null; renderGallery(); });
        i = addCategoryTile(tiles, i, IconRegistry.imageGlyph(), "Backgrounds", false,
                () -> { themeFilter = null; renderThemes(); });
        if (limited > 0) {
            i = addCategoryTile(tiles, i, IconRegistry.crown(), "Limited", true,
                    () -> { capeFilter = LIMITED; renderGallery(); });
        }
        if (free > 0) {
            i = addCategoryTile(tiles, i, IconRegistry.gift(), "Free", false,
                    () -> { capeFilter = FREE; themeFilter = FREE; renderGallery(); renderThemes(); });
        }
        categoriesBody.getChildren().setAll(tiles);
    }

    private int addCategoryTile(GridPane tiles, int index, SVGPath icon, String label, boolean gold, Runnable go) {
        icon.getStyleClass().add(gold ? "store-cat-icon-gold" : "store-cat-icon");
        Label text = new Label(label);
        text.getStyleClass().add("store-cat-label");
        VBox inner = new VBox(6, iconNode(icon, 26), text);
        inner.setAlignment(Pos.CENTER);
        inner.setPadding(new Insets(14, 6, 12, 6));
        Card tile = new Card(inner).interactive();
        tile.getStyleClass().add("store-cat-tile");
        tile.setCursor(javafx.scene.Cursor.HAND);
        tile.setFocusTraversable(true);
        tile.setAccessibleText(label);
        tile.setOnMouseClicked(e -> go.run());
        tile.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) go.run();
        });
        GridPane.setHgrow(tile, Priority.ALWAYS);
        tiles.add(tile, index % 2, index / 2);
        return index + 1;
    }

    /** "Free cosmetics" banner, shown only while the catalogs actually contain an unowned free item. */
    private Node buildFreeBanner() {
        SVGPath gift = IconRegistry.gift();
        gift.getStyleClass().add("store-cat-icon");
        Label title = new Label("Free cosmetics");
        title.getStyleClass().add("store-free-title");
        Label sub = new Label("Claim free items just for being part of Astro.");
        sub.getStyleClass().add("store-free-sub");
        VBox text = new VBox(2, title, sub);
        text.setAlignment(Pos.CENTER_LEFT);

        AvButton claim = new AvButton("Claim", AvButton.Kind.GHOST);
        claim.getStyleClass().add("store-claim-btn");
        claim.setAccessibleText("Show free cosmetics");
        claim.setOnAction(e -> {
            capeFilter = FREE;
            themeFilter = FREE;
            renderGallery();
            renderThemes();
        });

        HBox row = new HBox(16, iconNode(gift, 30), text, spring(), claim);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(18, 22, 18, 22));
        Card card = new Card(row);
        card.getStyleClass().add("store-free-banner");
        freeBanner = card;
        setShown(card, false);
        return card;
    }

    private void updateFreeBanner() {
        if (freeBanner == null) return;
        boolean any = catalog.stream().anyMatch(c -> c.priceCents <= 0 && !wardrobe.owned.contains(c.id))
                || themeCatalog.stream().anyMatch(c -> c.priceCents <= 0 && !wardrobe.owned.contains(c.id));
        setShown(freeBanner, any);
    }

    /**
     * Store search from the top bar (it searches the store while this page is open, jumps between
     * pages elsewhere). Live-filters both grids by name/id; "" clears.
     */
    public void setStoreQuery(String query) {
        storeQuery = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        if (!built) return;
        renderGallery();
        renderThemes();
    }

    private boolean matchesQuery(CapeItem item) {
        if (storeQuery.isEmpty()) return true;
        String hay = ((item.name == null ? "" : item.name) + " " + (item.id == null ? "" : item.id))
                .toLowerCase(java.util.Locale.ROOT);
        return hay.contains(storeQuery);
    }

    private static Label viewAllLabel(Runnable go) {
        Label l = new Label("View all  \u2192");
        l.getStyleClass().add("store-view-all");
        l.setCursor(javafx.scene.Cursor.HAND);
        l.setOnMouseClicked(e -> go.run());
        l.setAccessibleText("View all");
        return l;
    }

    private static Node sectionIcon(SVGPath path) {
        path.getStyleClass().add("store-section-icon");
        return iconNode(path, 20);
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

    private static Region spring() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Loading
    // ─────────────────────────────────────────────────────────────────────────

    private void load() {
        boolean signedIn = astro.isSignedIn();
        loading = true;
        loadError = null;
        themesLoading = true;
        themesError = null;
        setStatus("");
        renderAll();

        api.catalog().whenComplete((items, err) -> Platform.runLater(() -> {
            loading = false;
            if (err != null) {
                loadError = err;
                renderAll();
                return;
            }
            catalog = withoutAvero(items);
            if (!signedIn) wardrobe = new Wardrobe();
            renderAll();
            if (signedIn) refreshWardrobe(false);
        }));

        // Whatever is currently on sale as a background — the source of truth is the server's live
        // catalog, not a bundled list, so a new one shows up here as soon as it's added to the database.
        api.themeCatalog().whenComplete((items, err) -> Platform.runLater(() -> {
            themesLoading = false;
            themesError = err;
            if (err == null) themeCatalog = items != null ? items : new ArrayList<>();
            renderThemes();
        }));
    }

    private void refreshWardrobe(boolean quiet) {
        if (!astro.isSignedIn()) { wardrobe = new Wardrobe(); renderAll(); return; }
        api.wardrobe().whenComplete((w, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Couldn’t refresh your capes: " + rootMsg(err)); return; }
            boolean grew = w.owned.size() > wardrobe.owned.size();
            wardrobe = w;
            renderAll();
            if (!quiet) clearStatus();
            if (grew && poll != null) {
                stopPolling();
                setStatus(pendingPurchaseIsTheme
                        ? "Purchase complete — pick it on the Astro Labs page."
                        : "Purchase complete — your new cape is ready to equip.");
            }
        }));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Actions
    // ─────────────────────────────────────────────────────────────────────────

    private void buy(CapeItem cape) {
        pendingPurchaseIsTheme = cape.id != null && cape.id.startsWith("bg_");
        setStatus("Opening checkout for " + cape.name + "…");
        api.checkoutUrl(cape.id).whenComplete((url, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Couldn’t start checkout: " + rootMsg(err)); return; }
            if (url == null) { refreshWardrobe(false); return; } // demo mode
            openInBrowser(url);
            setStatus("Finish the purchase in your browser — this page updates automatically when done.");
            startPolling();
        }));
    }

    private void equip(String capeIdOrNull) {
        setStatus(capeIdOrNull == null ? "Removing cape…" : "Equipping…");
        api.equip(capeIdOrNull).whenComplete((w, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Couldn’t update cape: " + rootMsg(err)); return; }
            wardrobe = w;
            renderAll();
            setStatus(capeIdOrNull == null ? "Cape removed." : "Cape equipped. It appears next time you launch.");
        }));
    }

    private void redeem(TextField codeField) {
        String code = codeField.getText();
        if (code == null || code.isBlank()) return;
        if (!astro.isSignedIn()) { setStatus("Sign in to redeem a code."); return; }
        setStatus("Redeeming…");
        api.redeem(code).whenComplete((w, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Couldn’t redeem: " + rootMsg(err)); return; }
            codeField.clear();
            wardrobe = w;
            renderAll();
            setStatus("Code redeemed — the cape is now on your account.");
        }));
    }

    private void startPolling() {
        stopPolling();
        pollTicks = 0;
        poll = new Timeline(new KeyFrame(Duration.seconds(4), e -> {
            if (++pollTicks > 75) { stopPolling(); return; }
            refreshWardrobe(true);
        }));
        poll.setCycleCount(Animation.INDEFINITE);
        poll.play();
        updateWaiting();
    }

    private void stopPolling() {
        if (poll != null) { poll.stop(); poll = null; }
        updateWaiting();
    }

    /** Shows the indeterminate "waiting for purchase" bar only while the checkout poll is running. */
    private void updateWaiting() {
        if (waitProgress == null) return;
        boolean waiting = poll != null;
        waitProgress.setIndeterminate(waiting);
        setShown(waitProgress, waiting);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Rendering
    // ─────────────────────────────────────────────────────────────────────────

    private void renderAll() {
        renderSide();
        renderGallery();
        renderFeatured();
        renderThemes();
        renderCategories();
        updateFreeBanner();
    }

    private void renderSide() {
        boolean signedIn = astro.isSignedIn();
        if (signedIn) {
            var s = astro.session();
            idName.setText(s != null && s.username != null ? s.username : "Signed in");
            idChip.setText("SIGNED IN");
            idChip.getStyleClass().setAll("av-chip", "store-chip-ok");
            idSub.setText("Your capes follow every Minecraft profile you link.");
            idButton.setText("Manage in Accounts");
        } else {
            idName.setText("Not signed in");
            idChip.setText("");
            idChip.getStyleClass().setAll("av-chip");
            idSub.setText(api.isDemo() ? "No Astro server is configured, so there are no accounts to sign in to."
                    : "Sign in with your Astro ID to buy, redeem and equip capes.");
            idButton.setText("Sign in with Astro ID");
        }
        setShown(idChip, signedIn);
        idButton.setDisable(!signedIn && api.isDemo());
        codeField.setDisable(!signedIn);
        redeemBtn.setDisable(!signedIn);
    }

    private void renderGallery() {
        if (loading) {
            FlowPane sk = new FlowPane();
            sk.getStyleClass().add("gap-12");
            for (int i = 0; i < 6; i++) sk.getChildren().add(Skeleton.block(TILE_W, 204));
            galleryBody.getChildren().setAll(sk);
            return;
        }
        if (loadError != null) {
            galleryBody.getChildren().setAll(ErrorState.of(loadError, "Astro", this::load));
            return;
        }
        if (catalog.isEmpty()) {
            galleryBody.getChildren().setAll(new EmptyState("No capes yet", "New capes will show up here as soon as they’re released."));
            return;
        }
        ensureFeatured();
        buildCapeChips();
        int shownCapes = fillCapeGrid();
        if (shownCapes == 0 && !storeQuery.isEmpty()) {
            galleryBody.getChildren().setAll(new EmptyState("No capes match \u201C" + storeQuery + "\u201D",
                    "Try a different search, or clear the search box in the top bar."));
            return;
        }
        galleryBody.getChildren().setAll(capeScroll);
    }

    /** The old Avero cape is no longer sold here: drop it from whatever the server's catalog still lists. */
    private static List<CapeItem> withoutAvero(List<CapeItem> items) {
        List<CapeItem> out = new ArrayList<>();
        if (items == null) return out;
        for (CapeItem c : items) {
            String id = c.id == null ? "" : c.id.toLowerCase(java.util.Locale.ROOT);
            String nm = c.name == null ? "" : c.name.toLowerCase(java.util.Locale.ROOT);
            if (id.contains("avero") || nm.contains("avero")) continue;
            out.add(c);
        }
        return out;
    }

    /** Category chips for capes (plus Limited, from the server's flag). Only groups that have capes are shown. */
    private void buildCapeChips() {
        java.util.Map<ThemeArt.CapeCategory, Integer> counts = new java.util.EnumMap<>(ThemeArt.CapeCategory.class);
        int limited = 0;
        int freeCapes = 0;
        for (CapeItem c : catalog) {
            counts.merge(ThemeArt.capeCategoryOf(c.id, c.name), 1, Integer::sum);
            if (c.limited) limited++;
            if (c.priceCents <= 0) freeCapes++;
        }
        if (LIMITED.equals(capeFilter) && limited == 0) capeFilter = null;
        if (FREE.equals(capeFilter) && freeCapes == 0) capeFilter = null;
        if (capeFilter instanceof ThemeArt.CapeCategory cc && !counts.containsKey(cc)) capeFilter = null;

        List<CategoryUi.Chip> chips = new ArrayList<>();
        chips.add(new CategoryUi.Chip("All  " + catalog.size(), null));
        if (limited > 0) chips.add(new CategoryUi.Chip("Limited  " + limited, LIMITED));
        if (freeCapes > 0) chips.add(new CategoryUi.Chip("Free  " + freeCapes, FREE));
        for (ThemeArt.CapeCategory c : ThemeArt.CapeCategory.values()) {
            Integer n = counts.get(c);
            if (n != null) chips.add(new CategoryUi.Chip(c.label + "  " + n, c));
        }
        CategoryUi.fill(capeChips, chips, capeFilter, key -> {
            capeFilter = key;
            renderGallery();
        });
    }

    private int fillCapeGrid() {
        grid.getChildren().clear();
        int shown = 0;
        for (CapeItem cape : catalog) {
            boolean show = capeFilter == null
                    || (LIMITED.equals(capeFilter) ? cape.limited
                    : FREE.equals(capeFilter) ? cape.priceCents <= 0
                    : capeFilter == ThemeArt.capeCategoryOf(cape.id, cape.name));
            if (show && matchesQuery(cape)) {
                grid.getChildren().add(capeTile(cape));
                shown++;
            }
        }
        return shown;
    }

    /** Keeps a sensible featured cape: the one selected, else the equipped one, else an owned one, else the first. */
    private void ensureFeatured() {
        if (featuredId != null && find(featuredId) != null) return;
        CapeItem pick = wardrobe.equipped != null ? find(wardrobe.equipped) : null;
        if (pick == null) for (CapeItem c : catalog) if (wardrobe.owned.contains(c.id)) { pick = c; break; }
        if (pick == null && !catalog.isEmpty()) pick = catalog.get(0);
        featuredId = pick == null ? null : pick.id;
    }

    private CapeItem find(String id) {
        for (CapeItem c : catalog) if (c.id != null && c.id.equals(id)) return c;
        return null;
    }

    private void renderFeatured() {
        // When the catalog fails, the gallery below shows the one friendly error with Retry; no second copy here.
        setShown(stagePane, loadError == null);
        boolean showSkeleton = loading;
        setShown(featuredSkeleton, showSkeleton);
        setShown(featuredDetails, !showSkeleton);
        if (loading) { featuredPreview.showLoading(); return; }

        CapeItem cape = loadError != null ? null : find(featuredId);
        if (cape == null) {
            featuredPreview.showEmpty(loadError != null ? "Unavailable" : "No cape");
            stateChip.setText("");
            setShown(stateChip, false);
            featuredName.setText(loadError != null ? "Can’t reach Astro right now" : "Nothing to show yet");
            featuredDesc.setText(loadError != null ? "The cape gallery below has a Retry button."
                    : "When capes are released they will show up here.");
            featuredChips.getChildren().clear();
            setShown(primaryBtn, false);
            setShown(ghostBtn, false);
            return;
        }

        boolean owned = wardrobe.owned.contains(cape.id);
        boolean equipped = cape.id.equals(wardrobe.equipped);
        boolean signedIn = astro.isSignedIn();

        featuredPreview.showCape(cape.id, cape.name, cape.previewUrl);
        stateChip.setText(equipped ? "Equipped" : owned ? "Owned" : "Not owned");
        stateChip.getStyleClass().setAll("av-chip", equipped ? "store-chip-ok" : owned ? "store-chip-ice" : "store-chip-mute");
        setShown(stateChip, true);
        featuredName.setText(cape.name);
        featuredDesc.setText(cape.description != null && !cape.description.isBlank()
                ? cape.description : "Astro cosmetic cape");

        featuredChips.getChildren().clear();
        Label price = new Label(cape.priceLabel().toUpperCase());
        price.getStyleClass().addAll("av-chip", cape.priceCents <= 0 ? "store-chip-ok" : "store-chip-price");
        featuredChips.getChildren().add(price);
        if (cape.limited) {
            Label lim = new Label("LIMITED");
            lim.getStyleClass().addAll("av-chip", "store-chip-warn");
            featuredChips.getChildren().add(lim);
        }

        // One primary action per screen: Equip / Buy / Get free / Sign in. The ghost button is
        // always there: "Remove cape" while equipped, a big Preview otherwise (reference layout).
        setShown(primaryBtn, !equipped);
        setShown(ghostBtn, true);
        if (equipped) {
            ghostBtn.setText("Remove cape");
            ghostBtn.setOnAction(e -> equip(null));
            ghostBtn.setAccessibleText("Remove " + cape.name);
        } else {
            ghostBtn.setText("Preview");
            ghostBtn.setOnAction(e -> openPreview(cape));
            ghostBtn.setAccessibleText("Preview " + cape.name);
            if (owned) {
                primaryBtn.setText("Equip cape");
                primaryBtn.setOnAction(e -> equip(cape.id));
            } else if (!signedIn) {
                primaryBtn.setText("Sign in to buy");
                primaryBtn.setOnAction(e -> navigate.accept(NavPage.ACCOUNTS));
            } else {
                primaryBtn.setText(cape.priceCents <= 0 ? "Get free" : "Buy · " + cape.priceLabel());
                primaryBtn.setOnAction(e -> buy(cape));
            }
        }
        primaryBtn.setAccessibleText(primaryBtn.getText() + " " + cape.name);
        updateWaiting();
    }

    /** Big look at a cape (the stage's Preview button): the same preview tile, larger, in a dialog. */
    private void openPreview(CapeItem cape) {
        CapePreview big = new CapePreview(300, 380);
        big.showCape(cape.id, cape.name, cape.previewUrl);
        Label desc = new Label(cape.description != null && !cape.description.isBlank()
                ? cape.description : "Astro cosmetic cape");
        desc.getStyleClass().add("store-tile-desc");
        desc.setWrapText(true);
        desc.setMaxWidth(340);
        VBox content = new VBox(12, big, desc);
        content.setAlignment(Pos.CENTER);
        HBox wrap = new HBox(content);
        wrap.setAlignment(Pos.CENTER);
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(cape.name);
        dialog.getDialogPane().setContent(wrap);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        DialogStyler.style(dialog);
        dialog.showAndWait();
    }

    /** Gallery tile in the reference-store layout: landscape art with a corner ribbon, the name,
     *  then the price (or Owned/Equipped) with a round violet action button. Clicking the tile
     *  features the cape in the stage above, where its description lives. */
    private Card capeTile(CapeItem cape) {
        boolean owned = wardrobe.owned.contains(cape.id);
        boolean equipped = cape.id.equals(wardrobe.equipped);
        String stateText = equipped ? "equipped" : owned ? "owned"
                : cape.priceCents <= 0 ? "free" : cape.priceLabel();

        CapePreview preview = new CapePreview(TILE_W - 2, 132);
        preview.showCape(cape.id, cape.name, cape.previewUrl);
        StackPane art = new StackPane(preview);
        Label ribbon = ribbonFor(cape, owned, equipped);
        if (ribbon != null) {
            StackPane.setAlignment(ribbon, Pos.TOP_RIGHT);
            StackPane.setMargin(ribbon, new Insets(0, 10, 0, 0));
            art.getChildren().add(ribbon);
        }

        Label name = new Label(cape.name);
        name.getStyleClass().add("store-tile-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);

        Button buyBtn = tileButton(owned, equipped);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, priceLeft(cape, owned, equipped), spacer, buyBtn);
        footer.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(footer, new Insets(3, 0, 0, 0));

        VBox body = new VBox(6, name, footer);
        body.getStyleClass().add("store-tile-body");
        VBox inner = new VBox(art, body);

        Card card = new Card(inner).interactive();
        card.getStyleClass().add("store-tile");
        card.setActive(cape.id.equals(featuredId));
        card.setMinWidth(TILE_W);
        card.setPrefWidth(TILE_W);
        card.setMaxWidth(TILE_W);
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setFocusTraversable(true);
        card.setAccessibleText(cape.name + ", " + stateText);

        Runnable pick = () -> {
            if (cape.id.equals(featuredId)) return;
            featuredId = cape.id;
            for (Node n : grid.getChildren()) if (n instanceof Card c) c.setActive(c == card);
            renderFeatured();
            featuredDetails.setOpacity(0);
            Motion.animate(featuredDetails.opacityProperty(), 1.0, Motion.PANEL);
        };
        buyBtn.setOnAction(e -> {
            if (equipped) pick.run();
            else if (owned) equip(cape.id);
            else if (!astro.isSignedIn()) navigate.accept(NavPage.ACCOUNTS);
            else buy(cape);
        });
        buyBtn.setAccessibleText(equipped ? "View " + cape.name
                : owned ? "Equip " + cape.name
                : cape.priceCents <= 0 ? "Get " + cape.name + " free"
                : "Buy " + cape.name + " for " + cape.priceLabel());
        card.setOnMouseClicked(e -> pick.run());
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) pick.run();
        });
        return card;
    }

    /** Corner ribbon: pink for limited, teal for free-and-not-owned; null when neither applies. */
    private static Label ribbonFor(CapeItem item, boolean owned, boolean equipped) {
        if (equipped) return null;
        if (item.limited) {
            Label r = new Label("LIMITED");
            r.getStyleClass().addAll("store-ribbon", "store-ribbon-hot");
            return r;
        }
        if (!owned && item.priceCents <= 0) {
            Label r = new Label("FREE");
            r.getStyleClass().addAll("store-ribbon", "store-ribbon-free");
            return r;
        }
        return null;
    }

    /** Left side of a tile footer: big price + gold coin, or the Owned/Equipped word in colour. */
    private static HBox priceLeft(CapeItem item, boolean owned, boolean equipped) {
        Label text;
        if (equipped) {
            text = new Label("Equipped");
            text.getStyleClass().addAll("store-tile-price", "store-tile-eq");
            return new HBox(text);
        }
        if (owned) {
            text = new Label("Owned");
            text.getStyleClass().addAll("store-tile-price", "store-tile-owned");
            return new HBox(text);
        }
        if (item.priceCents <= 0) {
            text = new Label("Free");
            text.getStyleClass().addAll("store-tile-price", "store-tile-owned");
            return new HBox(text);
        }
        text = new Label(String.format(java.util.Locale.ROOT, "%.2f", item.priceCents / 100.0));
        text.getStyleClass().add("store-tile-price");
        Region coin = new Region();
        coin.getStyleClass().add("store-coin");
        HBox left = new HBox(6, coin, text);
        left.setAlignment(Pos.CENTER_LEFT);
        return left;
    }

    /** The round violet footer button: an arrow into the action (buy / equip / view), like the
     *  reference cards. The button's accessible name carries the exact verb. */
    private static Button tileButton(boolean owned, boolean equipped) {
        Button b = new Button();
        b.getStyleClass().add("store-buy-btn");
        b.setFocusTraversable(false);
        b.setOnMouseClicked(e -> e.consume()); // the tile underneath owns the click
        SVGPath arrow = IconRegistry.arrowRight();
        arrow.setScaleX(0.72);
        arrow.setScaleY(0.72);
        arrow.setTranslateX(3.2);
        arrow.setTranslateY(3.2);
        b.setGraphic(arrow);
        return b;
    }

    private void renderThemes() {
        if (themesLoading) {
            FlowPane sk = new FlowPane();
            sk.getStyleClass().add("gap-12");
            for (int i = 0; i < 4; i++) sk.getChildren().add(Skeleton.block(TILE_W, 204));
            themeBody.getChildren().setAll(sk);
            return;
        }
        if (themesError != null) {
            themeBody.getChildren().setAll(ErrorState.of(themesError, "Astro", this::load));
            return;
        }
        if (themeCatalog.isEmpty()) {
            themeBody.getChildren().setAll(new EmptyState("No backgrounds yet",
                    "New backgrounds will show up here as soon as they’re released."));
            return;
        }
        buildThemeChips();
        int shownThemes = fillThemeGrid();
        if (shownThemes == 0 && !storeQuery.isEmpty()) {
            themeBody.getChildren().setAll(new EmptyState("No backgrounds match \u201C" + storeQuery + "\u201D",
                    "Try a different search, or clear the search box in the top bar."));
            return;
        }
        themeBody.getChildren().setAll(themeScroll);
    }

    /** Category chips with counts. Only categories that actually have items are shown. */
    private void buildThemeChips() {
        java.util.Map<ThemeArt.Category, Integer> counts = new java.util.EnumMap<>(ThemeArt.Category.class);
        int freeThemes = 0;
        for (CapeItem t : themeCatalog) {
            counts.merge(ThemeArt.categoryOf(t.id, t.name), 1, Integer::sum);
            if (t.priceCents <= 0) freeThemes++;
        }
        if (themeFilter instanceof ThemeArt.Category c && !counts.containsKey(c)) themeFilter = null;
        if (FREE.equals(themeFilter) && freeThemes == 0) themeFilter = null;

        List<CategoryUi.Chip> chips = new ArrayList<>();
        chips.add(new CategoryUi.Chip("All  " + themeCatalog.size(), null));
        if (freeThemes > 0) chips.add(new CategoryUi.Chip("Free  " + freeThemes, FREE));
        for (ThemeArt.Category c : ThemeArt.order()) {
            Integer n = counts.get(c);
            if (n != null) chips.add(new CategoryUi.Chip(c.label + "  " + n, c));
        }
        CategoryUi.fill(themeChips, chips, themeFilter, key -> {
            themeFilter = key;
            renderThemes();
        });
    }

    private int fillThemeGrid() {
        themeGrid.getChildren().clear();
        int shown = 0;
        for (CapeItem theme : themeCatalog) {
            boolean show = themeFilter == null
                    || (FREE.equals(themeFilter) ? theme.priceCents <= 0
                    : themeFilter == ThemeArt.categoryOf(theme.id, theme.name));
            if (show && matchesQuery(theme)) {
                themeGrid.getChildren().add(themeTile(theme));
                shown++;
            }
        }
        return shown;
    }

    /** Background tile: same reference-card layout as the capes. No "Equip" here (backgrounds
     *  aren't worn) — the button buys it, or jumps to Labs to pick it once owned. */
    private Card themeTile(CapeItem theme) {
        boolean owned = wardrobe.owned.contains(theme.id);

        Runnable act = () -> {
            if (owned) {
                setStatus(theme.name + " is on your account — pick it on the Astro Labs page.");
            } else if (!astro.isSignedIn()) {
                navigate.accept(NavPage.ACCOUNTS);
            } else {
                buy(theme);
            }
        };

        // Gradient underneath (shown while the picture decodes or when there is none); the bundled
        // /images/themes/<slug>.jpg on top, falling back to the server's preview URL.
        Region gradient = new Region();
        gradient.getStyleClass().add("store-theme-art");
        double artW = TILE_W - 2;
        StackPane art = new StackPane(gradient);
        art.setMinSize(artW, THEME_ART_H);
        art.setPrefSize(artW, THEME_ART_H);
        art.setMaxSize(artW, THEME_ART_H);
        Node picture = ThemeArt.image(theme.id, theme.name, theme.previewUrl, artW, THEME_ART_H);
        if (picture != null) art.getChildren().add(picture);
        Rectangle artClip = new Rectangle(artW, THEME_ART_H + 20); // rounds the top corners only
        artClip.setArcWidth(30);
        artClip.setArcHeight(30);
        art.setClip(artClip);

        Label ribbon = ribbonFor(theme, owned, false);
        if (ribbon != null) {
            StackPane.setAlignment(ribbon, Pos.TOP_RIGHT);
            StackPane.setMargin(ribbon, new Insets(0, 10, 0, 0));
            art.getChildren().add(ribbon);
        }

        Label name = new Label(theme.name);
        name.getStyleClass().add("store-tile-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);

        Button buyBtn = tileButton(owned, false);
        buyBtn.setOnAction(e -> act.run());
        buyBtn.setAccessibleText(owned ? theme.name + " is owned — pick it on the Astro Labs page"
                : theme.priceCents <= 0 ? "Get " + theme.name + " free"
                : "Buy " + theme.name + " for " + theme.priceLabel());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, priceLeft(theme, owned, false), spacer, buyBtn);
        footer.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(footer, new Insets(3, 0, 0, 0));

        VBox body = new VBox(6, name, footer);
        body.getStyleClass().add("store-tile-body");
        VBox inner = new VBox(art, body);

        Card card = new Card(inner).interactive();
        card.getStyleClass().add("store-tile");
        card.setMinWidth(TILE_W);
        card.setPrefWidth(TILE_W);
        card.setMaxWidth(TILE_W);
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setFocusTraversable(true);
        card.setAccessibleText(theme.name + ", " + (owned ? "owned, pick it on the Astro Labs page"
                : theme.priceLabel() + ", not owned"));

        card.setOnMouseClicked(e -> act.run());
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) act.run();
        });
        return card;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void setStatus(String text) {
        statusLabel.setText(text);
        boolean show = text != null && !text.isEmpty();
        setShown(statusLabel, show);
    }

    private void clearStatus() { setStatus(""); }

    private static void setShown(Node n, boolean shown) {
        n.setVisible(shown);
        n.setManaged(shown);
    }

    private void openInBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception e) {
            AppLogger.get().warn(TAG, "Could not open browser: " + e.getMessage());
            setStatus("Open this link to pay: " + url);
        }
    }

    private static String rootMsg(Throwable t) {
        Throwable r = t;
        while (r.getCause() != null && r.getCause() != r) r = r.getCause();
        return r.getMessage() != null && !r.getMessage().isBlank() ? r.getMessage() : "Something went wrong. Please try again.";
    }
}
