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
 * @param chunks     the claim's chunks
 * @param members    trusted players and their roles, excluding the owner
 */
public record ClaimSnapshot(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                            int flagMask, boolean adminClaim, @NotNull Instant createdAt,
                            @NotNull Set<ClaimChunk> chunks, @NotNull Map<UUID, ClaimRole> members) {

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
     * @param claim the claim
     * @return the snapshot
     */
    public static @NotNull ClaimSnapshot of(@NotNull Claim claim) {
        return new ClaimSnapshot(claim.id(), claim.ownerId(), claim.worldId(), claim.name(), claim.flagMask(),
                claim.isAdminClaim(), claim.createdAt(), Set.copyOf(claim.chunks()), claim.members());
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
        claim.consumeDirty();
        return claim;
    }
}
