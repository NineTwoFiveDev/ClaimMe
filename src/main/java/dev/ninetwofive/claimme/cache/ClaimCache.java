package dev.ninetwofive.claimme.cache;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The in-memory spatial index of every loaded claim.
 *
 * <p>Each world has a {@link ConcurrentHashMap} keyed by the packed chunk coordinate
 * {@code (long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL)} (see {@link ClaimChunk#pack(int, int)}), so
 * "which claim owns this block?" is two hash lookups with no locking and no I/O. Protection listeners call
 * {@link #getClaimAt(Location)} on every block break, interact, explosion and damage event, from whichever
 * region thread fires it.</p>
 *
 * <p><b>Writes</b> (registering, adding or removing chunks, transferring) lock only the claim being changed.
 * Two players racing to claim the same chunk are resolved by an atomic {@code putIfAbsent}: exactly one
 * wins and the other gets {@link IndexResult.Conflict}. A failed multi-chunk registration is rolled back so
 * no chunk is left half-claimed.</p>
 *
 * <p>The cache holds no Bukkit objects, so claims in unloaded worlds stay indexed and cost only memory.</p>
 */
public final class ClaimCache {

    /** Largest radius, in chunks, accepted by area queries. Keeps a single query bounded. */
    public static final int MAX_QUERY_RADIUS = 32;

    private final Map<UUID, ConcurrentHashMap<Long, Claim>> chunkIndex = new ConcurrentHashMap<>();
    private final Map<UUID, Claim> claimsById = new ConcurrentHashMap<>();
    private final Map<UUID, Set<Claim>> claimsByOwner = new ConcurrentHashMap<>();
    private final AtomicLong version = new AtomicLong();

    // ------------------------------------------------------------------ lookups (hot path)

    /**
     * Returns the claim owning a chunk.
     *
     * @param worldId the world's UUID
     * @param chunkX  chunk X
     * @param chunkZ  chunk Z
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim getClaimAt(@NotNull UUID worldId, int chunkX, int chunkZ) {
        Map<Long, Claim> world = chunkIndex.get(worldId);
        return world == null ? null : world.get(ClaimChunk.pack(chunkX, chunkZ));
    }

    /**
     * Returns the claim owning a chunk.
     *
     * @param chunk the chunk
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim getClaimAt(@NotNull ClaimChunk chunk) {
        return getClaimAt(chunk.worldId(), chunk.x(), chunk.z());
    }

    /**
     * Returns the claim owning a chunk.
     *
     * @param world  the world
     * @param chunkX chunk X
     * @param chunkZ chunk Z
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim getClaimAt(@NotNull World world, int chunkX, int chunkZ) {
        return getClaimAt(world.getUID(), chunkX, chunkZ);
    }

    /**
     * Returns the claim containing a location.
     *
     * @param location the location; one without a world is treated as wilderness
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim getClaimAt(@NotNull Location location) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }
        return getClaimAt(world.getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    /**
     * Returns the claim containing a block.
     *
     * @param block the block
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim getClaimAt(@NotNull Block block) {
        return getClaimAt(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4);
    }

    /**
     * Returns whether a chunk is claimed.
     *
     * @param chunk the chunk
     * @return {@code true} if any claim owns it
     */
    public boolean isClaimed(@NotNull ClaimChunk chunk) {
        return getClaimAt(chunk) != null;
    }

    /**
     * Returns a claim by id.
     *
     * @param claimId the claim id
     * @return the claim, if loaded
     */
    public @NotNull Optional<Claim> getById(@NotNull UUID claimId) {
        return Optional.ofNullable(claimsById.get(claimId));
    }

    /**
     * Returns a snapshot of the claims a player owns.
     *
     * @param ownerId the player
     * @return the claims, possibly empty
     */
    public @NotNull Set<Claim> claimsOwnedBy(@NotNull UUID ownerId) {
        Set<Claim> owned = claimsByOwner.get(ownerId);
        return owned == null ? Set.of() : Set.copyOf(owned);
    }

    /**
     * Returns how many claims a player owns.
     *
     * @param ownerId the player
     * @return the claim count
     */
    public int claimCountOwnedBy(@NotNull UUID ownerId) {
        Set<Claim> owned = claimsByOwner.get(ownerId);
        return owned == null ? 0 : owned.size();
    }

    /**
     * Returns how many chunks a player owns across all their claims.
     *
     * @param ownerId the player
     * @return the chunk count
     */
    public int chunkCountOwnedBy(@NotNull UUID ownerId) {
        Set<Claim> owned = claimsByOwner.get(ownerId);
        if (owned == null) {
            return 0;
        }
        int total = 0;
        for (Claim claim : owned) {
            total += claim.chunkCount();
        }
        return total;
    }

    /**
     * Returns the distinct claims with at least one chunk within {@code radius} chunks (square area) of a
     * centre chunk. Used by the chunk map menu and border renderer.
     *
     * @param center the centre chunk
     * @param radius the radius in chunks, clamped to 0..{@link #MAX_QUERY_RADIUS}
     * @return the nearby claims, in no particular order
     */
    public @NotNull Set<Claim> claimsNear(@NotNull ClaimChunk center, int radius) {
        Map<Long, Claim> world = chunkIndex.get(center.worldId());
        if (world == null || world.isEmpty()) {
            return Set.of();
        }
        int r = Math.clamp(radius, 0, MAX_QUERY_RADIUS);
        Set<Claim> found = new LinkedHashSet<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                Claim claim = world.get(ClaimChunk.pack(center.x() + dx, center.z() + dz));
                if (claim != null) {
                    found.add(claim);
                }
            }
        }
        return Collections.unmodifiableSet(found);
    }

    /**
     * Finds a claim owned by someone other than {@code ownerId} within {@code radius} chunks of a chunk.
     * Used to enforce {@code claims.buffer-chunks}.
     *
     * @param chunk   the chunk being claimed
     * @param radius  the buffer radius in chunks; 0 checks only the chunk itself
     * @param ownerId the player claiming
     * @return the first foreign claim found, or empty
     */
    public @NotNull Optional<Claim> findForeignClaimWithin(@NotNull ClaimChunk chunk, int radius,
                                                           @NotNull UUID ownerId) {
        Map<Long, Claim> world = chunkIndex.get(chunk.worldId());
        if (world == null || world.isEmpty()) {
            return Optional.empty();
        }
        int r = Math.clamp(radius, 0, MAX_QUERY_RADIUS);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                Claim claim = world.get(ClaimChunk.pack(chunk.x() + dx, chunk.z() + dz));
                if (claim != null && !claim.ownerId().equals(ownerId)) {
                    return Optional.of(claim);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Returns whether any claim has a chunk within {@code radius} chunks (square area) of a chunk,
     * skipping claims owned by {@code ignoreOwner}. Allocates nothing and stops at the first match.
     * Backs the public {@code ClaimMeApi#hasClaimWithin}.
     *
     * @param chunk       the centre chunk
     * @param radius      the radius in chunks, clamped to 0..{@link #MAX_QUERY_RADIUS}
     * @param ignoreOwner claims owned by this player are not counted; {@code null} counts every claim
     * @return {@code true} if a counted claim is in the area
     */
    public boolean hasClaimWithin(@NotNull ClaimChunk chunk, int radius, @Nullable UUID ignoreOwner) {
        Map<Long, Claim> world = chunkIndex.get(chunk.worldId());
        if (world == null || world.isEmpty()) {
            return false;
        }
        int r = Math.clamp(radius, 0, MAX_QUERY_RADIUS);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                Claim claim = world.get(ClaimChunk.pack(chunk.x() + dx, chunk.z() + dz));
                if (claim != null && (ignoreOwner == null || !claim.ownerId().equals(ignoreOwner))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns a live, read-only view of every loaded claim.
     *
     * @return all claims
     */
    public @NotNull Collection<Claim> allClaims() {
        return Collections.unmodifiableCollection(claimsById.values());
    }

    /**
     * Returns the number of loaded claims.
     *
     * @return the claim count
     */
    public int size() {
        return claimsById.size();
    }

    /**
     * Returns the number of claimed chunks across all worlds.
     *
     * @return the chunk count
     */
    public int claimedChunkCount() {
        int total = 0;
        for (Map<Long, Claim> world : chunkIndex.values()) {
            total += world.size();
        }
        return total;
    }

    /**
     * Returns a number that changes whenever any claim gains or loses chunks, is registered, removed or
     * transferred, or {@link #touch()} is called. Lets callers such as the border visualizer skip work
     * when nothing they depend on has changed.
     *
     * @return the current version
     */
    public long version() {
        return version.get();
    }

    /**
     * Bumps {@link #version()} after a change the cache cannot see itself, such as a trust change that
     * alters how a claim looks to a player.
     */
    public void touch() {
        version.incrementAndGet();
    }

    // ------------------------------------------------------------------ writes

    /**
     * Indexes a claim and all the chunks it already contains, for example one just loaded from storage.
     * If any chunk belongs to another claim, nothing is indexed.
     *
     * @param claim the claim
     * @return {@link IndexResult.Success}, {@link IndexResult.Conflict} or {@link IndexResult.AlreadyRegistered}
     */
    public @NotNull IndexResult register(@NotNull Claim claim) {
        try {
            Objects.requireNonNull(claim, "claim");
            synchronized (claim) {
                if (claimsById.putIfAbsent(claim.id(), claim) != null) {
                    return IndexResult.AlreadyRegistered.INSTANCE;
                }
                Map<Long, Claim> world = worldIndex(claim.worldId());
                List<Long> placed = new ArrayList<>(claim.chunkCount());
                for (ClaimChunk chunk : claim.chunks()) {
                    long key = chunk.key();
                    Claim existing = world.putIfAbsent(key, claim);
                    if (existing != null && existing != claim) {
                        for (long undo : placed) {
                            world.remove(undo, claim);
                        }
                        claimsById.remove(claim.id(), claim);
                        return new IndexResult.Conflict(existing, chunk);
                    }
                    placed.add(key);
                }
                addToOwner(claim.ownerId(), claim);
                return IndexResult.Success.INSTANCE;
            }
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    /**
     * Adds a chunk to a registered claim.
     *
     * @param claim the claim
     * @param chunk the chunk to add
     * @return {@link IndexResult.Success}, {@link IndexResult.Unchanged} if the claim already had it,
     *         {@link IndexResult.Conflict} if another claim owns it, {@link IndexResult.WrongWorld}, or
     *         {@link IndexResult.NotRegistered}
     */
    public @NotNull IndexResult addChunk(@NotNull Claim claim, @NotNull ClaimChunk chunk) {
        try {
            Objects.requireNonNull(claim, "claim");
            Objects.requireNonNull(chunk, "chunk");
            if (!claim.worldId().equals(chunk.worldId())) {
                return IndexResult.WrongWorld.INSTANCE;
            }
            synchronized (claim) {
                if (claimsById.get(claim.id()) != claim) {
                    return IndexResult.NotRegistered.INSTANCE;
                }
                Claim existing = worldIndex(chunk.worldId()).putIfAbsent(chunk.key(), claim);
                if (existing == claim) {
                    return IndexResult.Unchanged.INSTANCE;
                }
                if (existing != null) {
                    return new IndexResult.Conflict(existing, chunk);
                }
                claim.addChunkInternal(chunk);
                return IndexResult.Success.INSTANCE;
            }
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    /**
     * Removes a chunk from a claim. Removing the last chunk unregisters the claim, because a claim with no
     * chunks protects nothing; the caller should then delete it from storage.
     *
     * @param claim the claim
     * @param chunk the chunk to remove
     * @return what happened
     */
    public @NotNull ChunkRemoval removeChunk(@NotNull Claim claim, @NotNull ClaimChunk chunk) {
        try {
            Objects.requireNonNull(claim, "claim");
            Objects.requireNonNull(chunk, "chunk");
            synchronized (claim) {
                Map<Long, Claim> world = chunkIndex.get(chunk.worldId());
                if (world == null || !world.remove(chunk.key(), claim)) {
                    return ChunkRemoval.NOT_IN_CLAIM;
                }
                claim.removeChunkInternal(chunk);
                if (claim.chunkCount() == 0) {
                    unregisterLocked(claim);
                    return ChunkRemoval.CLAIM_DELETED;
                }
                return ChunkRemoval.REMOVED;
            }
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    /**
     * Removes a claim and all its chunks from the index. The claim object keeps its chunk list, so it can
     * still be passed to storage for deletion.
     *
     * @param claim the claim
     * @return {@code true} if the claim was registered
     */
    public boolean unregister(@NotNull Claim claim) {
        try {
            Objects.requireNonNull(claim, "claim");
            synchronized (claim) {
                return unregisterLocked(claim);
            }
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    /**
     * Gives a claim to another player and updates the owner index.
     *
     * @param claim    the claim
     * @param newOwner the new owner
     * @return {@code true} if the owner changed
     */
    public boolean transferOwnership(@NotNull Claim claim, @NotNull UUID newOwner) {
        try {
            Objects.requireNonNull(claim, "claim");
            Objects.requireNonNull(newOwner, "newOwner");
            synchronized (claim) {
                UUID previous = claim.ownerId();
                if (previous.equals(newOwner)) {
                    return false;
                }
                boolean registered = claimsById.get(claim.id()) == claim;
                if (registered) {
                    removeFromOwner(previous, claim);
                }
                claim.setOwnerInternal(newOwner);
                if (registered) {
                    addToOwner(newOwner, claim);
                }
                return true;
            }
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    /**
     * Removes every claim from the cache. Used on shutdown and before a full reload from storage.
     */
    public void clear() {
        try {
            chunkIndex.clear();
            claimsById.clear();
            claimsByOwner.clear();
        } finally {
            // After the change, so a reader that sees the new version also sees the new state.
            version.incrementAndGet();
        }
    }

    // ------------------------------------------------------------------ internals

    private boolean unregisterLocked(@NotNull Claim claim) {
        if (!claimsById.remove(claim.id(), claim)) {
            return false;
        }
        Map<Long, Claim> world = chunkIndex.get(claim.worldId());
        if (world != null) {
            for (ClaimChunk chunk : claim.chunks()) {
                world.remove(chunk.key(), claim);
            }
        }
        removeFromOwner(claim.ownerId(), claim);
        return true;
    }

    private @NotNull ConcurrentHashMap<Long, Claim> worldIndex(@NotNull UUID worldId) {
        return chunkIndex.computeIfAbsent(worldId, id -> new ConcurrentHashMap<>());
    }

    private void addToOwner(@NotNull UUID ownerId, @NotNull Claim claim) {
        claimsByOwner.compute(ownerId, (id, owned) -> {
            Set<Claim> set = owned == null ? ConcurrentHashMap.newKeySet() : owned;
            set.add(claim);
            return set;
        });
    }

    private void removeFromOwner(@NotNull UUID ownerId, @NotNull Claim claim) {
        claimsByOwner.computeIfPresent(ownerId, (id, owned) -> {
            owned.remove(claim);
            return owned.isEmpty() ? null : owned;
        });
    }

    /** The outcome of removing a chunk from a claim. */
    public enum ChunkRemoval {
        /** The chunk was removed and the claim still has other chunks. */
        REMOVED,
        /** The chunk was the claim's last, so the claim was unregistered too. */
        CLAIM_DELETED,
        /** The chunk was not part of this claim. */
        NOT_IN_CLAIM
    }

    /** The outcome of adding a claim or chunk to the index. */
    public sealed interface IndexResult {

        /**
         * Returns whether the index now contains what was asked for.
         *
         * @return {@code true} for {@link Success} and {@link Unchanged}
         */
        default boolean isSuccess() {
            return this instanceof Success || this instanceof Unchanged;
        }

        /** The claim or chunk was added. */
        enum Success implements IndexResult {
            /** Singleton. */
            INSTANCE
        }

        /** The claim already contained the chunk. */
        enum Unchanged implements IndexResult {
            /** Singleton. */
            INSTANCE
        }

        /** A claim with the same id is already registered. */
        enum AlreadyRegistered implements IndexResult {
            /** Singleton. */
            INSTANCE
        }

        /** The claim is not registered, so chunks cannot be added to it. */
        enum NotRegistered implements IndexResult {
            /** Singleton. */
            INSTANCE
        }

        /** The chunk is in a different world from the claim. */
        enum WrongWorld implements IndexResult {
            /** Singleton. */
            INSTANCE
        }

        /**
         * Another claim already owns the chunk.
         *
         * @param existing the claim that owns it
         * @param chunk    the contested chunk
         */
        record Conflict(@NotNull Claim existing, @NotNull ClaimChunk chunk) implements IndexResult {
        }
    }
}
