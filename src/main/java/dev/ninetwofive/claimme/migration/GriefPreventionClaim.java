package dev.ninetwofive.claimme.migration;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One top-level GriefPrevention claim, as read from its data file.
 *
 * @param id        GriefPrevention's claim id
 * @param worldName the world's name
 * @param minX      smallest block X, inclusive
 * @param minZ      smallest block Z, inclusive
 * @param maxX      largest block X, inclusive
 * @param maxZ      largest block Z, inclusive
 * @param ownerId   the owner, or {@code null} for an administrative claim
 * @param trusted   players trusted in any way (build, containers, access or manager)
 */
public record GriefPreventionClaim(long id, @NotNull String worldName, int minX, int minZ, int maxX, int maxZ,
                                   @Nullable UUID ownerId, @NotNull Set<UUID> trusted) {

    /**
     * Validates the record and orders the corners.
     */
    public GriefPreventionClaim {
        Objects.requireNonNull(worldName, "worldName");
        trusted = Set.copyOf(trusted);
        if (minX > maxX) {
            int swap = minX;
            minX = maxX;
            maxX = swap;
        }
        if (minZ > maxZ) {
            int swap = minZ;
            minZ = maxZ;
            maxZ = swap;
        }
    }

    /**
     * Returns whether this is an administrative claim, which has no owner.
     *
     * @return {@code true} for admin claims
     */
    public boolean isAdminClaim() {
        return ownerId == null;
    }

    /** @return smallest chunk X the claim touches */
    public int minChunkX() {
        return minX >> 4;
    }

    /** @return smallest chunk Z the claim touches */
    public int minChunkZ() {
        return minZ >> 4;
    }

    /** @return largest chunk X the claim touches */
    public int maxChunkX() {
        return maxX >> 4;
    }

    /** @return largest chunk Z the claim touches */
    public int maxChunkZ() {
        return maxZ >> 4;
    }

    /**
     * Returns how many chunks the claim touches. ClaimMe claims whole chunks, so a GriefPrevention claim
     * becomes every chunk its rectangle overlaps.
     *
     * @return the chunk count
     */
    public long chunkCount() {
        return ((long) maxChunkX() - minChunkX() + 1) * ((long) maxChunkZ() - minChunkZ() + 1);
    }
}
