package com.astrolauncher;

/**
 * The real entry point of the packaged app (jpackage's main class).
 *
 * <p>It must NOT extend {@code javafx.application.Application}: when JavaFX is shipped as ordinary jars (as in the
 * installed app), Java refuses to start an Application subclass directly and the app silently never opens
 * ("JavaFX runtime components are missing"). A plain class that hands over to the real launcher avoids that.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        AstroLauncherApplication.main(args);
    }
}
