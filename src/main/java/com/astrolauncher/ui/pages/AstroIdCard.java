package com.astrolauncher.ui.pages;

import com.astrolauncher.store.AstroId;
import com.astrolauncher.store.StoreApi;
import com.astrolauncher.store.StoreApi.AstroSession;
import com.astrolauncher.store.StoreApi.AstroUser;
import com.astrolauncher.store.StoreApi.Cosmetics;
import com.astrolauncher.store.StoreApi.LinkedProfile;
import com.astrolauncher.store.StoreApi.SessionInfo;
import com.astrolauncher.ui.AppContext;
import com.astrolauncher.ui.ValDeco;
import com.astrolauncher.ui.kit.ShareCards;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.List;

/**
 * Astro account panel — modern redesign.
 *
 * Signed out: email/password login, register, forgot-password (request + enter-code), email verification.
 * Signed in: profile header, email-verification banner, change email/password, collapsible sections for
 * cosmetics, sessions and linked player names.
 *
 * The Astro account is independent of Mojang/Microsoft accounts: nothing on this card touches them.
 */
public class AstroIdCard extends VBox {

    private final AppContext appContext;
    private final AstroId astro = AstroId.get();
    private final StoreApi api = astro.api();
    private final Runnable onChange;
    private final Label status = new Label();
    private final Runnable listener = () -> Platform.runLater(this::render);

    private boolean showCosmetics;
    private boolean showSessions;
    private boolean showProfiles;
    private boolean showInvite;
    private boolean showRegister;
    private boolean showForgot;
    private boolean showReset;
    private boolean showVerify;
    private String pendingEmail = "";

    public AstroIdCard(AppContext appContext, Runnable onChange) {
        super(0);
        this.appContext = appContext;
        this.onChange = onChange != null ? onChange : () -> { };
        getStyleClass().add("astro-auth-card");
        status.getStyleClass().add("play-card-hint");
        status.setWrapText(true);
        status.setVisible(false);
        status.setManaged(false);

        astro.addListener(listener);
        sceneProperty().addListener((o, was, now) -> { if (now == null) astro.removeListener(listener); });
        render();
    }

    /** Re-draws the card (e.g. after a Minecraft account was linked from another page). */
    public void refresh() { Platform.runLater(this::render); }

    // ─────────────────────────────────────────────────────────────── render

    private void render() {
        getChildren().clear();
        if (astro.session() == null) {
            renderSignedOut();
        } else {
            renderSignedIn();
        }
    }

    // ═══════════════════════════════════════════════ SIGNED OUT ════════════

    private void renderSignedOut() {
        if (api.isDemo()) { renderNoServer(); return; }
        String problem = astro.takeSessionProblem();
        if (problem != null) setStatus(problem); // e.g. an admin disabled the account: say so, don't just vanish the sign-in
        if (showReset)     { renderReset();     return; }
        if (showVerify)    { renderVerify();    return; }
        if (showForgot)    { renderForgot();    return; }
        if (showRegister)  { renderRegister();  return; }
        renderLogin();
    }

