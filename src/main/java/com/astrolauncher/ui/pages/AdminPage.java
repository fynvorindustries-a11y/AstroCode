package com.astrolauncher.ui.pages;

import com.astrolauncher.notify.NotificationCenter;
import com.astrolauncher.store.AstroId;
import com.astrolauncher.store.StoreApi;
import com.astrolauncher.store.StoreApi.AdminUser;
import com.astrolauncher.store.StoreApi.CapeItem;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.DialogStyler;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Admin dashboard: player accounts, notifications and launcher news.
 *
 * <p>Only the allowlisted admin accounts can open it ({@code ZealousSL}, {@code DCdoctorSL} and
 * {@code admin15@astro.lk} — matched against the signed-in Astro username or email). The sidebar row
 * is hidden for everyone else and {@code MainWindow} refuses the page too; the {@code /admin} server
 * routes must enforce the same rule, because client gating alone can be bypassed. Passwords are
 * never requested or shown here: the server decides what an {@link AdminUser} row contains.
 *
 * <p>In demo mode (no store server configured) the page renders clearly-labelled sample accounts so
 * the layout can be reviewed; every action then answers with the demo-mode message.
 */
public class AdminPage {

    /** True when the value (a username or an email) belongs to one of the admin accounts. */
    public static boolean isAdminAccount(String username, String email) {
        return isAllowlisted(username) || isAllowlisted(email);
    }

    private static boolean isAllowlisted(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase();
        return v.equals("zealoussl") || v.equals("dcdoctorsl") || v.equals("admin15@astro.lk");
    }

    private static final int PAGE_SIZE = 25;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMM yyyy");

    private final AppContext app;
    private final VBox root = new VBox(16);
    private final VBox content = new VBox(12);
    private final Label status = new Label();

    private Label statTotal, statPremium, statSuspended, statNew;

    // Accounts tab
    private Node accountsView;
    private TextField searchField;
    private ComboBox<String> statusFilter;
    private final VBox accountList = new VBox(10);
    private final Label pageInfo = new Label();
    private final Label pageCount = new Label();
    private Button prevBtn, nextBtn;
    private int page = 0;
    private long total = 0;

    // Notifications tab
    private Node notificationsView;
    private TextField notifTitle;
    private TextArea notifBody;
    private ComboBox<String> notifAudience;
    private TextField notifTarget;
    private HBox notifTargetRow;
    private final VBox sentList = new VBox(10);

    // News tab
    private Node newsView;
    private TextField newsTitleField;
    private TextArea newsDesc;
    private TextField newsImageField;
    private final VBox newsList = new VBox(10);

    // Store catalog cache for the cosmetic chooser (null until loaded)
    private List<CapeItem> catalogItems;

