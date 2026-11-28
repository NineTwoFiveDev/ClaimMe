package dev.ninetwofive.claimme.util;

import org.jetbrains.annotations.NotNull;

/**
 * The server software family ClaimMe is running on, detected once at class-load time.
 *
 * <p>Paper, Purpur, Pufferfish and other Paper forks all report {@link #PAPER}: they share the
 * single-main-thread model. Folia (and its forks) report {@link #FOLIA}, where the world is split
 * into independently ticking regions and the Bukkit scheduler is unavailable.</p>
 */
public enum ServerPlatform {

    /** Paper or a Paper fork with a single main server thread. */
    PAPER("Paper"),

    /** Folia or a Folia fork with regionised multithreading. */
    FOLIA("Folia");

    /** A class that only exists on Folia's regionised server implementation. */
    private static final String FOLIA_MARKER_CLASS = "io.papermc.paper.threadedregions.RegionizedServer";

    private static final ServerPlatform CURRENT = detect();

    private final String displayName;

    ServerPlatform(@NotNull String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns the platform this JVM is running on.
     *
     * @return the detected platform, never {@code null}
     */
    public static @NotNull ServerPlatform current() {
        return CURRENT;
    }

    /**
     * Returns a human-readable name for logs and the {@code /claimadmin version} output.
     *
     * @return the display name
     */
    public @NotNull String displayName() {
        return displayName;
    }

    private static ServerPlatform detect() {
        try {
            Class.forName(FOLIA_MARKER_CLASS, false, ServerPlatform.class.getClassLoader());
            return FOLIA;
        } catch (ClassNotFoundException ignored) {
            return PAPER;
        }
    }
}
