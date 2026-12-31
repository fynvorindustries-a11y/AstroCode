package com.astrolauncher.ui;

import com.astrolauncher.model.LauncherSettings;

import java.util.List;

/**
 * Home hero theme packs: a background artwork plus the two accent colours that
 * tint the hero title gradient, the pointer glow and the Launch button.
 *
 * <p>Owner-supplied artworks live at {@code /images/themes/theme1.jpg}
 * through {@code theme10.jpg} — drop a new image in with the next free
 * number and add one line here to ship a new pack. The remaining
 * packs reuse the bundled card-background art.
 */
public final class HomeThemes {

    private HomeThemes() {}

    /** One selectable Home background. {@code image} is a classpath path. */
    public record Pack(String id, String name, String image, String accent, String accent2) {}

    public static final List<Pack> PACKS = List.of(
            new Pack("theme1", "Sunset Castle", "/images/themes/theme1.jpg", "#f59e0b", "#f97316"),
            new Pack("theme2", "Sakura Dusk", "/images/themes/theme2.jpg", "#ec4899", "#a855f7"),
            new Pack("theme3", "Axolotl Reef", "/images/themes/theme3.jpg", "#22d3ee", "#f472b6"),
            new Pack("theme4", "Mushroom Moonlight", "/images/themes/theme4.jpg", "#a855f7", "#6366f1"),
            new Pack("theme5", "Star Voyager", "/images/themes/theme5.jpg", "#818cf8", "#c084fc"),
            new Pack("theme6", "Emerald Falls", "/images/themes/theme6.jpg", "#4ade80", "#2dd4bf"),
            new Pack("theme7", "Lantern Cabin", "/images/themes/theme7.jpg", "#f59e0b", "#818cf8"),
            new Pack("theme8", "Crimson Dusk", "/images/themes/theme8.jpg", "#ef4444", "#f97316"),
            new Pack("theme9", "Nether Fortress", "/images/themes/theme9.jpg", "#dc2626", "#9333ea"),
            new Pack("theme10", "Heavenly Cherry", "/images/themes/theme10.jpg", "#f9a8d4", "#fbbf24"),
            new Pack("castle-daybreak", "Castle Daybreak", "/images/themes/castle-daybreak.jpg", "#f59e0b", "#ef4444"),
            new Pack("dragon-moon", "Dragon Moon", "/images/themes/dragon-moon.jpg", "#2dd4bf", "#6366f1"),
            new Pack("skyward-explorer", "Skyward Explorer", "/images/themes/skyward-explorer.jpg", "#38bdf8", "#34d399"),
            new Pack("sakura-shrine", "Sakura Shrine", "/images/themes/sakura-shrine.jpg", "#f9a8d4", "#f472b6"),
            new Pack("forest-spirit", "Forest Spirit", "/images/themes/forest-spirit.jpg", "#4ade80", "#2dd4bf"),
            new Pack("midnight-window", "Midnight Window", "/images/themes/midnight-window.jpg", "#818cf8", "#c084fc"),
            new Pack("astro-original", "Astro Original", "/images/hero-background.jpg", "#a06bff", "#e05cf0"));

    public static final Pack DEFAULT = PACKS.get(0);

    /** The pack the player picked in Settings (or the default first pack). */
    public static Pack selected(LauncherSettings settings) {
        if (settings != null && settings.homeTheme != null) {
            for (Pack p : PACKS) {
                if (p.id().equals(settings.homeTheme)) return p;
            }
        }
        return DEFAULT;
    }
}
