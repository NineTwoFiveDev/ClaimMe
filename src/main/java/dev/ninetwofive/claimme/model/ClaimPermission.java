package dev.ninetwofive.claimme.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Something a player may try to do inside a claim. The protection listeners map each Bukkit event to one
 * of these and ask {@link Claim#hasPermission(java.util.UUID, ClaimPermission)}.
 */
public enum ClaimPermission {

    /** Place or break blocks, fill or empty buckets. */
    BUILD(null),

    /** Open chests, barrels, furnaces, hoppers, shulker boxes and other containers. */
    CONTAINERS(ClaimFlag.VISITOR_CONTAINERS),

    /** Use doors, trapdoors, buttons, levers, pressure plates, item frames and armour stands. */
    INTERACT(ClaimFlag.VISITOR_INTERACT),

    /** Hurt tamed animals, villagers, golems and other non-hostile entities. */
    DAMAGE_ENTITIES(ClaimFlag.VISITOR_PET_DAMAGE),

    /** Trade with villagers and wandering traders. */
    TRADE(ClaimFlag.VILLAGER_TRADING),

    /** Change flags, trust players, rename, add or remove chunks. Owner only. */
    MANAGE(null);

    private final @Nullable ClaimFlag visitorFlag;

    ClaimPermission(@Nullable ClaimFlag visitorFlag) {
        this.visitorFlag = visitorFlag;
    }

    /**
     * Returns the flag that grants this permission to visitors, if any.
     *
     * @return the visitor flag, or {@code null} if visitors can never have this permission
     */
    public @Nullable ClaimFlag visitorFlag() {
        return visitorFlag;
    }

    /**
     * Returns whether a role has this permission, given the claim's flag mask.
     *
     * @param role     the player's role
     * @param flagMask the claim's flags
     * @return {@code true} if allowed
     */
    public boolean isGranted(@NotNull ClaimRole role, int flagMask) {
        return switch (role) {
            case OWNER -> true;
            case TRUSTED -> this != MANAGE;
            case VISITOR -> visitorFlag != null && visitorFlag.isSetIn(flagMask);
        };
    }
}
