package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.model.Claim;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Checks shared by menus that act on one claim, which may be deleted or unclaimed while the menu is open.
 */
final class MenuGuards {

    private MenuGuards() {
    }

    /**
     * Returns whether the claim is still registered. If not, tells the viewer.
     *
     * @param context shared services
     * @param viewer  the player
     * @param claim   the claim
     * @return {@code true} if the claim still exists
     */
    static boolean stillExists(@NotNull MenuContext context, @NotNull Player viewer, @NotNull Claim claim) {
        if (context.claims().cache().getById(claim.id()).orElse(null) == claim) {
            return true;
        }
        context.messages().send(viewer, "gui.common.claim-gone");
        return false;
    }
}
