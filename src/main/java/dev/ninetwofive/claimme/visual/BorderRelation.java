package dev.ninetwofive.claimme.visual;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * How the viewing player relates to a claim, which picks the colour its border is drawn in.
 */
public enum BorderRelation {

    /** The viewer owns the claim. */
    OWN,

    /** The viewer is trusted in the claim. */
    TRUSTED,

    /** Someone else's claim. */
    OTHER,

    /** A server-protected admin claim. */
    ADMIN;

    /**
     * Returns the viewer's relation to a claim.
     *
     * @param claim  the claim
     * @param viewer the viewing player
     * @return the relation
     */
    public static @NotNull BorderRelation of(@NotNull Claim claim, @NotNull UUID viewer) {
        if (claim.isAdminClaim()) {
            return ADMIN;
        }
        ClaimRole role = claim.roleOf(viewer);
        return switch (role) {
            case OWNER -> OWN;
            case TRUSTED -> TRUSTED;
            case VISITOR -> OTHER;
        };
    }
}
