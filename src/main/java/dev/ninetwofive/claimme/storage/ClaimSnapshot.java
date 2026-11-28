package dev.ninetwofive.claimme.storage;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * An immutable copy of a {@link Claim}, taken at one moment so the database thread writes a consistent
 * picture even while players keep changing the live claim.
 *
 * @param id         claim id
 * @param ownerId    owner
 * @param worldId    world
 * @param name       display name
 * @param flagMask   flag bits
 * @param adminClaim admin claim marker
 * @param createdAt  creation time
 * @param chunks     the claim's chunks; empty when {@code chunksChanged} is {@code false}, since they are
 *                   not written then
 * @param members    trusted players and their roles, excluding the owner
 * @param upkeepPaidAt      when upkeep was last settled, epoch millis, or {@code 0}
 * @param upkeepUnpaidSince since when upkeep has been unpaid, epoch millis, or {@code 0}
 * @param chunksChanged     whether the chunk rows must be rewritten; {@code false} when only the claim's
 *                          own fields or members changed
 */
public record ClaimSnapshot(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                            int flagMask, boolean adminClaim, @NotNull Instant createdAt,
                            @NotNull Set<ClaimChunk> chunks, @NotNull Map<UUID, ClaimRole> members,
                            long upkeepPaidAt, long upkeepUnpaidSince, boolean chunksChanged) {

    /**
     * Creates a snapshot whose chunk rows are always written.
     *
     * @param id                claim id
     * @param ownerId           owner
     * @param worldId           world
     * @param name              display name
     * @param flagMask          flag bits
     * @param adminClaim        admin claim marker
     * @param createdAt         creation time
     * @param chunks            the claim's chunks
     * @param members           trusted players and their roles
     * @param upkeepPaidAt      when upkeep was last settled, or {@code 0}
     * @param upkeepUnpaidSince since when upkeep has been unpaid, or {@code 0}
     */
    public ClaimSnapshot(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                         int flagMask, boolean adminClaim, @NotNull Instant createdAt,
                         @NotNull Set<ClaimChunk> chunks, @NotNull Map<UUID, ClaimRole> members,
                         long upkeepPaidAt, long upkeepUnpaidSince) {
        this(id, ownerId, worldId, name, flagMask, adminClaim, createdAt, chunks, members, upkeepPaidAt,
                upkeepUnpaidSince, true);
    }

    /**
     * Creates a snapshot with no upkeep history.
     *
     * @param id         claim id
     * @param ownerId    owner
     * @param worldId    world
     * @param name       display name
     * @param flagMask   flag bits
     * @param adminClaim admin claim marker
     * @param createdAt  creation time
     * @param chunks     the claim's chunks
     * @param members    trusted players and their roles
     */
    public ClaimSnapshot(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                         int flagMask, boolean adminClaim, @NotNull Instant createdAt,
                         @NotNull Set<ClaimChunk> chunks, @NotNull Map<UUID, ClaimRole> members) {
        this(id, ownerId, worldId, name, flagMask, adminClaim, createdAt, chunks, members, 0L, 0L);
    }

    /**
     * Validates and defensively copies the collections.
     */
    public ClaimSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(createdAt, "createdAt");
        chunks = Set.copyOf(chunks);
        members = Map.copyOf(members);
    }

    /**
     * Copies a live claim.
     *
     * @param claim         the claim
     * @param chunksChanged whether its chunk rows need rewriting
     * @return the snapshot
     */
    public static @NotNull ClaimSnapshot of(@NotNull Claim claim, boolean chunksChanged) {
        return new ClaimSnapshot(claim.id(), claim.ownerId(), claim.worldId(), claim.name(), claim.flagMask(),
                claim.isAdminClaim(), claim.createdAt(), chunksChanged ? claim.chunks() : Set.of(),
                claim.members(), claim.upkeepPaidAt(), claim.upkeepUnpaidSince(), chunksChanged);
    }

    /**
     * Rebuilds a live claim from this snapshot, with the dirty flag cleared because it matches storage.
     *
     * @return a new claim object
     */
    public @NotNull Claim toClaim() {
        Claim claim = new Claim(id, ownerId, worldId, name, flagMask, createdAt, adminClaim);
        for (ClaimChunk chunk : chunks) {
            claim.addChunkInternal(chunk);
        }
        for (Map.Entry<UUID, ClaimRole> member : members.entrySet()) {
            if (!member.getKey().equals(ownerId) && member.getValue() != ClaimRole.OWNER) {
                claim.setRole(member.getKey(), member.getValue());
            }
        }
        claim.restoreUpkeep(upkeepPaidAt, upkeepUnpaidSince);
        claim.consumeDirty();
        claim.consumeChunksDirty();
        return claim;
    }
}