    /** Shown when no Astro server is configured: there is no account system to log in to. */
    private void renderNoServer() {
        Label title = new Label("Astro server not connected");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");
        Label blurb = new Label("Astro accounts live on the Astro store server, and none is configured, so you can't create "
                + "or sign in to an account right now. Minecraft accounts above still work.");
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);
        Label how = new Label("Server owner: start the store backend, then launch with ASTRO_STORE_API=https://your-host/api/v1 "
                + "(or -Dastro.store.api=...), or set PRODUCTION_URL in StoreApi.java for release builds.");
        how.getStyleClass().add("about-mirror-note");
        how.setWrapText(true);
        getChildren().addAll(title, blurb, how);
    }

    private void renderLogin() {
        // ── header ──
        Label title = new Label("Sign in to Astro");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");

        String demoNote = "";
        Label blurb = new Label(
                "Unlock capes, manage sessions and link your player names." + demoNote);
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);

        // ── form ──
        TextField ident = styledField("Email or username", 280);
        PasswordField password = styledPassword("Password", 280);

        Button loginBtn = new Button("Sign in");
        loginBtn.getStyleClass().add("primary-cta-button");
        loginBtn.setMaxWidth(Double.MAX_VALUE);
        loginBtn.setPrefHeight(38);
        loginBtn.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        loginBtn.setOnAction(e -> {
            String id = trim(ident.getText());
            String pw = password.getText() == null ? "" : password.getText();
            if (id.isEmpty() || pw.isEmpty()) { setStatus("Enter your email/username and password."); return; }
            loginBtn.setDisable(true);
            setStatus("Signing in\u2026");
            api.login(id, pw, deviceName()).whenComplete((sess, err) -> Platform.runLater(() -> {
                loginBtn.setDisable(false);
                if (err != null) {
                    if ("EMAIL_NOT_VERIFIED".equals(codeOf(err))) {
                        pendingEmail = id.contains("@") ? id : "";
                        showVerify = true; render();
                    }
                    setStatus(msg(err));
                    return;
                }
                astro.signedIn(sess);
                clearStatus();
                onChange.run();
            }));
        });
        password.setOnAction(e -> loginBtn.fire());

        // ── secondary actions ──
        Button registerBtn = new Button("Create account");
        registerBtn.getStyleClass().add("secondary-button");
        registerBtn.setOnAction(e -> { showRegister = true; clearStatus(); render(); });

        Button forgotBtn = new Button("Forgot password?");
        forgotBtn.getStyleClass().add("button");
        forgotBtn.setStyle("-fx-padding: 6 14 6 14; -fx-font-size: 12px;");
        forgotBtn.setOnAction(e -> { showForgot = true; clearStatus(); render(); });

        HBox secondary = new HBox(10, registerBtn, forgotBtn);
        secondary.setAlignment(Pos.CENTER_LEFT);
        VBox form = new VBox(10, ident, password, loginBtn, secondary);
        form.setPadding(new Insets(10, 0, 0, 0));

        // Mark and title share a row: the Accounts page keeps this card short so it fits without scrolling.
        HBox head = new HBox(12, brandMark(), title);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(head, new Insets(0, 0, 6, 0));

        getChildren().addAll(head, blurb, status, form);
    }

    /** Round gradient "A" mark shown above the sign-in form. */
    private static StackPane brandMark() {
        Label a = new Label("A");
        a.getStyleClass().add("astro-brand-letter");
        StackPane m = new StackPane(a);
        m.getStyleClass().add("astro-brand-mark");
        VBox.setMargin(m, new Insets(0, 0, 12, 0));
        return m;
    }

    private void renderRegister() {
        Label title = new Label("Create an Astro Account");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");

        Label blurb = new Label("One account for your capes, on every device. It is separate from your Minecraft/Microsoft login - we never ask for those.");
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);

        TextField username = styledField("Username (3-20 chars, A-Z 0-9 _)", 280);
        Label nameHint = new Label();
        nameHint.setWrapText(true);
        nameHint.setMaxWidth(280);
        nameHint.setVisible(false);
        nameHint.setManaged(false);
        TextField email    = styledField("Email address", 280);
        PasswordField pw   = styledPassword("Password (min 8 characters)", 280);

        Button createBtn = new Button("Create account");
        createBtn.getStyleClass().add("primary-cta-button");
        createBtn.setMaxWidth(Double.MAX_VALUE);
        createBtn.setPrefHeight(38);
        createBtn.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        final boolean[] nameBlocked = { false };
        javafx.animation.PauseTransition debounce = new javafx.animation.PauseTransition(javafx.util.Duration.millis(380));
        username.textProperty().addListener((o, was, now) -> {
            nameBlocked[0] = false;
            String n = trim(now);
            if (n.isEmpty()) { showNameHint(nameHint, null, null); return; }
            if (!n.matches("[A-Za-z0-9_]{3,20}")) { showNameHint(nameHint, "bad", "3-20 letters, numbers or underscores."); return; }
            showNameHint(nameHint, "wait", "Checking\u2026");
            debounce.setOnFinished(ev -> api.checkUsername(n).whenComplete((c, ex) -> Platform.runLater(() -> {
                if (!n.equals(trim(username.getText()))) return; // typed on since
                if (c == null || c.available) { showNameHint(nameHint, "ok", "\u2713 " + n + " is available"); return; }
                nameBlocked[0] = true;
                showNameHint(nameHint, "bad", c.reason != null ? c.reason : "That name isn't available.");
            })));
            debounce.playFromStart();
        });
        createBtn.setOnAction(e -> {
            if (nameBlocked[0]) { setStatus("Pick a different username first."); return; }
            if (trim(username.getText()).isEmpty() || trim(email.getText()).isEmpty() || pw.getText() == null || pw.getText().isEmpty()) {
                setStatus("Fill in username, email and password.");
                return;
            }
            createBtn.setDisable(true);
            setStatus("Creating account\u2026");
            api.register(trim(username.getText()), trim(email.getText()), pw.getText(), deviceName())
                    .whenComplete((sess, err) -> Platform.runLater(() -> {
                        createBtn.setDisable(false);
                        if (err != null) { setStatus(msg(err)); return; }
                        showRegister = false;
                        astro.signedIn(sess);
                        clearStatus();
                        onChange.run();
                    }));
        });
        pw.setOnAction(e -> createBtn.fire());

        Button backBtn = new Button("\u2190 Back to Sign In");
        backBtn.getStyleClass().add("button");
        backBtn.setStyle("-fx-padding: 6 14 6 14; -fx-font-size: 12px;");
        backBtn.setOnAction(e -> { showRegister = false; clearStatus(); render(); });

        VBox form = new VBox(10, username, nameHint, email, pw, createBtn, backBtn);
        form.setPadding(new Insets(16, 0, 4, 0));

        getChildren().addAll(title, blurb, status, form);
    }

    private void renderForgot() {
        Label title = new Label("Reset Password");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");

        Label blurb = new Label("Enter your account email. We'll send a link (and a code) to choose a new password.");
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);

        TextField emailField = styledField("Email address", 280);
        emailField.setText(pendingEmail);
        Button sendBtn = new Button("Send Reset Email");
        sendBtn.getStyleClass().add("primary-cta-button");
        sendBtn.setMaxWidth(Double.MAX_VALUE);
        sendBtn.setPrefHeight(38);
        sendBtn.setOnAction(e -> {
            if (trim(emailField.getText()).isEmpty()) { setStatus("Enter your account email."); return; }
            sendBtn.setDisable(true);
            setStatus("Sending\u2026");
            api.forgotPassword(trim(emailField.getText())).whenComplete((sent, err) -> Platform.runLater(() -> {
                sendBtn.setDisable(false);
                if (err != null) { setStatus(msg(err)); return; }
                pendingEmail = trim(emailField.getText());
                setStatus(Boolean.TRUE.equals(sent)
                        ? "Reset email sent \u2014 check your inbox for the link or the code."
                        : "No email was sent. That address may not be registered, or the server has no email service configured \u2014 paste the code if you already have one.");
            }));
        });

        Button haveCode = linkButton("I already have a code");
        haveCode.setOnAction(e -> { showReset = true; clearStatus(); render(); });

        Button backBtn = linkButton("\u2190 Back to Sign In");
        backBtn.setOnAction(e -> { showForgot = false; clearStatus(); render(); });

        VBox form = new VBox(10, emailField, sendBtn, haveCode, backBtn);
        form.setPadding(new Insets(16, 0, 4, 0));

        getChildren().addAll(title, blurb, status, form);
    }

    /** Second step of a password reset: paste the code from the email and choose a new password. */
    private void renderReset() {
        Label title = new Label("Choose a New Password");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");

        Label blurb = new Label("Paste the code from the reset email (or just use the link in it), then pick a new password.");
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);

        TextField code = styledField("Code from the email", 280);
        PasswordField pw1 = styledPassword("New password (min 8 characters)", 280);
        PasswordField pw2 = styledPassword("Repeat new password", 280);

        Button go = new Button("Change Password");
        go.getStyleClass().add("primary-cta-button");
        go.setMaxWidth(Double.MAX_VALUE);
        go.setPrefHeight(38);
        go.setOnAction(e -> {
            if (trim(code.getText()).isEmpty()) { setStatus("Paste the code from the email."); return; }
            if (pw1.getText() == null || pw1.getText().length() < 8) { setStatus("Password must be at least 8 characters."); return; }
            if (!pw1.getText().equals(pw2.getText())) { setStatus("The passwords do not match."); return; }
            go.setDisable(true);
            setStatus("Changing password\u2026");
            api.resetPassword(trim(code.getText()), pw1.getText()).whenComplete((v, err) -> Platform.runLater(() -> {
                go.setDisable(false);
                if (err != null) { setStatus(msg(err)); return; }
                showReset = false; showForgot = false;
                render();
                setStatus("Password changed. Sign in with your new password.");
            }));
        });
        pw2.setOnAction(e -> go.fire());

        Button backBtn = linkButton("\u2190 Back");
        backBtn.setOnAction(e -> { showReset = false; clearStatus(); render(); });

        VBox form = new VBox(10, code, pw1, pw2, go, backBtn);
        form.setPadding(new Insets(16, 0, 4, 0));
        getChildren().addAll(title, blurb, status, form);
    }

    /** Signed-out email verification (shown when the server requires a verified email before sign-in). */
    private void renderVerify() {
        Label title = new Label("Verify Your Email");
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-font-size: 16px;");

        Label blurb = new Label("Open the link in the verification email, or paste the code from it here.");
        blurb.getStyleClass().add("about-mirror-note");
        blurb.setWrapText(true);

        TextField email = styledField("Email address", 280);
        email.setText(pendingEmail);
        Button resend = new Button("Resend Email");
        resend.getStyleClass().add("secondary-button");
        resend.setOnAction(e -> {
            if (trim(email.getText()).isEmpty()) { setStatus("Enter your account email."); return; }
            resend.setDisable(true);
            api.resendVerification(trim(email.getText())).whenComplete((sent, err) -> Platform.runLater(() -> {
                resend.setDisable(false);
                if (err != null) { setStatus(msg(err)); return; }
                setStatus(Boolean.TRUE.equals(sent)
                        ? "If that address needs verifying, a new email is on its way."
                        : "No email went out \u2014 the address may already be verified, or the server has no email service configured. The code still works if you have one.");
            }));
        });

        TextField code = styledField("Code from the email", 280);
        Button verify = new Button("Verify");
        verify.getStyleClass().add("primary-cta-button");
        verify.setMaxWidth(Double.MAX_VALUE);
        verify.setPrefHeight(38);
        verify.setOnAction(e -> {
            if (trim(code.getText()).isEmpty()) { setStatus("Paste the code from the email."); return; }
            verify.setDisable(true);
            api.verifyEmail(trim(code.getText())).whenComplete((v, err) -> Platform.runLater(() -> {
                verify.setDisable(false);
                if (err != null) { setStatus(msg(err)); return; }
                showVerify = false; render();
                setStatus("Email verified. You can sign in now.");
            }));
        });

        Button backBtn = linkButton("\u2190 Back to Sign In");
        backBtn.setOnAction(e -> { showVerify = false; clearStatus(); render(); });

        VBox form = new VBox(10, email, resend, code, verify, backBtn);
        form.setPadding(new Insets(16, 0, 4, 0));
        getChildren().addAll(title, blurb, status, form);
    }

    // ═══════════════════════════════════════════════ SIGNED IN ═════════════

    private void renderSignedIn() {
        AstroSession sess = astro.session();

        // ── Profile header ──
        VBox header = buildProfileHeader(sess);
        getChildren().add(header);

        // ── Email verification banner (only appears while the address is unverified) ──
        getChildren().add(emailBanner());

        // ── Status message ──
        getChildren().add(status);

        // ── Action buttons row ──
        // All five of these are peers (profile/account actions), so they all get the exact same
        // padding and font size now, instead of the bottom row being shrunk down with a smaller
        // font like it was before. A FlowPane rather than a fixed-width HBox row: it wraps onto a
        // second line on a narrower window instead of forcing the column wider than it has room for
        // (which is what a hard minimum width on every button did last time — fixed the buttons
        // looking uneven, but pushed the page sideways instead of down, which is worse).
        final String actionBtnStyle = "-fx-padding: 9 16 9 16; -fx-font-size: 13.5px;";

        Button editBtn     = new Button("Edit Profile");
        editBtn.getStyleClass().add("secondary-button");
        editBtn.setStyle(actionBtnStyle);
        editBtn.setOnAction(e -> editProfileDialog());

        Button pwBtn       = new Button("Change Password");
        pwBtn.getStyleClass().add("button");
        pwBtn.setStyle(actionBtnStyle);
        pwBtn.setOnAction(e -> changePasswordDialog());

        Button emailBtn = new Button("Change Email");
        emailBtn.getStyleClass().add("button");
        emailBtn.setStyle(actionBtnStyle);
        emailBtn.setOnAction(e -> changeEmailDialog());

        Button deleteAcctBtn = new Button("Delete Account");
        deleteAcctBtn.getStyleClass().add("button");
        deleteAcctBtn.setStyle(actionBtnStyle);
        deleteAcctBtn.setOnAction(e -> deleteAccountDialog());

        Button signOutBtn  = new Button("Sign Out");
        signOutBtn.getStyleClass().add("secondary-button");
        signOutBtn.setStyle(actionBtnStyle + " -fx-border-color: rgba(224,90,80,0.45); -fx-text-fill: #e05a50;");
        signOutBtn.setOnAction(e -> {
            setStatus("Signing out\u2026");
            astro.signOut();
            clearStatus();
            onChange.run();
        });

        FlowPane actions = new FlowPane(10, 10, editBtn, pwBtn, emailBtn, deleteAcctBtn, signOutBtn);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(actions, new Insets(12, 0, 8, 0));
        getChildren().add(actions);

        // ── Collapsible sections ──
        getChildren().add(collapsibleSection(
                "Cosmetics \u2014 Capes",
                showCosmetics,
                () -> { showCosmetics = !showCosmetics; render(); },
                cosmeticsSection()));

        getChildren().add(collapsibleSection(
                "Active Sessions",
                showSessions,
                () -> { showSessions = !showSessions; render(); },
                sessionsSection()));

        getChildren().add(collapsibleSection(
                "Player Name",
                showProfiles,
                () -> { showProfiles = !showProfiles; render(); },
                profilesSection()));

        getChildren().add(collapsibleSection(
                "Invite friends",
                showInvite,
                () -> { showInvite = !showInvite; render(); },
                inviteSection(sess)));
    }

    // Was 92 — trimmed down since this banner (plus everything below it: the action buttons and
    // three collapsible sections) was most of what made this card, and the page as a whole, taller
    // than the window.
    private static final double PROFILE_BANNER_H = 68;

    /**
     * Profile card header: a bold orange-to-red cover banner (bled to the card's outer edge, with
     * the Valorant-style slash accents) and the avatar overlapping its lower edge, the way a social
     * profile card reads &mdash; cover photo on top, identity row below.
     */
    private VBox buildProfileHeader(AstroSession sess) {
        // Banner — bleeds past the card's own 24px padding so it reaches the card's real edge.
        Region bannerFill = new Region();
        bannerFill.getStyleClass().add("astro-profile-banner");
        StackPane banner = new StackPane(bannerFill, ValDeco.slashes(0.75));
        banner.getStyleClass().add("astro-profile-banner-wrap");
        banner.setMinHeight(PROFILE_BANNER_H);
        banner.setPrefHeight(PROFILE_BANNER_H);
        banner.setMaxHeight(PROFILE_BANNER_H);
        VBox.setMargin(banner, new Insets(-24, -24, 0, -24));
        Rectangle bannerClip = new Rectangle();
        bannerClip.widthProperty().bind(banner.widthProperty());
        bannerClip.heightProperty().bind(banner.heightProperty());
        banner.setClip(bannerClip);

        // Avatar circle, overlapping the banner's bottom edge
        StackPane avatar = new StackPane();
        avatar.getStyleClass().addAll("astro-avatar", "astro-avatar-overlap");
        String initial = (sess.username != null && !sess.username.isBlank())
                ? sess.username.substring(0, 1).toUpperCase() : "A";
        Label initLabel = new Label(initial);
        initLabel.getStyleClass().add("astro-avatar-initial");
        avatar.getChildren().add(initLabel);

        // Names
        Label uname = new Label(sess.username != null ? sess.username : "Astro User");
        uname.getStyleClass().add("astro-username");
        boolean sameAsName = sess.email == null || sess.email.isBlank()
                || sess.email.equalsIgnoreCase(sess.username);
        Label emailLbl = new Label(sameAsName ? "" : sess.email);
        emailLbl.getStyleClass().add("astro-email");
        emailLbl.setVisible(!sameAsName);
        emailLbl.setManaged(!sameAsName);

        Label badge = new Label("Astro ID");
        badge.getStyleClass().add("astro-badge");

        VBox textCol = new VBox(3, uname, emailLbl, badge);
        textCol.setAlignment(Pos.CENTER_LEFT);

        HBox header = new HBox(14, avatar, textCol);
        header.getStyleClass().add("astro-profile-header");
        header.setAlignment(Pos.CENTER_LEFT);
        // Pulls the whole identity row up so the avatar overlaps the banner, like a cover photo.
        // (Scaled down to match the shorter banner above.)
        VBox.setMargin(header, new Insets(-22, 0, 0, 0));

        VBox wrapper = new VBox(banner, header);
        return wrapper;
    }

    // ─── Collapsible section helper ──────────────────────────────────────

    // ─── Invite friends ────────────────────────────────────────────────────

    private VBox inviteSection(AstroSession sess) {
        VBox box = new VBox(8);
        box.getStyleClass().add("astro-section");

        String username = sess.username != null && !sess.username.isBlank() ? sess.username : "Astro player";

        Label codeTitle = new Label("Your invite code");
        codeTitle.getStyleClass().add("astro-section-label");
        Label codeValue = new Label(ShareCards.inviteCodeFor(username));
        codeValue.setStyle("-fx-font-size: 17px; -fx-font-weight: bold;");

        Label hint = note("Share it anywhere — when a friend signs up with your code, you both earn bonus AP.");
        hint.setWrapText(true);

        Button copyCodeBtn = smallButton("Copy code");
        copyCodeBtn.setOnAction(e -> {
            ShareCards.copyText(codeValue.getText());
            setStatus("Invite code copied.");
        });
        Button copyMsgBtn = smallButton("Copy invite message");
        copyMsgBtn.setOnAction(e -> {
            ShareCards.copyText(ShareCards.inviteMessage(username, codeValue.getText()));
            setStatus("Invite message copied — paste it into Discord, WhatsApp, anywhere.");
        });
        Button waBtn = smallButton("WhatsApp");
        waBtn.setOnAction(e -> ShareCards.openUrl(
                "https://wa.me/?text=" + enc(ShareCards.inviteMessage(username, codeValue.getText()))));
        Button xBtn = smallButton("Post to X");
        xBtn.setOnAction(e -> ShareCards.openUrl(
                "https://twitter.com/intent/tweet?text=" + enc(ShareCards.inviteMessage(username, codeValue.getText()))));

        FlowPane shareRow = new FlowPane(8, 8, copyCodeBtn, copyMsgBtn, waBtn, xBtn);

        Label redeemHint = note("Got a friend's code? Apply it here to claim your bonus.");
        redeemHint.setWrapText(true);
        TextField friendCode = styledField("Friend's invite code", 220);
        Button applyBtn = smallButton("Apply");
        HBox redeemRow = new HBox(8, friendCode, applyBtn);
        redeemRow.setAlignment(Pos.CENTER_LEFT);

        Runnable applyReferral = () -> {
            String code = friendCode.getText() == null ? "" : friendCode.getText().trim();
            if (code.isEmpty()) {
                setStatus("Paste your friend's invite code first.");
                return;
            }
            applyBtn.setDisable(true);
            setStatus("Applying code\u2026");
            api.redeemReferral(code).whenComplete((v, err) -> Platform.runLater(() -> {
                applyBtn.setDisable(false);
                if (err == null) {
                    friendCode.clear();
                    setStatus("Referral applied — welcome bonus unlocked once you start playing.");
                    return;
                }
                Throwable r = err;
                while (r.getCause() != null && r.getCause() != r) r = r.getCause();
                if (r instanceof StoreApi.StoreException se && (se.status == 404 || se.status == 501
                        || "NOT_FOUND".equals(se.code) || "NOT_SUPPORTED".equals(se.code))) {
                    // The referral endpoints are not live on the server yet; keep the code for later.
                    setStatus("Referral rewards aren't switched on yet — keep the code, it will work once they are.");
                } else {
                    setStatus("Couldn't apply that code: " + msg(err));
                }
            }));
        };
        applyBtn.setOnAction(e -> applyReferral.run());
        friendCode.setOnAction(e -> applyReferral.run());

        box.getChildren().addAll(codeTitle, codeValue, hint, shareRow, redeemHint, redeemRow);

        // Prefer the server-issued code and counts when the referral endpoint answers; until it
        // goes live this simply fails and the locally generated code above stays — not an error.
        api.referralInfo().whenComplete((info, err) -> Platform.runLater(() -> {
            if (err == null && info != null) {
                if (info.code != null && !info.code.isBlank()) {
                    codeValue.setText(info.code);
                }
                if (info.invited > 0) {
                    hint.setText("You've invited " + info.invited + " player" + (info.invited == 1 ? "" : "s") + " so far — keep going!");
                }
            }
        }));
        return box;
    }

    private static Button smallButton(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("secondary-button");
        b.setStyle("-fx-padding: 6 12 6 12; -fx-font-size: 12px;");
        return b;
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    private VBox collapsibleSection(String title, boolean expanded, Runnable toggle, Node content) {
        Button toggleBtn = new Button((expanded ? "\u25BE  " : "\u25B8  ") + title);
        toggleBtn.getStyleClass().add("button");
        toggleBtn.setStyle("-fx-padding: 6 14 6 14; -fx-font-size: 12px;");
        toggleBtn.setMaxWidth(Double.MAX_VALUE);
        toggleBtn.setAlignment(Pos.CENTER_LEFT);
        toggleBtn.setOnAction(e -> toggle.run());

        VBox box = new VBox(0, toggleBtn);
        VBox.setMargin(box, new Insets(0, 0, 8, 0));
        if (expanded && content != null) {
            VBox.setMargin(content, new Insets(0, 0, 6, 0));
            box.getChildren().add(content);
        }
        return box;
    }

    // ─── Cosmetics ───────────────────────────────────────────────────────

    private VBox cosmeticsSection() {
        VBox box = new VBox(6);
        box.getStyleClass().add("astro-section");

        Label loading = note("Loading capes\u2026");
        box.getChildren().add(loading);

        api.cosmetics().whenComplete((cos, err) -> Platform.runLater(() -> {
            box.getChildren().remove(loading);
            if (err != null) {
                box.getChildren().add(errNote("Couldn't load cosmetics: " + msg(err)));
                return;
            }
            fillCosmetics(box, cos);
        }));
        return box;
    }

    private void fillCosmetics(VBox box, Cosmetics cos) {
        Label header = new Label("Equipped cape");
        header.getStyleClass().add("astro-section-label");
        box.getChildren().add(header);

        if (cos.equippedCape != null) {
            box.getChildren().add(buildCapeRow(cos.equippedCape, true));
        } else {
            box.getChildren().add(note("No cape equipped."));
        }

        if (!cos.ownedCapes.isEmpty()) {
            Label ownedLabel = new Label("Your capes");
            ownedLabel.getStyleClass().add("astro-section-label");
            VBox.setMargin(ownedLabel, new Insets(10, 0, 0, 0));
            box.getChildren().add(ownedLabel);

            for (StoreApi.Cape c : cos.ownedCapes) {
                boolean equipped = cos.equippedCape != null && cos.equippedCape.id.equals(c.id);
                box.getChildren().add(buildCapeRow(c, equipped));
            }
        } else {
            box.getChildren().add(note("No capes yet — visit the Store page to get one."));
        }
    }

    private HBox buildCapeRow(StoreApi.Cape cape, boolean equipped) {
        // Colour swatch
        StackPane swatch = new StackPane();
        swatch.getStyleClass().add("cape-preview-swatch");
        int h = Math.abs((cape.id != null ? cape.id : "x").hashCode()) % 4;
        String[] colours = {"#8b5cf6","#3d8ab8","#6a48b0","#2e7d52"};
        swatch.setStyle("-fx-background-color: linear-gradient(to bottom, " + colours[h] + ", #0f1923); -fx-background-radius: 0;"
                + " -fx-min-width: 28; -fx-min-height: 28; -fx-max-width: 28; -fx-max-height: 28;");

        Label name = new Label(cape.name != null && !cape.name.isBlank() ? cape.name : StoreApi.prettyName(cape.id));
        name.getStyleClass().add("footer-title");
        HBox.setHgrow(name, Priority.ALWAYS);

        HBox row = new HBox(10, swatch, name);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("cape-row", equipped ? "cape-row-equipped" : "");

        if (!equipped) {
            Button equipBtn = new Button("Equip");
            equipBtn.getStyleClass().add("primary-cta-button");
            equipBtn.setStyle("-fx-padding: 5 12 5 12; -fx-font-size: 11px;");
            equipBtn.setOnAction(e -> api.equip(cape.id).whenComplete((w, err) -> Platform.runLater(() -> {
                if (err != null) setStatus(msg(err));
                else { clearStatus(); render(); onChange.run(); }
            })));
            row.getChildren().add(equipBtn);
        } else {
            Label equippedBadge = new Label("Equipped");
            equippedBadge.getStyleClass().add("cape-equipped-badge");
            Button unequipBtn = new Button("Remove");
            unequipBtn.getStyleClass().add("secondary-button");
            unequipBtn.setStyle("-fx-padding: 4 10 4 10; -fx-font-size: 11px;");
            unequipBtn.setOnAction(e -> api.equip(null).whenComplete((w, err) -> Platform.runLater(() -> {
                if (err != null) setStatus(msg(err));
                else { clearStatus(); render(); onChange.run(); }
            })));
            row.getChildren().addAll(equippedBadge, unequipBtn);
        }
        return row;
    }

    // ─── Sessions ────────────────────────────────────────────────────────

    private VBox sessionsSection() {
        VBox box = new VBox(6);
        box.getStyleClass().add("astro-section");

        Label loading = note("Loading sessions\u2026");
        box.getChildren().add(loading);

        api.sessions().whenComplete((list, err) -> Platform.runLater(() -> {
            box.getChildren().remove(loading);
            if (err != null) { box.getChildren().add(errNote("Couldn't load sessions: " + msg(err))); return; }
            fillSessions(box, list);
        }));
        return box;
    }

    private void fillSessions(VBox box, List<SessionInfo> list) {
        if (list == null || list.isEmpty()) {
            box.getChildren().add(note("No active sessions."));
            return;
        }
        for (SessionInfo si : list) {
            Label device = new Label(si.deviceName + (si.current ? "  \u2022  This device" : ""));
            device.getStyleClass().add("footer-title");
            if (si.current) device.setStyle("-fx-text-fill: #5da8d0;");

            Label used = new Label("Last used " + shortDate(si.lastUsedAt));
            used.getStyleClass().add("profile-tag");

            VBox names = new VBox(2, device, used);
            HBox.setHgrow(names, Priority.ALWAYS);

            HBox row = new HBox(10, names);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("astro-section");
            row.setStyle("-fx-padding: 8 10 8 10; -fx-margin: 0 0 4 0;");

            if (!si.current) {
                Button revokeBtn = new Button("Revoke");
                revokeBtn.getStyleClass().add("secondary-button");
                revokeBtn.setStyle("-fx-padding: 4 10 4 10; -fx-font-size: 11px; "
                        + "-fx-border-color: rgba(224,90,80,0.40); -fx-text-fill: #e05a50;");
                revokeBtn.setOnAction(e -> api.revokeSession(si.id).whenComplete((l, err) -> Platform.runLater(() -> {
                    if (err != null) setStatus(msg(err));
                    else { setStatus("Session revoked."); render(); }
                })));
                row.getChildren().add(revokeBtn);
            }
            box.getChildren().add(row);
        }

        Button logoutAll = new Button("Sign out all other devices");
        logoutAll.getStyleClass().add("secondary-button");
        logoutAll.setStyle("-fx-border-color: rgba(224,90,80,0.40); -fx-text-fill: #e05a50; -fx-margin-top: 6px;");
        VBox.setMargin(logoutAll, new Insets(6, 0, 0, 0));
        logoutAll.setOnAction(e -> api.logoutAllOtherDevices().whenComplete((l, err) -> Platform.runLater(() -> {
            if (err != null) setStatus(msg(err));
            else { setStatus("All other sessions signed out."); render(); }
        })));
        box.getChildren().add(logoutAll);
    }

    // ─── Player name ─────────────────────────────────────────────────────

    /** One Astro account, one name: shows it and lets the player change it. */
    private VBox profilesSection() {
        VBox box = new VBox(6);
        box.getStyleClass().add("astro-section");

        Label blurb = note("Your Astro account plays under one name, on any server that accepts offline-mode players. "
                + "Your cape, rank and credits follow it. Real Minecraft names can't be claimed here \u2014 "
                + "use Microsoft sign-in for those.");
        blurb.setWrapText(true);
        box.getChildren().add(blurb);

        api.me().whenComplete((user, err) -> Platform.runLater(() -> {
            if (err != null) { box.getChildren().add(errNote("Couldn't load your player name: " + msg(err))); return; }
            fillProfiles(box, user);
        }));
        return box;
    }

    private void fillProfiles(VBox box, AstroUser user) {
        LinkedProfile current = null;
        if (user.profiles != null) {
            for (LinkedProfile p : user.profiles) if (p != null && !p.verified) { current = p; break; }
        }
        final LinkedProfile keep = current;

        Label head = new Label(current == null ? "No player name yet" : "Player name");
        head.getStyleClass().add("astro-section-label");
        box.getChildren().add(head);
        if (current != null) {
            Label name = new Label(current.username);
            name.getStyleClass().add("footer-title");
            box.getChildren().add(name);
        }

        Label linkHead = new Label(current == null ? "Choose a name" : "Change name");
        linkHead.getStyleClass().add("astro-section-label");
        VBox.setMargin(linkHead, new Insets(10, 0, 4, 0));
        TextField nameField = styledField("Player name (3-16 letters, numbers, _)", 280);
        Button linkBtn = new Button(current == null ? "Set Name" : "Change Name");
        linkBtn.getStyleClass().add("secondary-button");
        linkBtn.setMaxWidth(Double.MAX_VALUE);
        linkBtn.setOnAction(e -> {
            String n = trim(nameField.getText());
            if (!n.matches("\\w{3,16}")) { setStatus("Names are 3-16 letters, numbers or underscores."); return; }
            linkBtn.setDisable(true);
            setStatus("Setting your name to \u201c" + n + "\u201d\u2026");
            api.linkOffline(n).thenCompose(list -> {
                // One name only: once the new one is linked, release the old one.
                if (keep == null || keep.username.equalsIgnoreCase(n)) return java.util.concurrent.CompletableFuture.completedFuture(list);
                return api.unlink(keep.uuid);
            }).whenComplete((list, ex) -> Platform.runLater(() -> {
                linkBtn.setDisable(false);
                if (ex != null) { setStatus(msg(ex)); return; }
                setStatus("You now play as " + n + ".");
                astro.syncProfiles();
                render(); onChange.run();
            }));
        });
        nameField.setOnAction(e -> linkBtn.fire());
        box.getChildren().addAll(linkHead, nameField, linkBtn);
    }

    // ─── Email verification banner ───────────────────────────────────────

    private VBox emailBanner() {
        VBox box = new VBox(6);
        AstroSession sess = astro.session();
        if (sess != null && sess.emailVerified) return box; // already verified this sign-in: no round trip needed
        api.me().whenComplete((u, err) -> Platform.runLater(() -> {
            if (err != null || u == null || u.emailVerified) return;
            Label l = new Label("Verify your email" + (u.email == null || u.email.isBlank() ? "" : " (" + u.email + ")")
                    + " so you can recover your account if you forget your password.");
            l.getStyleClass().add("about-mirror-note");
            l.setWrapText(true);

            Button resend = new Button("Resend email");
            resend.getStyleClass().add("secondary-button");
            resend.setOnAction(e -> {
                resend.setDisable(true);
                api.resendVerification(u.email).whenComplete((sent, ex) -> Platform.runLater(() -> {
                    resend.setDisable(false);
                    if (ex != null) { setStatus(msg(ex)); return; }
                    setStatus(Boolean.TRUE.equals(sent)
                            ? "Verification email sent \u2014 check your inbox."
                            : "No email went out \u2014 the server has no email service configured, or this address is already verified.");
                }));
            });
            Button enter = new Button("I have a code");
            enter.getStyleClass().add("secondary-button");
            enter.setOnAction(e -> verifyCodeDialog());

            box.getChildren().addAll(l, new HBox(8, resend, enter));
            box.setStyle("-fx-padding: 10 12 10 12; -fx-background-color: rgba(224,170,60,0.10); -fx-background-radius: 0;");
            VBox.setMargin(box, new Insets(10, 0, 0, 0));
        }));
        return box;
    }

    private void verifyCodeDialog() {
        javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog();
        d.setTitle("Verify Email");
        d.setHeaderText("Paste the code from the verification email");
        d.setContentText("Code:");
        d.showAndWait().ifPresent(code -> {
            if (code.isBlank()) return;
            setStatus("Verifying\u2026");
            api.verifyEmail(code.trim()).whenComplete((v, err) -> Platform.runLater(() -> {
                if (err != null) { setStatus(msg(err)); return; }
                AstroSession s = astro.session();
                if (s != null) s.emailVerified = true;
                setStatus("Email verified.");
                render();
            }));
        });
    }

    private void changeEmailDialog() {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("Change Email");
        d.setHeaderText("Use a different email address");
        TextField email = new TextField(); email.setPromptText("New email address");
        PasswordField pw = new PasswordField(); pw.setPromptText("Your password");
        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(10);
        g.addRow(0, new Label("New email"), email);
        g.addRow(1, new Label("Password"), pw);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        d.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            if (trim(email.getText()).isEmpty() || pw.getText().isEmpty()) { setStatus("Enter the new email and your password."); return; }
            setStatus("Changing email\u2026");
            api.changeEmail(pw.getText(), trim(email.getText())).whenComplete((u, err) -> Platform.runLater(() -> {
                if (err != null) { setStatus(msg(err)); return; }
                AstroSession s = astro.session();
                if (s != null) { s.email = u.email; s.emailVerified = false; }
                setStatus(u.mailSent
                        ? "Email changed \u2014 check your new inbox to verify it."
                        : "Email changed, but no verification email went out (the server has no email service configured).");
                render(); onChange.run();
            }));
        });
    }

    // ─── Dialogs ─────────────────────────────────────────────────────────

    private void editProfileDialog() {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("Edit Profile");
        d.setHeaderText("Update your Astro profile");
        TextField display = new TextField();
        display.setPromptText("Display name");
        TextField mc = new TextField();
        mc.setPromptText("Minecraft username (optional)");

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(10);
        g.addRow(0, new Label("Display name"), display);
        g.addRow(1, new Label("Minecraft username"), mc);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        api.me().whenComplete((u, err) -> Platform.runLater(() -> {
            if (u != null) {
                if (u.displayName != null) display.setText(u.displayName);
                if (u.minecraftUsername != null) mc.setText(u.minecraftUsername);
            }
        }));

        d.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            String dn  = display.getText() == null || display.getText().isBlank() ? null : display.getText().trim();
            String mcu = mc.getText() == null || mc.getText().isBlank() ? null : mc.getText().trim();
            setStatus("Saving profile\u2026");
            api.patchMe(dn, mcu).whenComplete((u, err) -> Platform.runLater(() -> {
                setStatus(err != null ? msg(err) : "Profile updated.");
                render(); onChange.run();
            }));
        });
    }

    private void changePasswordDialog() {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("Change Password");
        d.setHeaderText("Set a new password");
        PasswordField cur = new PasswordField(); cur.setPromptText("Current password");
        PasswordField nw  = new PasswordField(); nw.setPromptText("New password (min 8 characters)");

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(10);
        g.addRow(0, new Label("Current password"), cur);
        g.addRow(1, new Label("New password"), nw);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        d.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            if (cur.getText().isBlank() || nw.getText().isBlank()) {
                setStatus("Both password fields are required.");
                return;
            }
            setStatus("Changing password\u2026");
            api.changePassword(cur.getText(), nw.getText()).whenComplete((v, err) -> Platform.runLater(() ->
                    setStatus(err != null ? msg(err) : "Password changed. Other devices were signed out.")));
        });
    }

    private void deleteAccountDialog() {
        javafx.scene.control.Alert confirm = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING);
        confirm.setTitle("Delete Account");
        confirm.setHeaderText("Permanently delete your Astro account?");
        confirm.setContentText(
                "This is irreversible. Your capes, sessions and linked profiles will be deleted.\n\n"
                + "Enter your password to confirm.");
        PasswordField pw = new PasswordField();
        pw.setPromptText("Your password");
        confirm.getDialogPane().setExpandableContent(pw);
        confirm.getDialogPane().setExpanded(true);
        confirm.getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);

        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            if (pw.getText() == null || pw.getText().isBlank()) {
                setStatus("Password is required to delete your account.");
                return;
            }
            setStatus("Deleting account\u2026");
            api.deleteAccount(pw.getText()).whenComplete((v, err) -> Platform.runLater(() -> {
                if (err != null) { setStatus(msg(err)); return; }
                astro.signOut();
                clearStatus();
                onChange.run();
            }));
        });
    }

    // ─── Helpers ─────────────────────────────────────────────────────────

    private static TextField styledField(String prompt, double width) {
        TextField f = new TextField();
        f.setPromptText(prompt);
        f.setPrefWidth(width);
        f.setMaxWidth(Double.MAX_VALUE);
        return f;
    }

    private static PasswordField styledPassword(String prompt, double width) {
        PasswordField f = new PasswordField();
        f.setPromptText(prompt);
        f.setPrefWidth(width);
        f.setMaxWidth(Double.MAX_VALUE);
        return f;
    }

    private static Region spacer() {
        Region g = new Region();
        HBox.setHgrow(g, Priority.ALWAYS);
        return g;
    }

    /** Small inline validation line under a field. kind: ok | bad | wait | null (hides it). */
    private static void showNameHint(Label l, String kind, String text) {
        boolean show = kind != null && text != null;
        l.setVisible(show); l.setManaged(show);
        if (!show) return;
        l.setText(text);
        l.getStyleClass().removeAll("field-hint-ok", "field-hint-bad", "field-hint-wait");
        l.getStyleClass().addAll("field-hint", "field-hint-" + kind);
    }

    private static Label note(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("about-mirror-note");
        l.setWrapText(true);
        return l;
    }

    private static Label errNote(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: #e05a50; -fx-font-size: 11.5px;");
        l.setWrapText(true);
        return l;
    }

    private static String shortDate(String iso) {
        if (iso == null || iso.length() < 10) return "\u2014";
        return iso.substring(0, 10);
    }

    private String deviceName() {
        String os = System.getProperty("os.name", "PC");
        String host = "this device";
        try { host = java.net.InetAddress.getLocalHost().getHostName(); } catch (Exception ignored) { }
        return host + " (" + os + ")";
    }

    private static String trim(String s) { return s == null ? "" : s.trim(); }

    /** The server's error code (e.g. EMAIL_NOT_VERIFIED) hidden inside a CompletionException chain. */
    private static String codeOf(Throwable t) {
        for (Throwable r = t; r != null; r = r.getCause()) {
            if (r instanceof StoreApi.StoreException se) return se.code;
            if (r.getCause() == r) break;
        }
        return "";
    }

    /** Small grey text-only button used for secondary navigation. */
    private static Button linkButton(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("button");
        b.setStyle("-fx-padding: 6 14 6 14; -fx-font-size: 12px;");
        return b;
    }

    private void setStatus(String t) {
        status.setText(t == null ? "" : t);
        boolean show = t != null && !t.isEmpty();
        status.setVisible(show);
        status.setManaged(show);
    }

    private void clearStatus() { setStatus(""); }

    private static String msg(Throwable t) {
        Throwable r = t;
        while (r.getCause() != null && r.getCause() != r) r = r.getCause();
        return r.getMessage() != null && !r.getMessage().isBlank() ? r.getMessage() : "Something went wrong. Please try again.";
    }
}
