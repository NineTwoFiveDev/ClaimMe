package dev.ninetwofive.claimme.protection;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimPermission;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The protection decisions, as pure functions of claims and players. No Bukkit types, so every rule is
 * unit-tested directly. Listeners translate events into these calls.
 *
 * <p>A {@code null} claim means wilderness, where ClaimMe never interferes.</p>
 */
public final class ProtectionRules {

    private ProtectionRules() {
    }

    /**
     * Returns whether a player may perform an action in a claim.
     *
     * @param claim      the claim at the target, or {@code null} for wilderness
     * @param playerId   the acting player
     * @param permission the action
     * @return {@code true} if allowed
     */
    public static boolean isAllowed(@Nullable Claim claim, @NotNull UUID playerId, @NotNull ClaimPermission permission) {
        return claim == null || claim.hasPermission(playerId, permission);
    }

    /**
     * Returns whether something may cross from one place into another: a piston pushing or pulling a block,
     * water or lava flowing, a dispenser placing, or a tree growing.
     *
     * <p>Crossing is always allowed into wilderness, within one claim, and between two claims with the same
     * owner. Otherwise the target claim's {@code flag} decides; {@code null} means it is never allowed.</p>
     *
     * @param source the claim where the movement starts, or {@code null}
     * @param target the claim where it ends, or {@code null}
     * @param flag   the flag that lets outsiders in, or {@code null} if none does
     * @return {@code true} if allowed
     */
    public static boolean isCrossingAllowed(@Nullable Claim source, @Nullable Claim target, @Nullable ClaimFlag flag) {
        if (target == null || target == source) {
            return true;
        }
        if (source != null && source.ownerId().equals(target.ownerId())) {
            return true;
        }
        return flag != null && target.flag(flag);
    }

    /**
     * Returns whether an explosion may destroy blocks or hurt protected entities in a claim.
     *
     * @param claim the claim at the block, or {@code null}
     * @param force {@code protection.force-explosion-protection}: protect every claim regardless of its flag
     * @return {@code true} if allowed
     */
    public static boolean isExplosionAllowed(@Nullable Claim claim, boolean force) {
        return claim == null || (!force && claim.flag(ClaimFlag.EXPLOSIONS));
    }

    /**
     * Returns whether an explosion set off by a mob (a creeper, wither, ghast fireball and the like) may
     * destroy blocks in a claim. Players read such a blast as mob griefing, so it needs both the
     * {@link ClaimFlag#EXPLOSIONS explosions} and {@link ClaimFlag#MOB_GRIEFING mob griefing} flags on.
     *
     * @param claim the claim at the block, or {@code null}
     * @param force {@code protection.force-explosion-protection}
     * @return {@code true} if allowed
     */
    public static boolean isMobExplosionAllowed(@Nullable Claim claim, boolean force) {
        return isExplosionAllowed(claim, force) && isNaturalEventAllowed(claim, ClaimFlag.MOB_GRIEFING);
    }

    /**
     * Returns whether one player may hurt another. Both players' positions count, so nobody can shoot into
     * or out of a no-PvP claim.
     *
     * @param attackerClaim the claim at the attacker, or {@code null}
     * @param victimClaim   the claim at the victim, or {@code null}
     * @return {@code true} if allowed
     */
    public static boolean isPvpAllowed(@Nullable Claim attackerClaim, @Nullable Claim victimClaim) {
        return (attackerClaim == null || attackerClaim.flag(ClaimFlag.PVP))
                && (victimClaim == null || victimClaim.flag(ClaimFlag.PVP));
    }

    /**
     * Returns whether a flag-controlled natural event may happen in a claim, such as fire spreading or mobs
     * spawning.
     *
     * @param claim the claim, or {@code null}
     * @param flag  the controlling flag
     * @return {@code true} if allowed
     */
    public static boolean isNaturalEventAllowed(@Nullable Claim claim, @NotNull ClaimFlag flag) {
        return claim == null || claim.flag(flag);
    }
}
