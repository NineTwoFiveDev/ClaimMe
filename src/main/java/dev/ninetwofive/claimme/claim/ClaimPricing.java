package dev.ninetwofive.claimme.claim;

import dev.ninetwofive.claimme.model.Claim;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What claiming costs. {@link ClaimService} asks this before and after it claims a chunk, and when chunks
 * are given up. ClaimMe Lite uses {@link #FREE}; ClaimMe Premium charges through NineTwoFiveBanking.
 */
public interface ClaimPricing {

    /** Claiming is free and nothing is refunded. */
    ClaimPricing FREE = new ClaimPricing() {
        @Override
        public @Nullable ActionResult checkAffordable(@NotNull Player player) {
            return null;
        }

        @Override
        public @Nullable ActionResult chargeForChunk(@NotNull Player player) {
            return null;
        }

        @Override
        public void refund(@NotNull Player actor, @NotNull Claim claim, int chunks) {
        }
    };

    /**
     * Checks, before anything changes, that a player can pay for one more chunk.
     *
     * @param player the player claiming
     * @return {@code null} if they can, otherwise the failure to show them
     */
    @Nullable ActionResult checkAffordable(@NotNull Player player);

    /**
     * Charges a player for the chunk they just claimed, and tells them what they paid.
     *
     * @param player the player claiming
     * @return {@code null} if paid; otherwise the failure to show them, and the claim is undone
     */
    @Nullable ActionResult chargeForChunk(@NotNull Player player);

    /**
     * Pays a claim's owner back for chunks given up. Admin claims are never refunded.
     *
     * @param actor  the player who unclaimed or deleted
     * @param claim  the claim
     * @param chunks how many chunks were given up
     */
    void refund(@NotNull Player actor, @NotNull Claim claim, int chunks);
}
