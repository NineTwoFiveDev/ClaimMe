package dev.ninetwofive.claimme.apiimpl;

import dev.ninetwofive.claimme.api.ChunkCoord;
import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Immutable {@link ClaimInfo} copied from a live {@link Claim}. Equality is by claim id and contents.
 *
 * @param id         claim id
 * @param ownerId    owner
 * @param worldId    world
 * @param name       display name
 * @param adminClaim whether it is an admin claim
 * @param chunks     the claim's chunks
 * @param trusted    the owner and every trusted member
 */
record ClaimInfoSnapshot(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                         boolean adminClaim, @NotNull Set<ChunkCoord> chunks, @NotNull Set<UUID> trusted)
        implements ClaimInfo {

    ClaimInfoSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(name, "name");
        chunks = Set.copyOf(chunks);
        trusted = Set.copyOf(trusted);
    }

    /**
     * Copies a live claim.
     *
     * @param claim the claim
     * @return its snapshot
     */
    static @NotNull ClaimInfoSnapshot of(@NotNull Claim claim) {
        Set<ChunkCoord> chunks = new HashSet<>();
        for (ClaimChunk chunk : claim.chunks()) {
            chunks.add(new ChunkCoord(chunk.x(), chunk.z()));
        }
        UUID owner = claim.ownerId();
        Set<UUID> trusted = new HashSet<>();
        trusted.add(owner);
        for (UUID member : claim.members().keySet()) {
            if (claim.roleOf(member).isAtLeast(ClaimRole.TRUSTED)) {
                trusted.add(member);
            }
        }
        return new ClaimInfoSnapshot(claim.id(), owner, claim.worldId(), claim.name(), claim.isAdminClaim(),
                chunks, trusted);
    }

    @Override
    public boolean isAdminClaim() {
        return adminClaim;
    }

    @Override
    public int chunkCount() {
        return chunks.size();
    }

    @Override
    public boolean isTrusted(@NotNull UUID playerId) {
        return trusted.contains(Objects.requireNonNull(playerId, "playerId"));
    }
}
