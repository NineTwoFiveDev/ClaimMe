package dev.ninetwofive.claimme.claim;

import java.util.Locale;
import java.util.OptionalInt;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.Permissible;
import org.jetbrains.annotations.NotNull;

/**
 * How many chunks and claims a player may have.
 *
 * <p>Chunks: {@code starting-chunks} plus {@code chunks-per-interval} for every full {@code earn-interval-minutes} played, capped
 * at {@code max-chunks-per-player}. A fixed allowance replaces the whole calculation: with NineTwoFivePermissions,
 * meta {@code claimme.chunks}, then {@code claimme.chunks.unlimited}, then the highest {@code claimme.chunks.<n>} it
 * grants; otherwise the highest {@code claimme.chunks.<n>} Bukkit permission. Claims work the same way with
 * {@code claimme.claims}, over {@code max-claims-per-player}. A limit of 0 means unlimited.</p>
 */
public final class ClaimLimits {

    /** Value meaning "no limit". */
    public static final int UNLIMITED = Integer.MAX_VALUE;

    /** Server ticks in one hour at 20 TPS, the unit of {@code Statistic.PLAY_ONE_MINUTE}. */
    public static final long TICKS_PER_MINUTE = 1_200L;

    /** Limit key for the chunk allowance: meta {@code claimme.chunks} or permission {@code claimme.chunks.<n>}. */
    public static final String CHUNK_KEY = "claimme.chunks";
    /** Limit key for the claim count: meta {@code claimme.claims} or permission {@code claimme.claims.<n>}. */
    public static final String CLAIM_KEY = "claimme.claims";

    private static final String CHUNK_PERMISSION_PREFIX = CHUNK_KEY + ".";
    private static final String CLAIM_PERMISSION_PREFIX = CLAIM_KEY + ".";

    private ClaimLimits() {
    }

    /**
     * Computes the chunk allowance.
     *
     * @param startingChunks     chunks every player starts with
     * @param chunksPerInterval  chunks earned per interval played
     * @param intervalMinutes    minutes of play per interval; values below 1 are treated as 1
     * @param playTicks          the player's play time in ticks
     * @param maxChunks          the cap, 0 for none
     * @param permissionOverride a {@code claimme.chunks.<n>} value, if the player has one
     * @return the allowance, or {@link #UNLIMITED}
     */
    public static int maxChunks(int startingChunks, int chunksPerInterval, int intervalMinutes, long playTicks,
                                int maxChunks,
                                @NotNull OptionalInt permissionOverride) {
        if (permissionOverride.isPresent()) {
            return permissionOverride.getAsInt() <= 0 ? UNLIMITED : permissionOverride.getAsInt();
        }
        long intervals = Math.max(0L, playTicks) / (Math.max(1, intervalMinutes) * TICKS_PER_MINUTE);
        long earned = saturatingAdd(Math.max(0, startingChunks),
                saturatingMultiply(intervals, Math.max(0, chunksPerInterval)));
        long capped = maxChunks <= 0 ? earned : Math.min(earned, maxChunks);
        return (int) Math.min(capped, Integer.MAX_VALUE - 1L);
    }

    private static long saturatingMultiply(long a, long b) {
        long high = Math.multiplyHigh(a, b);
        long low = a * b;
        return (high == 0 && low >= 0) ? low : Long.MAX_VALUE;
    }

    private static long saturatingAdd(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }

    /**
     * Computes the claim-count allowance.
     *
     * @param maxClaims          the configured cap, 0 for none
     * @param permissionOverride a {@code claimme.claims.<n>} value, if the player has one
     * @return the allowance, or {@link #UNLIMITED}
     */
    public static int maxClaims(int maxClaims, @NotNull OptionalInt permissionOverride) {
        int value = permissionOverride.orElse(maxClaims);
        return value <= 0 ? UNLIMITED : value;
    }

    /**
     * Returns the player's fixed chunk allowance: from NineTwoFivePermissions when it sets one (meta
     * {@code claimme.chunks} or a node), otherwise the highest {@code claimme.chunks.<n>} Bukkit permission.
     *
     * @param player the player
     * @return the value, 0 for unlimited, if any
     */
    public static @NotNull OptionalInt chunkOverride(@NotNull Player player) {
        OptionalInt fromPermissions = PermissionsLimits.override(player, CHUNK_KEY);
        return fromPermissions.isPresent() ? fromPermissions : chunkPermission(player);
    }

    /**
     * Returns the player's claim-count override: from NineTwoFivePermissions when it sets one (meta
     * {@code claimme.claims} or a node), otherwise the highest {@code claimme.claims.<n>} Bukkit permission.
     *
     * @param player the player
     * @return the value, 0 for unlimited, if any
     */
    public static @NotNull OptionalInt claimOverride(@NotNull Player player) {
        OptionalInt fromPermissions = PermissionsLimits.override(player, CLAIM_KEY);
        return fromPermissions.isPresent() ? fromPermissions : claimPermission(player);
    }

    /**
     * Returns the highest {@code claimme.chunks.<n>} the player has.
     *
     * @param permissible the player
     * @return the value, if any
     */
    public static @NotNull OptionalInt chunkPermission(@NotNull Permissible permissible) {
        return numericPermission(permissible, CHUNK_PERMISSION_PREFIX);
    }

    /**
     * Returns the highest {@code claimme.claims.<n>} the player has.
     *
     * @param permissible the player
     * @return the value, if any
     */
    public static @NotNull OptionalInt claimPermission(@NotNull Permissible permissible) {
        return numericPermission(permissible, CLAIM_PERMISSION_PREFIX);
    }

    private static @NotNull OptionalInt numericPermission(@NotNull Permissible permissible, @NotNull String prefix) {
        int best = Integer.MIN_VALUE;
        for (PermissionAttachmentInfo info : permissible.getEffectivePermissions()) {
            String permission = info.getPermission().toLowerCase(Locale.ROOT);
            if (!info.getValue() || !permission.startsWith(prefix)) {
                continue;
            }
            try {
                best = Math.max(best, Integer.parseInt(permission.substring(prefix.length())));
            } catch (NumberFormatException ignored) {
                // Not a number, for example claimme.chunks.*: ignore it.
            }
        }
        return best == Integer.MIN_VALUE ? OptionalInt.empty() : OptionalInt.of(best);
    }

    /**
     * Formats a limit for messages.
     *
     * @param limit the limit
     * @return the number, or the infinity sign for {@link #UNLIMITED}
     */
    public static @NotNull String format(int limit) {
        return limit == UNLIMITED ? "∞" : Integer.toString(limit);
    }
}