    public AdminPage(AppContext app) {
        this.app = app;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Page shell
    // ─────────────────────────────────────────────────────────────────────────

    public VBox build() {
        // NOTE: no "home-page" class here — astro-clean.css gives .av-page-body.home-page zero
        // side padding (Home builds its own padded sections). Without it this page gets the
        // standard .av-page-body padding; zero padding made every row run flush off the right edge.
        root.getStyleClass().add("av-page-body");
        root.setMinWidth(1);
        if (!gateOpen()) {
            root.getChildren().add(lockedCard());
            return root;
        }
        Label title = new Label("Admin dashboard");
        title.getStyleClass().add("admin-title");
        Label sub = new Label("Player accounts, notifications and launcher news — signed in as "
                + whoAmI() + ".");
        sub.getStyleClass().add("admin-hint");
        root.getChildren().addAll(title, sub);
        if (api().isDemo()) {
            Label banner = new Label("Demo mode — the accounts below are samples so the layout can be "
                    + "reviewed. Connect a store server (ASTRO_STORE_API) to manage real players.");
            banner.getStyleClass().addAll("admin-card", "admin-hint");
            banner.setWrapText(true);
            root.getChildren().add(banner);
        }
        root.getChildren().add(statsRow());
        root.getChildren().add(tabsRow());
        root.getChildren().add(content);
        status.getStyleClass().add("admin-status");
        root.getChildren().add(status);
        showAccounts();
        loadStats();
        return root;
    }

    private boolean gateOpen() {
        if (api().isDemo()) return true; // labelled preview only; real actions fail in demo mode
        var s = AstroId.get().session();
        return s != null && isAdminAccount(s.username, s.email);
    }

    private String whoAmI() {
        var s = AstroId.get().session();
        if (s == null) return "demo preview";
        if (s.username != null && !s.username.isBlank()) return s.username;
        return s.email != null && !s.email.isBlank() ? s.email : "admin";
    }

    private Node lockedCard() {
        Label t = new Label("Admins only");
        t.getStyleClass().add("admin-section-title");
        Label b = new Label("The admin dashboard is only available to the Astro admin accounts "
                + "(ZealousSL, DCdoctorSL and admin15@astro.lk). Sign in with one of those accounts "
                + "to manage players, notifications and news.");
        b.getStyleClass().add("admin-hint");
        b.setWrapText(true);
        b.setMaxWidth(560);
        VBox card = new VBox(10, t, b);
        card.getStyleClass().add("admin-card");
        return card;
    }

    private Node statsRow() {
        statTotal = new Label("—");
        statPremium = new Label("—");
        statSuspended = new Label("—");
        statNew = new Label("—");
        HBox row = new HBox(16,
                statCard(statTotal, "Player accounts"),
                statCard(statPremium, "Premium players"),
                statCard(statSuspended, "Suspended"),
                statNewCard());
        row.setFillHeight(true);
        HBox.setHgrow(row.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(row.getChildren().get(1), Priority.ALWAYS);
        HBox.setHgrow(row.getChildren().get(2), Priority.ALWAYS);
        HBox.setHgrow(row.getChildren().get(3), Priority.ALWAYS);
        return row;
    }

    private Node statNewCard() {
        return statCard(statNew, "New this week");
    }

    private Node statCard(Label num, String label) {
        num.getStyleClass().add("admin-stat-num");
        Label lab = new Label(label);
        lab.getStyleClass().add("admin-stat-label");
        VBox card = new VBox(4, num, lab);
        card.getStyleClass().add("admin-stat");
        card.setMinWidth(1); // let the four cards share the row width instead of forcing overflow
        return card;
    }

    private Node tabsRow() {
        ToggleButton accounts = tabButton("Accounts", "accounts");
        ToggleButton notifs = tabButton("Notifications", "notifications");
        ToggleButton news = tabButton("News", "news");
        ToggleGroup group = new ToggleGroup();
        accounts.setToggleGroup(group);
        notifs.setToggleGroup(group);
        news.setToggleGroup(group);
        accounts.setSelected(true);
        group.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) return;
            switch (String.valueOf(b.getUserData())) {
                case "notifications" -> showNotifications();
                case "news" -> showNews();
                default -> showAccounts();
            }
        });
        return new HBox(10, accounts, notifs, news);
    }

    private ToggleButton tabButton(String text, String id) {
        ToggleButton b = new ToggleButton(text);
        b.getStyleClass().add("admin-tab");
        b.setUserData(id);
        return b;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Accounts tab
    // ─────────────────────────────────────────────────────────────────────────

    private void showAccounts() {
        if (accountsView == null) accountsView = buildAccountsView();
        content.getChildren().setAll(accountsView);
        loadAccounts();
    }

    private Node buildAccountsView() {
        searchField = new TextField();
        searchField.setPromptText("Search by username or email…");
        searchField.setMinWidth(1);
        searchField.getStyleClass().add("admin-field");
        HBox.setHgrow(searchField, Priority.ALWAYS);

        statusFilter = new ComboBox<>();
        statusFilter.getItems().addAll("All accounts", "Active", "Premium", "Suspended", "New this week");
        statusFilter.getSelectionModel().selectFirst();
        statusFilter.getStyleClass().add("admin-field");
        statusFilter.setOnAction(e -> { page = 0; loadAccounts(); });

        Button refresh = smallBtn("Refresh");
        refresh.setOnAction(e -> loadAccounts());

        PauseTransition debounce = new PauseTransition(Duration.millis(400));
        searchField.textProperty().addListener(o -> { debounce.stop(); debounce.playFromStart(); });
        debounce.setOnFinished(e -> { page = 0; loadAccounts(); });

        HBox toolbar = new HBox(10, searchField, statusFilter, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        prevBtn = smallBtn("Previous");
        prevBtn.setDisable(true);
        prevBtn.setOnAction(e -> { if (page > 0) { page--; loadAccounts(); } });
        nextBtn = smallBtn("Next");
        nextBtn.setDisable(true);
        nextBtn.setOnAction(e -> { page++; loadAccounts(); });
        pageInfo.getStyleClass().add("admin-meta");
        pageCount.getStyleClass().add("admin-meta");
        HBox pager = new HBox(10, prevBtn, pageInfo, nextBtn, spring(), pageCount);
        pager.setAlignment(Pos.CENTER_LEFT);

        VBox view = new VBox(12, toolbar, accountList, pager);
        return view;
    }

    private String statusParam() {
        String sel = statusFilter == null ? null : statusFilter.getValue();
        if (sel == null) return null;
        return switch (sel) {
            case "Active" -> "active";
            case "Premium" -> "premium";
            case "Suspended" -> "suspended";
            case "New this week" -> "new";
            default -> null;
        };
    }

    private void loadAccounts() {
        if (api().isDemo()) {
            renderSamples();
            return;
        }
        setStatus("Loading accounts…");
        api().adminUsers(searchField == null ? "" : searchField.getText(), statusParam(), page, PAGE_SIZE)
                .whenComplete((res, err) -> Platform.runLater(() -> {
                    if (err != null) {
                        setStatus("Could not load accounts: " + msg(err));
                        return;
                    }
                    setStatus("");
                    renderAccounts(res.users, res.total);
                }));
    }

    /** Demo preview: filter the sample accounts locally so search and filters still feel real. */
    private void renderSamples() {
        String q = searchField == null ? "" : searchField.getText().trim().toLowerCase();
        String st = statusParam();
        List<AdminUser> filtered = new ArrayList<>();
        for (AdminUser u : samples()) {
            if (!q.isBlank()) {
                String hay = ((u.username == null ? "" : u.username) + " "
                        + (u.email == null ? "" : u.email)).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            if (st != null) {
                boolean ok = switch (st) {
                    case "active" -> !u.disabled;
                    case "premium" -> u.premium;
                    case "suspended" -> u.disabled;
                    case "new" -> isNew(u);
                    default -> true;
                };
                if (!ok) continue;
            }
            filtered.add(u);
        }
        int pages = Math.max(1, (filtered.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) page = pages - 1;
        int from = Math.min(filtered.size(), page * PAGE_SIZE);
        int to = Math.min(filtered.size(), from + PAGE_SIZE);
        renderAccounts(new ArrayList<>(filtered.subList(from, to)), filtered.size());
    }

    private void renderAccounts(List<AdminUser> users, long totalCount) {
        total = totalCount;
        accountList.getChildren().clear();
        if (users == null || users.isEmpty()) {
            Label empty = new Label("No accounts match. Try a different search or filter.");
            empty.getStyleClass().add("admin-hint");
            accountList.getChildren().add(empty);
        } else {
            for (AdminUser u : users) accountList.getChildren().add(accountRow(u));
        }
        int pages = (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        pageInfo.setText("Page " + (page + 1) + " of " + pages);
        pageCount.setText(fmt(total) + (total == 1 ? " account" : " accounts"));
        prevBtn.setDisable(page <= 0);
        nextBtn.setDisable(page + 1 >= pages);
    }

    private Node accountRow(AdminUser u) {
        StackPane avatar = new StackPane();
        avatar.setPrefSize(38, 38);
        avatar.setMinSize(38, 38);
        avatar.setMaxSize(38, 38);
        avatar.setStyle("-fx-background-radius: 19; -fx-background-color: "
                + (u.premium ? "linear-gradient(to bottom right, #8a5a12, #f0b94a)"
                        : u.disabled ? "#3d1420"
                        : "linear-gradient(to bottom right, #5b3df0, #7c4dff)") + ";");
        Label ini = new Label(initial(u.username));
        ini.setStyle("-fx-text-fill: white; -fx-font-weight: 800; -fx-font-size: 15px;");
        avatar.getChildren().add(ini);

        Label name = new Label(u.username != null && !u.username.isBlank() ? u.username : "Unknown player");
        name.getStyleClass().add("admin-name");
        HBox nameRow = new HBox(8, name);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        if (u.premium) nameRow.getChildren().add(chip("Premium", "admin-chip-premium"));
        if (u.disabled) nameRow.getChildren().add(chip("Suspended", "admin-chip-suspended"));
        if (isNew(u)) nameRow.getChildren().add(chip("New", "admin-chip-neutral"));

        Label meta = new Label(metaLine(u));
        meta.getStyleClass().add("admin-meta");
        meta.setWrapText(true);
        meta.setMinWidth(1); // the meta line is long (email · dates · ID): allow it to wrap/shrink

        VBox who = new VBox(2, nameRow, meta);
        who.setMinWidth(1);
        HBox.setHgrow(who, Priority.ALWAYS);

        Button premiumBtn = smallBtn(u.premium ? "Remove premium" : "Make premium");
        premiumBtn.setOnAction(e -> setPremium(u, !u.premium));

        MenuButton gift = new MenuButton("Gift");
        gift.getStyleClass().add("admin-btn");
        MenuItem give = menuItem("Give a cosmetic…");
        give.setOnAction(e -> giftCape(u));
        MenuItem code = menuItem("Issue redeem code…");
        code.setOnAction(e -> issueCode(u));
        gift.getItems().addAll(give, code);

        MenuButton manage = new MenuButton("Manage");
        manage.getStyleClass().add("admin-btn");
        MenuItem suspend = menuItem(u.disabled ? "Reinstate account" : "Suspend account");
        suspend.setOnAction(e -> setSuspended(u, !u.disabled));
        MenuItem revoke = menuItem("Revoke all sessions");
        revoke.setOnAction(e -> revokeSessions(u));
        MenuItem quest = menuItem("Assign private quest…");
        quest.setOnAction(e -> assignQuest(u));
        MenuItem notify = menuItem("Send notification…");
        notify.setOnAction(e -> notifyUser(u));
        manage.getItems().addAll(suspend, revoke, quest, notify);

        HBox actions = new HBox(8, premiumBtn, gift, manage);
        actions.setAlignment(Pos.CENTER_RIGHT);

        HBox row = new HBox(12, avatar, who, actions);
        row.getStyleClass().add("admin-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private String metaLine(AdminUser u) {
        List<String> parts = new ArrayList<>();
        if (u.email != null && !u.email.isBlank()) parts.add(u.email);
        if (u.createdAt != null) parts.add("Member since " + fmtDate(u.createdAt));
        if (u.lastLoginAt != null) parts.add("Last login " + fmtDate(u.lastLoginAt));
        if (u.minecraftUsername != null && !u.minecraftUsername.isBlank()
                && !u.minecraftUsername.equals(u.username)) {
            parts.add("Minecraft: " + u.minecraftUsername);
        }
        if (u.capeCount > 0) parts.add(u.capeCount + (u.capeCount == 1 ? " cosmetic" : " cosmetics"));
        if (u.grantedAp > 0) parts.add(fmt(u.grantedAp) + " AP granted");
        if (u.id != null && !u.id.isBlank()) parts.add("ID " + u.id);
        return parts.isEmpty() ? "—" : String.join(" · ", parts);
    }

    // ── account actions ──────────────────────────────────────────────────────

    private void setPremium(AdminUser u, boolean premium) {
        String name = displayName(u);
        if (!confirm(premium ? "Make premium" : "Remove premium",
                premium ? name + " gets Premium access right away."
                        : "Remove Premium from " + name + "? They keep everything they already own.",
                premium ? "Make premium" : "Remove premium")) return;
        api().adminSetPremium(u.id, premium).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) { setStatus("Could not update Premium: " + msg(e)); return; }
            toast(premium ? "Premium granted" : "Premium removed",
                    name + (premium ? " is now Premium." : " is no longer Premium."));
            loadAccounts();
            loadStats();
        }));
    }

    private void setSuspended(AdminUser u, boolean suspend) {
        String name = displayName(u);
        if (!confirm(suspend ? "Suspend account" : "Reinstate account",
                suspend ? name + " will be signed out everywhere and cannot sign in until you reinstate the account."
                        : "Reinstate " + name + "? They can sign in again right away.",
                suspend ? "Suspend account" : "Reinstate account")) return;
        api().adminSetDisabled(u.id, suspend).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) { setStatus("Could not update the account: " + msg(e)); return; }
            toast(suspend ? "Account suspended" : "Account reinstated",
                    name + (suspend ? " can no longer sign in." : " can sign in again."));
            loadAccounts();
            loadStats();
        }));
    }

    private void revokeSessions(AdminUser u) {
        String name = displayName(u);
        if (!confirm("Revoke all sessions",
                "Sign " + name + " out on every device? Their saved sign-in stops working and they will need to sign in again.",
                "Revoke sessions")) return;
        api().adminRevokeSessions(u.id).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) { setStatus("Could not revoke sessions: " + msg(e)); return; }
            toast("Sessions revoked", name + " has been signed out everywhere.");
        }));
    }

    private void giftCape(AdminUser u) {
        chooseCape("Give a cosmetic", item -> {
            api().adminGiftCape(u.id, item.id).whenComplete((v, e) -> Platform.runLater(() -> {
                if (e != null) { setStatus("Could not send the gift: " + msg(e)); return; }
                toast("Gift sent", displayName(u) + " received " + capeLabel(item) + ".");
                loadAccounts();
            }));
        });
    }

    private void issueCode(AdminUser u) {
        chooseCape("Issue a redeem code", item -> {
            api().adminIssueCode(u.id, item.id).whenComplete((code, e) -> Platform.runLater(() -> {
                if (e != null) { setStatus("Could not issue the code: " + msg(e)); return; }
                infoDialog("Redeem code ready",
                        "One-time code for " + capeLabel(item) + ":\n\n" + code
                                + "\n\nGive it to " + displayName(u)
                                + " — they redeem it in the Store. It works once.");
            }));
        });
    }

    private void assignQuest(AdminUser u) {
        TextField title = field("Bonus quest");
        TextField desc = field("Describe the quest (optional)");
        TextField reward = field("100");
        TextField target = field("1");
        VBox box = new VBox(10,
                fieldLabel("Quest title"), title,
                fieldLabel("Description"), desc,
                fieldLabel("Reward (AP)"), reward,
                fieldLabel("Target (how many to complete)"), target);
        Dialog<ButtonType> d = formDialog("Assign private quest", box, "Assign quest");
        if (d.showAndWait().orElse(ButtonType.CANCEL) != d.getDialogPane().getButtonTypes().get(0)) return;
        int ap, goal;
        try {
            ap = Math.max(0, Integer.parseInt(reward.getText().trim()));
            goal = Math.max(1, Integer.parseInt(target.getText().trim()));
        } catch (NumberFormatException ex) {
            setStatus("Reward and target need to be whole numbers.");
            return;
        }
        String t = title.getText() == null || title.getText().isBlank() ? "Bonus quest" : title.getText().trim();
        api().adminAssignQuest(u.id, t, desc.getText(), ap, goal)
                .whenComplete((v, e) -> Platform.runLater(() -> {
                    if (e != null) { setStatus("Could not assign the quest: " + msg(e)); return; }
                    toast("Quest assigned", displayName(u) + " received “" + t + "” for " + fmt(ap) + " AP.");
                }));
    }

    private void notifyUser(AdminUser u) {
        TextField title = field("Message from Astro");
        TextArea body = area("Write the message…");
        VBox box = new VBox(10, fieldLabel("Title"), title, fieldLabel("Message"), body);
        Dialog<ButtonType> d = formDialog("Send notification", box, "Send");
        if (d.showAndWait().orElse(ButtonType.CANCEL) != d.getDialogPane().getButtonTypes().get(0)) return;
        String t = title.getText() == null ? "" : title.getText().trim();
        String b = body.getText() == null ? "" : body.getText().trim();
        if (t.isBlank() || b.isBlank()) {
            setStatus("Give the notification a title and a message first.");
            return;
        }
        api().adminSendNotification(t, b, "USER", u.id).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) { setStatus("Could not send the notification: " + msg(e)); return; }
            toast("Notification sent", displayName(u) + " will see it next time they open Astro.");
        }));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Notifications tab
    // ─────────────────────────────────────────────────────────────────────────

    private void showNotifications() {
        if (notificationsView == null) notificationsView = buildNotificationsView();
        content.getChildren().setAll(notificationsView);
        loadSent();
    }

    private Node buildNotificationsView() {
        Label head = sectionTitle("Send a notification");
        Label hint = hint("Players see it the first time they open Astro after you send it, and only once.");

        notifTitle = field("e.g. Double AP weekend");
        notifBody = area("Write the message players will read…");

        notifAudience = new ComboBox<>();
        notifAudience.getItems().addAll("Everyone", "Premium players only", "One specific player");
        notifAudience.getSelectionModel().selectFirst();
        notifAudience.getStyleClass().add("admin-field");
        notifAudience.setPrefWidth(260);

        notifTarget = field("Account ID (shown on the Accounts tab)");
        Label notifTargetLabel = fieldLabel("Player account ID");
        notifTargetRow = new HBox(10, notifTargetLabel, notifTarget);
        HBox.setHgrow(notifTarget, Priority.ALWAYS);
        notifTargetRow.setAlignment(Pos.CENTER_LEFT);
        setTargetVisible(false);
        notifAudience.setOnAction(e ->
                setTargetVisible("One specific player".equals(notifAudience.getValue())));

        Button send = primaryBtn("Send notification");
        send.setOnAction(e -> sendBroadcast());

        VBox compose = new VBox(10, head, hint,
                fieldLabel("Title"), notifTitle,
                fieldLabel("Message"), notifBody,
                fieldLabel("Who receives it"), notifAudience,
                notifTargetRow, send);
        compose.getStyleClass().add("admin-card");

        Label sentHead = sectionTitle("Sent notifications");
        VBox view = new VBox(12, compose, sentHead, sentList);
        return view;
    }

    private void setTargetVisible(boolean visible) {
        if (notifTargetRow == null) return;
        notifTargetRow.setVisible(visible);
        notifTargetRow.setManaged(visible);
    }

    private void sendBroadcast() {
        String title = notifTitle.getText() == null ? "" : notifTitle.getText().trim();
        String body = notifBody.getText() == null ? "" : notifBody.getText().trim();
        if (title.isBlank() || body.isBlank()) {
            setStatus("Give the notification a title and a message first.");
            return;
        }
        String choice = notifAudience.getValue();
        String audience = "Premium players only".equals(choice) ? "PREMIUM"
                : "One specific player".equals(choice) ? "USER" : "ALL";
        String uid = null;
        if ("USER".equals(audience)) {
            uid = notifTarget.getText() == null ? "" : notifTarget.getText().trim();
            if (uid.isBlank()) {
                setStatus("Enter the player's account ID — or use Manage → Send notification on their Accounts row.");
                return;
            }
        }
        final String finalUid = uid;
        api().adminSendNotification(title, body, audience, finalUid)
                .whenComplete((v, e) -> Platform.runLater(() -> {
                    if (e != null) { setStatus("Could not send the notification: " + msg(e)); return; }
                    toast("Notification sent",
                            "Players will see it the first time they open Astro from now on.");
                    notifTitle.setText("");
                    notifBody.setText("");
                    loadSent();
                }));
    }

    private void loadSent() {
        sentList.getChildren().clear();
        if (api().isDemo()) {
            sentList.getChildren().add(hint("Demo mode — sent notifications will appear here once a store server is connected."));
            return;
        }
        setStatus("Loading sent notifications…");
        api().adminNotifications().whenComplete((list, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Could not load notifications: " + msg(err)); return; }
            setStatus("");
            sentList.getChildren().clear();
            if (list == null || list.isEmpty()) {
                sentList.getChildren().add(hint("No notifications sent yet."));
            } else {
                for (var n : list) sentList.getChildren().add(sentRow(n));
            }
        }));
    }

    private Node sentRow(StoreApi.SentNotification n) {
        Label title = new Label(n.title == null || n.title.isBlank() ? "Notification" : n.title);
        title.getStyleClass().add("admin-name");
        Label body = new Label(n.body == null ? "" : n.body);
        body.getStyleClass().add("admin-meta");
        body.setWrapText(true);
        String aud = switch (n.audience == null ? "" : n.audience) {
            case "PREMIUM" -> "Premium players only";
            case "USER" -> "One player";
            default -> "Everyone";
        };
        List<String> meta = new ArrayList<>();
        meta.add(aud);
        if (n.recipients > 0) meta.add(fmt(n.recipients) + (n.recipients == 1 ? " recipient" : " recipients"));
        if (n.createdAt != null) meta.add(fmtDate(n.createdAt));
        Label metaLab = new Label(String.join(" · ", meta));
        metaLab.getStyleClass().add("admin-meta");

        VBox texts = new VBox(3, title, body, metaLab);
        HBox.setHgrow(texts, Priority.ALWAYS);

        Button del = smallBtn("Delete");
        del.getStyleClass().add("admin-btn-danger");
        del.setOnAction(e -> {
            if (!confirm("Delete notification",
                    "Delete “" + (n.title == null ? "this notification" : n.title) + "”? Players who have not seen it yet will not receive it.",
                    "Delete")) return;
            api().adminDeleteNotification(n.id).whenComplete((v, err) -> Platform.runLater(() -> {
                if (err != null) { setStatus("Could not delete it: " + msg(err)); return; }
                toast("Notification deleted", "It has been removed.");
                loadSent();
            }));
        });

        HBox row = new HBox(12, texts, del);
        row.getStyleClass().add("admin-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // News tab
    // ─────────────────────────────────────────────────────────────────────────

    private void showNews() {
        if (newsView == null) newsView = buildNewsView();
        content.getChildren().setAll(newsView);
        loadNewsList();
    }

    private Node buildNewsView() {
        Label head = sectionTitle("Publish news");
        Label hint = hint("Shows on the Home updates card for every player. Leave the image empty to keep the built-in artwork.");

        newsTitleField = field("e.g. The Dragon Moon update is live");
        newsDesc = area("Tell players what is new…");
        newsImageField = field("https://… (background image URL, optional)");

        Button publish = primaryBtn("Publish news");
        publish.setOnAction(e -> publishNews());

        VBox compose = new VBox(10, head, hint,
                fieldLabel("Title"), newsTitleField,
                fieldLabel("Description"), newsDesc,
                fieldLabel("Background image URL"), newsImageField,
                publish);
        compose.getStyleClass().add("admin-card");

        Label listHead = sectionTitle("Published news");
        VBox view = new VBox(12, compose, listHead, newsList);
        return view;
    }

    private void publishNews() {
        String title = newsTitleField.getText() == null ? "" : newsTitleField.getText().trim();
        if (title.isBlank()) {
            setStatus("Give the news post a title first.");
            return;
        }
        String desc = newsDesc.getText() == null ? "" : newsDesc.getText().trim();
        String img = newsImageField.getText() == null ? "" : newsImageField.getText().trim();
        api().adminPublishNews(title, desc, img).whenComplete((v, e) -> Platform.runLater(() -> {
            if (e != null) { setStatus("Could not publish the news: " + msg(e)); return; }
            toast("News published", "It now shows on the Home updates card.");
            newsTitleField.setText("");
            newsDesc.setText("");
            newsImageField.setText("");
            loadNewsList();
        }));
    }

    private void loadNewsList() {
        newsList.getChildren().clear();
        if (api().isDemo()) {
            newsList.getChildren().add(hint("Demo mode — published news will appear here once a store server is connected."));
            return;
        }
        setStatus("Loading news…");
        api().adminNews().whenComplete((list, err) -> Platform.runLater(() -> {
            if (err != null) { setStatus("Could not load news: " + msg(err)); return; }
            setStatus("");
            newsList.getChildren().clear();
            if (list == null || list.isEmpty()) {
                newsList.getChildren().add(hint("No news published yet — the Home card shows the built-in version notice."));
            } else {
                for (var item : list) newsList.getChildren().add(newsRow(item));
            }
        }));
    }

    private Node newsRow(StoreApi.NewsItem item) {
        StackPane thumb = new StackPane();
        thumb.setPrefSize(120, 68);
        thumb.setMinSize(120, 68);
        thumb.setMaxSize(120, 68);
        thumb.getStyleClass().add("admin-thumb");
        Rectangle clip = new Rectangle(120, 68);
        clip.setArcWidth(20);
        clip.setArcHeight(20);
        thumb.setClip(clip);
        if (item.imageUrl != null && !item.imageUrl.isBlank()) {
            try {
                Image img = new Image(item.imageUrl.trim(), 160, 0, true, true);
                ImageView iv = new ImageView(img);
                iv.setPreserveRatio(false);
                iv.setSmooth(true);
                iv.fitWidthProperty().bind(thumb.widthProperty());
                iv.fitHeightProperty().bind(thumb.heightProperty());
                thumb.getChildren().add(iv);
                img.progressProperty().addListener(o -> {
                    if (!img.isError() && img.getProgress() >= 1.0) cover(iv, img, 120, 68);
                });
                cover(iv, img, 120, 68);
            } catch (RuntimeException ignored) {
                // keep the placeholder thumb
            }
        }

        Label title = new Label(item.title == null || item.title.isBlank() ? "News post" : item.title);
        title.getStyleClass().add("admin-name");
        Label meta = new Label(item.publishedAt == null ? "" : fmtDate(item.publishedAt));
        meta.getStyleClass().add("admin-meta");
        VBox texts = new VBox(3, title, meta);
        HBox.setHgrow(texts, Priority.ALWAYS);

        Button del = smallBtn("Delete");
        del.getStyleClass().add("admin-btn-danger");
        del.setOnAction(e -> {
            if (!confirm("Delete news post",
                    "Delete “" + (item.title == null ? "this news post" : item.title) + "”? The Home card goes back to the previous post (or the built-in notice).",
                    "Delete")) return;
            api().adminDeleteNews(item.id).whenComplete((v, err) -> Platform.runLater(() -> {
                if (err != null) { setStatus("Could not delete it: " + msg(err)); return; }
                toast("News deleted", "The post has been removed.");
                loadNewsList();
            }));
        });

        HBox row = new HBox(12, thumb, texts, del);
        row.getStyleClass().add("admin-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Center-crops an image view to fill the box (16:9 thumbs) without distortion. */
    private void cover(ImageView iv, Image img, double w, double h) {
        if (img == null || img.isError() || img.getWidth() <= 0 || img.getHeight() <= 0) return;
        double iw = img.getWidth(), ih = img.getHeight();
        double scale = Math.max(w / iw, h / ih);
        double vw = w / scale, vh = h / scale;
        iv.setViewport(new javafx.geometry.Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Stats, catalog, dialogs
    // ─────────────────────────────────────────────────────────────────────────

    private void loadStats() {
        if (api().isDemo()) return; // keep the dashes; the banner explains the preview
        api().adminStats().whenComplete((s, err) -> Platform.runLater(() -> {
            if (err != null || s == null) return;
            statTotal.setText(fmt(s.total));
            statPremium.setText(fmt(s.premium));
            statSuspended.setText(fmt(s.suspended));
            statNew.setText(fmt(s.newThisWeek));
        }));
    }

    /** Loads capes + backgrounds once, then runs the callback on the FX thread. */
    private void ensureCatalog(Runnable done) {
        if (catalogItems != null) {
            done.run();
            return;
        }
        var api = api();
        CompletableFuture<List<CapeItem>> capes = api.catalog();
        CompletableFuture<List<CapeItem>> themes = api.themeCatalog();
        CompletableFuture.allOf(capes, themes).whenComplete((v, e) -> Platform.runLater(() -> {
            List<CapeItem> all = new ArrayList<>();
            try { all.addAll(capes.join()); } catch (Exception ignored) { }
            try { all.addAll(themes.join()); } catch (Exception ignored) { }
            catalogItems = all;
            done.run();
        }));
    }

    private void chooseCape(String heading, Consumer<CapeItem> onPick) {
        Dialog<CapeItem> d = new Dialog<>();
        d.setTitle(heading);
        ComboBox<String> combo = new ComboBox<>();
        combo.setPrefWidth(400);
        combo.getStyleClass().add("admin-field");
        Label hint = hint("Loading the store catalog…");
        Map<String, CapeItem> byLabel = new LinkedHashMap<>();
        Runnable fill = () -> {
            byLabel.clear();
            combo.getItems().clear();
            if (catalogItems == null || catalogItems.isEmpty()) {
                hint.setText("No cosmetics are in the store catalog yet.");
                return;
            }
            for (CapeItem c : catalogItems) {
                byLabel.put(capeLabel(c) + "  ·  " + c.priceLabel(), c);
                combo.getItems().add(capeLabel(c) + "  ·  " + c.priceLabel());
            }
            combo.getSelectionModel().selectFirst();
            hint.setText("Everything on sale right now — capes and backgrounds.");
        };
        d.getDialogPane().setContent(new VBox(10, combo, hint));
        ButtonType ok = new ButtonType("Continue", ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        d.setResultConverter(b -> b == ok ? byLabel.get(combo.getValue()) : null);
        DialogStyler.style(d);
        ensureCatalog(fill);
        d.showAndWait().ifPresent(onPick);
    }

    private boolean confirm(String title, String body, String okText) {
        Label b = new Label(body);
        b.getStyleClass().add("admin-hint");
        b.setWrapText(true);
        b.setMaxWidth(440);
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle(title);
        d.getDialogPane().setContent(b);
        ButtonType ok = new ButtonType(okText, ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        DialogStyler.style(d);
        return d.showAndWait().filter(t -> t == ok).isPresent();
    }

    private void infoDialog(String title, String body) {
        Label b = new Label(body);
        b.getStyleClass().add("admin-hint");
        b.setWrapText(true);
        b.setMaxWidth(440);
        Dialog<Void> d = new Dialog<>();
        d.setTitle(title);
        d.getDialogPane().setContent(b);
        d.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        DialogStyler.style(d);
        d.showAndWait();
    }

    /** A small form dialog; the caller reads its fields after OK (first button) is chosen. */
    private Dialog<ButtonType> formDialog(String title, Node body, String okText) {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle(title);
        d.getDialogPane().setContent(body);
        ButtonType ok = new ButtonType(okText, ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        DialogStyler.style(d);
        return d;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Small builders and helpers
    // ─────────────────────────────────────────────────────────────────────────

    private StoreApi api() {
        return AstroId.get().api();
    }

    private Button smallBtn(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("admin-btn");
        return b;
    }

    private Button primaryBtn(String text) {
        Button b = new Button(text);
        b.getStyleClass().addAll("admin-btn", "admin-btn-primary");
        return b;
    }

    private MenuItem menuItem(String text) {
        MenuItem m = new MenuItem(text);
        m.getStyleClass().add("admin-item");
        return m;
    }

    private Label chip(String text, String styleClass) {
        Label l = new Label(text);
        l.getStyleClass().addAll("admin-chip", styleClass);
        return l;
    }

    private Label sectionTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("admin-section-title");
        return l;
    }

    private Label hint(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("admin-hint");
        l.setWrapText(true);
        return l;
    }

    private Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("admin-field-label");
        return l;
    }

    private TextField field(String prompt) {
        TextField f = new TextField();
        f.setPromptText(prompt);
        f.getStyleClass().add("admin-field");
        return f;
    }

    private TextArea area(String prompt) {
        TextArea a = new TextArea();
        a.setPromptText(prompt);
        a.setPrefRowCount(3);
        a.getStyleClass().add("admin-field");
        return a;
    }

    private Region spring() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private void setStatus(String text) {
        status.setText(text == null ? "" : text);
    }

    private void toast(String title, String body) {
        NotificationCenter.get().post(title, body);
        setStatus(title + " — " + body);
    }

    private String displayName(AdminUser u) {
        return u.username != null && !u.username.isBlank() ? u.username : "This player";
    }

    private String capeLabel(CapeItem c) {
        return c.name != null && !c.name.isBlank() ? c.name : String.valueOf(c.id);
    }

    private String initial(String name) {
        if (name == null || name.isBlank()) return "?";
        return name.substring(0, 1).toUpperCase();
    }

    private String fmt(long n) {
        return String.format("%,d", n);
    }

    private String fmtDate(String iso) {
        if (iso == null || iso.isBlank()) return "—";
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneId.systemDefault()).format(DATE);
        } catch (RuntimeException e) {
            return iso.length() >= 10 ? iso.substring(0, 10) : iso;
        }
    }

    private boolean isNew(AdminUser u) {
        if (u == null || u.createdAt == null) return false;
        try {
            Instant created = Instant.parse(u.createdAt);
            return created.isAfter(Instant.now().minusSeconds(7L * 24 * 3600));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Friendly one-liner for a failure (unwraps CompletableFuture's CompletionException). */
    private String msg(Throwable err) {
        Throwable t = err;
        while (t instanceof java.util.concurrent.CompletionException && t.getCause() != null) {
            t = t.getCause();
        }
        if (t instanceof StoreApi.StoreException se) {
            if (se.status == 404) {
                return "the server does not have the admin tools yet — it needs the admin endpoints "
                        + "(the contract is documented in StoreApi)";
            }
            if (se.status == 403) {
                return "the server says this account is not an admin";
            }
        }
        String m = t == null ? null : t.getMessage();
        return m != null && !m.isBlank() ? m : (t == null ? "Unknown error" : t.getClass().getSimpleName());
    }

    /** Clearly-labelled sample rows for the demo-mode preview (no server). */
    private static List<AdminUser> samples() {
        List<AdminUser> out = new ArrayList<>();
        AdminUser a = new AdminUser();
        a.id = "sample-steve";
        a.username = "DemoSteve";
        a.email = "steve@astro.local";
        a.premium = true;
        a.createdAt = "2026-01-05T10:00:00Z";
        a.lastLoginAt = "2026-12-20T18:30:00Z";
        a.minecraftUsername = "DemoSteve";
        a.capeCount = 3;
        a.grantedAp = 1250;
        out.add(a);

        AdminUser b = new AdminUser();
        b.id = "sample-alex";
        b.username = "DemoAlex";
        b.email = "alex@astro.local";
        b.createdAt = "2026-11-02T09:15:00Z";
        b.lastLoginAt = "2026-12-21T20:05:00Z";
        b.minecraftUsername = "DemoAlex";
        b.capeCount = 1;
        out.add(b);

        AdminUser c = new AdminUser();
        c.id = "sample-sam";
        c.username = "SuspendedSam";
        c.email = "sam@astro.local";
        c.disabled = true;
        c.createdAt = "2025-08-14T12:00:00Z";
        c.lastLoginAt = "2025-12-19T08:45:00Z";
        out.add(c);
        return out;
    }
}
