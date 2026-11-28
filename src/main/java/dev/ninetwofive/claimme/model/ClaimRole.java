package dev.ninetwofive.claimme.model;

import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A player's standing in a claim, from most to least privileged.
 *
 * <ul>
 *   <li>{@link #OWNER}: full control, including trust and settings. Exactly one per claim.</li>
 *   <li>{@link #TRUSTED}: may build, break, open containers and interact, but not manage the claim.</li>
 *   <li>{@link #VISITOR}: everyone else. What they may do is decided by the claim's visitor flags.</li>
 * </ul>
 */
public enum ClaimRole {

    /** The claim's owner. */
    OWNER,

    /** A player the owner has trusted. */
    TRUSTED,

    /** Any player without a role. */
    VISITOR;

    /**
     * Returns whether this role is at least as privileged as {@code other}.
     *
     * @param other the role to compare with
     * @return {@code true} if this role ranks the same or higher
     */
    public boolean isAtLeast(@NotNull ClaimRole other) {
        return ordinal() <= other.ordinal();
    }

    /**
     * Returns the lower-case key used in storage and messages, for example {@code trusted}.
     *
     * @return the key
     */
    public @NotNull String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Parses a role from its key, ignoring case.
     *
     * @param key the key
     * @return the role, or empty if unknown
     */
    public static @NotNull Optional<ClaimRole> fromKey(@NotNull String key) {
        for (ClaimRole role : values()) {
            if (role.name().equalsIgnoreCase(key)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
