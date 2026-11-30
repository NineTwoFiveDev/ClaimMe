package dev.ninetwofive.claimme.apiimpl;

import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The {@link ClaimMeApi} ClaimMe registers, answering every call from the lock-free {@link ClaimCache}.
 * Snapshots are only built for methods that return {@link ClaimInfo}; the boolean checks allocate nothing.
 */
public final class CacheBackedClaimMeApi implements ClaimMeApi {

    private final ClaimCache cache;

    /**
     * Creates the API over a cache.
     *
     * @param cache the claim index
     */
    public CacheBackedClaimMeApi(@NotNull ClaimCache cache) {
        this.cache = Objects.requireNonNull(cache, "cache");
    }

    @Override
    public int apiVersion() {
        return API_VERSION;
    }

    @Override
    public @Nullable ClaimInfo claimAt(@NotNull UUID worldId, int chunkX, int chunkZ) {
        Claim claim = cache.getClaimAt(Objects.requireNonNull(worldId, "worldId"), chunkX, chunkZ);
        return claim == null ? null : ClaimInfoSnapshot.of(claim);
    }

    @Override
    public boolean isClaimed(@NotNull UUID worldId, int chunkX, int chunkZ) {
        return cache.getClaimAt(Objects.requireNonNull(worldId, "worldId"), chunkX, chunkZ) != null;
    }

    @Override
    public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                  @Nullable UUID ignoreOwner) {
        return cache.hasClaimWithin(new ClaimChunk(Objects.requireNonNull(worldId, "worldId"), chunkX, chunkZ),
                radius, ignoreOwner);
    }

    @Override
    public @NotNull Set<ClaimInfo> claimsNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius) {
        Set<Claim> claims = cache.claimsNear(new ClaimChunk(Objects.requireNonNull(worldId, "worldId"), chunkX, chunkZ),
                radius);
        if (claims.isEmpty()) {
            return Set.of();
        }
        Set<ClaimInfo> snapshots = new LinkedHashSet<>(claims.size() * 2);
        for (Claim claim : claims) {
            snapshots.add(ClaimInfoSnapshot.of(claim));
        }
        return Collections.unmodifiableSet(snapshots);
    }

    @Override
    public @NotNull Set<ClaimInfo> claimsOwnedBy(@NotNull UUID ownerId) {
        Set<Claim> claims = cache.claimsOwnedBy(Objects.requireNonNull(ownerId, "ownerId"));
        if (claims.isEmpty()) {
            return Set.of();
        }
        Set<ClaimInfo> snapshots = new LinkedHashSet<>(claims.size() * 2);
        for (Claim claim : claims) {
            snapshots.add(ClaimInfoSnapshot.of(claim));
        }
        return Collections.unmodifiableSet(snapshots);
    }

    @Override
    public int ownedChunkCount(@NotNull UUID ownerId) {
        return cache.chunkCountOwnedBy(Objects.requireNonNull(ownerId, "ownerId"));
    }

    @Override
    public int maxQueryRadius() {
        return ClaimCache.MAX_QUERY_RADIUS;
    }

    @Override
    public long dataVersion() {
        return cache.version();
    }
}
