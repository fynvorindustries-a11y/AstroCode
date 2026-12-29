package com.astrolauncher.ui.kit;

import com.astrolauncher.discord.DiscordPresenceConfig;
import com.astrolauncher.logging.AppLogger;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.Locale;

import javax.imageio.ImageIO;

/**
 * One-click sharing helpers: a PNG "rank card" players can post anywhere, invite codes/messages
 * for bringing friends in, and guarded browser/file/clipboard actions shared by the pages.
 * Everything here is best-effort — failures are logged and reported to the caller as {@code false}
 * or an exception only where the caller can show something useful; sharing must never break the page.
 */
public final class ShareCards {

    private static final String TAG = "ShareCards";
    private static final NumberFormat NUM = NumberFormat.getIntegerInstance(Locale.US);

    /** Where players download the launcher (same releases page the Discord button uses). */
    public static final String DOWNLOAD_URL = DiscordPresenceConfig.BUTTON_URL;

    private ShareCards() {
    }

    // ------------------------------------------------------------------ invite codes

    /**
     * The player's personal invite code. Deterministic from the username for now; when the server
     * issues codes (GET /me/referral) pages prefer that value and fall back to this.
     */
    public static String inviteCodeFor(String username) {
        String base = username == null ? "" : username.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (base.length() > 12) {
            base = base.substring(0, 12);
        }
        return "ASTRO-" + (base.isEmpty() ? "PLAYER" : base);
    }

    /** A ready-to-paste invite message for Discord, WhatsApp, X, anywhere. */
    public static String inviteMessage(String username, String code) {
        String who = username == null || username.isBlank() ? "I" : username;
        return "Play Minecraft with me on Astro Launcher — one-click mods and modpacks, capes, ranks and "
                + "events, all free.\nDownload: " + DOWNLOAD_URL
                + "\nUse my invite code " + code + " when you sign up"
                + (username == null || username.isBlank() ? "!" : " — thanks, " + who + "!");
    }

    /** Caption to paste next to a rank card image. */
    public static String rankCaption(String username, String rankLabel, long ap) {
        String who = username == null || username.isBlank() ? "I am" : username + " is";
        return who + " " + rankLabel + " on Astro Launcher (" + NUM.format(ap) + " AP)! "
                + "Play Minecraft with me: " + DOWNLOAD_URL;
    }

    // ------------------------------------------------------------------ rank card image

    /**
     * Draws a 1200×630 rank card (dark Astro styling, tier accent colour, progress bar) and saves
     * it under {@code ~/Pictures/AstroLauncher/}. Safe to call off the FX thread: pure AWT drawing.
     */
    public static Path writeRankCard(String username, String rankLabel, String accentCss,
                                     long ap, double progress, String nextText) throws IOException {
        final int w = 1200;
        final int h = 630;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            Color accent = parseAccent(accentCss);
            Color bg1 = new Color(23, 18, 49);
            Color bg2 = new Color(10, 7, 22);
            g.setPaint(new GradientPaint(0, 0, bg1, w, h, bg2));
            g.fillRect(0, 0, w, h);

            // Soft accent glow in the top-right corner.
            for (int i = 6; i >= 1; i--) {
                Color glow = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 10);
                g.setColor(glow);
                int d = 140 * i;
                g.fillOval(w - 260 - d / 2, -180 - d / 2, d, d);
            }

            int left = 76;

            g.setColor(accent);
            g.setFont(new Font("Segoe UI", Font.BOLD, 30));
            g.drawString("A S T R O   L A U N C H E R", left, 92);

            String who = username == null || username.isBlank() ? "Astro player" : username;
            g.setColor(new Color(233, 228, 255));
            g.setFont(new Font("Segoe UI", Font.PLAIN, 42));
            g.drawString(who, left, 168);

            g.setColor(accent);
            g.setFont(new Font("Segoe UI", Font.BOLD, 96));
            g.drawString(rankLabel == null || rankLabel.isBlank() ? "Astro Player" : rankLabel, left, 288);

            g.setColor(Color.WHITE);
            g.setFont(new Font("Segoe UI", Font.BOLD, 56));
            g.drawString(NUM.format(ap) + " AP", left, 372);

            // Progress bar toward the next rank.
            int barX = left;
            int barY = 408;
            int barW = 720;
            int barH = 20;
            g.setColor(new Color(255, 255, 255, 38));
            g.fill(new RoundRectangle2D.Double(barX, barY, barW, barH, barH / 2.0, barH / 2.0));
            double p = Math.max(0.0, Math.min(1.0, progress));
            if (p > 0) {
                g.setColor(accent);
                g.fill(new RoundRectangle2D.Double(barX, barY, Math.max(barH, barW * p), barH, barH / 2.0, barH / 2.0));
            }
            if (nextText != null && !nextText.isBlank()) {
                g.setColor(new Color(168, 158, 214));
                g.setFont(new Font("Segoe UI", Font.PLAIN, 30));
                g.drawString(nextText, left, 478);
            }

            g.setColor(new Color(143, 134, 184));
            g.setFont(new Font("Segoe UI", Font.PLAIN, 25));
            g.drawString("Download Astro Launcher free: " + DOWNLOAD_URL.replace("https://", ""), left, 566);

            // Border.
            g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 170));
            g.setStroke(new BasicStroke(3));
            g.draw(new RoundRectangle2D.Double(6, 6, w - 12, h - 12, 36, 36));
        } finally {
            g.dispose();
        }

        Path dir = Path.of(System.getProperty("user.home", "."), "Pictures", "AstroLauncher");
        Files.createDirectories(dir);
        String safe = whoName(username).replaceAll("[^A-Za-z0-9_.-]", "_");
        Path out = dir.resolve("rank-card-" + safe + ".png");
        if (!ImageIO.write(img, "png", out.toFile())) {
            throw new IOException("No PNG writer available");
        }
        return out;
    }

    private static String whoName(String username) {
        return username == null || username.isBlank() ? "player" : username.trim();
    }

    private static Color parseAccent(String css) {
        try {
            return Color.decode(css != null && css.startsWith("#") ? css : "#8b7cf0");
        } catch (Exception e) {
            return new Color(0x8b, 0x7c, 0xf0);
        }
    }

    // ------------------------------------------------------------------ shell actions

    /** Copies text to the system clipboard. Call on the FX application thread. */
    public static boolean copyText(String text) {
        try {
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(text);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            return true;
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Clipboard unavailable: " + t.getMessage());
            return false;
        }
    }

    /** Opens a URL in the default browser; false when the desktop/browser is unavailable. */
    public static boolean openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return true;
            }
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Could not open browser for " + url + ": " + t.getMessage());
        }
        return false;
    }

    /** Opens a file (e.g. the rank card PNG) with its default viewer; false when unavailable. */
    public static boolean openFile(Path path) {
        try {
            File f = path.toFile();
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN) && f.isFile()) {
                Desktop.getDesktop().open(f);
                return true;
            }
        } catch (Throwable t) {
            AppLogger.get().warn(TAG, "Could not open " + path + ": " + t.getMessage());
        }
        return false;
    }
}
