package dev.ninetwofive.claimme.model;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A player's (or the server's) protected area: a set of chunks in one world, a role per trusted player,
 * and a flag mask.
 *
 * <p><b>Thread safety.</b> Every field can be read and changed from any thread. Reads are lock-free:
 * members and chunks live in concurrent collections and flags in an {@link AtomicInteger} bit mask, so the
 * protection listeners never block. Each change marks the claim dirty so the storage layer knows to save
 * it.</p>
 *
 * <p><b>Chunks.</b> Add or remove chunks through {@code ClaimCache}, never through
 * {@link #addChunkInternal(ClaimChunk)} directly, or the spatial index will disagree with the claim.</p>
 */
public final class Claim {

    /** Longest allowed claim name, in characters. */
    public static final int MAX_NAME_LENGTH = 32;

    private final UUID id;
    private final UUID worldId;
    private final Instant createdAt;
    private final boolean adminClaim;
    private volatile UUID ownerId;
    private volatile String name;
    private final AtomicInteger flags;
    private final Set<ClaimChunk> chunks = ConcurrentHashMap.newKeySet();
    private final Map<UUID, ClaimRole> members = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final AtomicBoolean chunksDirty = new AtomicBoolean();
    private volatile long upkeepPaidAt;
    private volatile long upkeepUnpaidSince;

    /**
     * Creates a claim with no chunks or members.
     *
     * @param id         unique claim id
     * @param ownerId    owning player; for admin claims, the admin who created it
     * @param worldId    the world every chunk of this claim belongs to
     * @param name       display name; trimmed and cut to {@link #MAX_NAME_LENGTH}
     * @param flagMask   initial flags, usually {@link ClaimFlag#defaultMask}
     * @param createdAt  creation time
     * @param adminClaim whether this is a server-owned claim that never expires and costs nothing
     */
    public Claim(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                 int flagMask, @NotNull Instant createdAt, boolean adminClaim) {
        this.id = Objects.requireNonNull(id, "id");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.worldId = Objects.requireNonNull(worldId, "worldId");
        this.name = sanitiseName(name);
        this.flags = new AtomicInteger(flagMask);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.adminClaim = adminClaim;
    }

    /**
     * Creates a new claim with a random id, created now.
     *
     * @param ownerId  owning player
     * @param worldId  the claim's world
     * @param name     display name
     * @param flagMask initial flags
     * @return the new claim, marked dirty so it is saved
     */
    public static @NotNull Claim create(@NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                                        int flagMask) {
        Claim claim = new Claim(UUID.randomUUID(), ownerId, worldId, name, flagMask, Instant.now(), false);
        claim.markDirty();
        return claim;
    }

    // ------------------------------------------------------------------ identity

    /**
     * Returns the unique claim id.
     *
     * @return the id
     */
    public @NotNull UUID id() {
        return id;
    }

    /**
     * Returns the world this claim is in.
     *
     * @return the world UUID
     */
    public @NotNull UUID worldId() {
        return worldId;
    }

    /**
     * Returns when the claim was created.
     *
     * @return the creation time
     */
    public @NotNull Instant createdAt() {
        return createdAt;
    }

    /**
     * Returns whether this is a server-owned admin claim.
     *
     * @return {@code true} for admin claims
     */
    public boolean isAdminClaim() {
        return adminClaim;
    }

    /**
     * Returns the owner.
     *
     * @return the owner's UUID
     */
    public @NotNull UUID ownerId() {
        return ownerId;
    }

    /**
     * Changes the owner. Use {@code ClaimCache#transferOwnership} so the owner index stays correct.
     * The previous owner loses all access; the new owner is removed from the member list.
     *
     * @param newOwner the new owner
     */
    @ApiStatus.Internal
    public void setOwnerInternal(@NotNull UUID newOwner) {
        Objects.requireNonNull(newOwner, "newOwner");
        members.remove(newOwner);
        this.ownerId = newOwner;
        markDirty();
    }

    /**
     * Returns the display name.
     *
     * @return the name
     */
    public @NotNull String name() {
        return name;
    }

    /**
     * Renames the claim.
     *
     * @param newName the new name; trimmed and cut to {@link #MAX_NAME_LENGTH}
     */
    public void setName(@NotNull String newName) {
        this.name = sanitiseName(newName);
        markDirty();
    }

    // ------------------------------------------------------------------ chunks

    /**
     * Returns a live, read-only view of this claim's chunks.
     *
     * @return the chunks
     */
    public @NotNull Set<ClaimChunk> chunks() {
        return Collections.unmodifiableSet(chunks);
    }

    /**
     * Returns the number of chunks in this claim.
     *
     * @return the chunk count
     */
    public int chunkCount() {
        return chunks.size();
    }

    /**
     * Returns whether a chunk belongs to this claim.
     *
     * @param chunk the chunk
     * @return {@code true} if it is part of this claim
     */
    public boolean containsChunk(@NotNull ClaimChunk chunk) {
        return chunks.contains(chunk);
    }

    /**
     * Adds a chunk. Only {@code ClaimCache} may call this.
     *
     * @param chunk the chunk, which must be in this claim's world
     * @return {@code true} if the chunk was added
     * @throws IllegalArgumentException if the chunk is in another world
     */
    @ApiStatus.Internal
    public boolean addChunkInternal(@NotNull ClaimChunk chunk) {
        requireSameWorld(chunk);
        boolean added = chunks.add(chunk);
        if (added) {
            chunksDirty.set(true);
            markDirty();
        }
        return added;
    }

    /**
     * Removes a chunk. Only {@code ClaimCache} may call this.
     *
     * @param chunk the chunk
     * @return {@code true} if the chunk was removed
     */
    @ApiStatus.Internal
    public boolean removeChunkInternal(@NotNull ClaimChunk chunk) {
        boolean removed = chunks.remove(chunk);
        if (removed) {
            chunksDirty.set(true);
            markDirty();
        }
        return removed;
    }

    /**
     * Returns whether a chunk shares an edge with any chunk of this claim.
     *
     * @param chunk the candidate chunk
     * @return {@code true} if it touches the claim
     */
    public boolean isAdjacentTo(@NotNull ClaimChunk chunk) {
        if (!worldId.equals(chunk.worldId())) {
            return false;
        }
        for (ClaimChunk neighbour : chunk.edgeNeighbours()) {
            if (chunks.contains(neighbour)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether every chunk is reachable from every other through shared edges.
     * An empty or single-chunk claim is contiguous.
     *
     * @return {@code true} if the claim is one connected area
     */
    public boolean isContiguous() {
        return isContiguousWithout(null);
    }

    /**
     * Returns whether the claim would still be one connected area after removing {@code removed}. Use this
     * to stop players from splitting a claim in two when {@code require-adjacent-chunks} is on.
     *
     * @param removed the chunk to imagine removed, or {@code null} to test the claim as is
     * @return {@code true} if the remaining chunks are connected
     */
    public boolean isContiguousWithout(@Nullable ClaimChunk removed) {
        Set<ClaimChunk> remaining = new HashSet<>(chunks);
        if (removed != null) {
            remaining.remove(removed);
        }
        if (remaining.size() <= 1) {
            return true;
        }
        ClaimChunk start = remaining.iterator().next();
        Set<ClaimChunk> visited = new HashSet<>();
        Deque<ClaimChunk> queue = new ArrayDeque<>();
        queue.add(start);
        visited.add(start);
        while (!queue.isEmpty()) {
            for (ClaimChunk neighbour : queue.poll().edgeNeighbours()) {
                if (remaining.contains(neighbour) && visited.add(neighbour)) {
                    queue.add(neighbour);
                }
            }
        }
        return visited.size() == remaining.size();
    }

    // ------------------------------------------------------------------ members

    /**
     * Returns a player's role. The owner is always {@link ClaimRole#OWNER}; untrusted players are
     * {@link ClaimRole#VISITOR}.
     *
     * @param playerId the player
     * @return the role
     */
    public @NotNull ClaimRole roleOf(@NotNull UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        if (playerId.equals(ownerId)) {
            return ClaimRole.OWNER;
        }
        return members.getOrDefault(playerId, ClaimRole.VISITOR);
    }

    /**
     * Gives a player a role. Setting {@link ClaimRole#VISITOR} removes them from the member list.
     *
     * @param playerId the player, who must not be the owner
     * @param role     {@link ClaimRole#TRUSTED} or {@link ClaimRole#VISITOR}
     * @return {@code true} if the player's role changed
     * @throws IllegalArgumentException if {@code playerId} is the owner or {@code role} is OWNER
     */
    public boolean setRole(@NotNull UUID playerId, @NotNull ClaimRole role) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(role, "role");
        if (playerId.equals(ownerId)) {
            throw new IllegalArgumentException("The owner's role cannot be changed");
        }
        if (role == ClaimRole.OWNER) {
            throw new IllegalArgumentException("Use ClaimCache#transferOwnership to change the owner");
        }
        ClaimRole previous = role == ClaimRole.VISITOR ? members.remove(playerId) : members.put(playerId, role);
        boolean changed = role == ClaimRole.VISITOR ? previous != null : previous != role;
        if (changed) {
            markDirty();
        }
        return changed;
    }

    /**
     * Returns a read-only snapshot of trusted players and their roles, excluding the owner.
     *
     * @return the members
     */
    public @NotNull Map<UUID, ClaimRole> members() {
        return Map.copyOf(members);
    }

    /**
     * Returns whether a player may perform an action here, combining their role with the visitor flags.
     *
     * @param playerId   the player
     * @param permission the action
     * @return {@code true} if allowed
     */
    public boolean hasPermission(@NotNull UUID playerId, @NotNull ClaimPermission permission) {
        return permission.isGranted(roleOf(playerId), flags.get());
    }

    // ------------------------------------------------------------------ flags

    /**
     * Returns whether a flag is on.
     *
     * @param flag the flag
     * @return {@code true} if on
     */
    public boolean flag(@NotNull ClaimFlag flag) {
        return flag.isSetIn(flags.get());
    }

    /**
     * Turns a flag on or off.
     *
     * @param flag  the flag
     * @param value the new value
     * @return {@code true} if the value changed
     */
    public boolean setFlag(@NotNull ClaimFlag flag, boolean value) {
        int bit = flag.bit();
        int previous = flags.getAndUpdate(mask -> value ? mask | bit : mask & ~bit);
        boolean changed = flag.isSetIn(previous) != value;
        if (changed) {
            markDirty();
        }
        return changed;
    }

    /**
     * Flips a flag atomically.
     *
     * @param flag the flag
     * @return the new value
     */
    public boolean toggleFlag(@NotNull ClaimFlag flag) {
        int bit = flag.bit();
        int updated = flags.updateAndGet(mask -> mask ^ bit);
        markDirty();
        return flag.isSetIn(updated);
    }

    /**
     * Returns the raw flag mask, for storage.
     *
     * @return the mask
     */
    public int flagMask() {
        return flags.get();
    }

    /**
     * Returns the set of flags that are on.
     *
     * @return the enabled flags
     */
    public @NotNull Set<ClaimFlag> enabledFlags() {
        int mask = flags.get();
        EnumSet<ClaimFlag> enabled = EnumSet.noneOf(ClaimFlag.class);
        for (ClaimFlag flag : ClaimFlag.values()) {
            if (flag.isSetIn(mask)) {
                enabled.add(flag);
            }
        }
        return enabled;
    }

    // ------------------------------------------------------------------ upkeep

    /**
     * Returns when upkeep was last settled for this claim (paid, or attempted and missed), in epoch
     * milliseconds. {@code 0} means never, in which case upkeep is first due one interval after creation.
     *
     * @return the time, or {@code 0}
     */
    public long upkeepPaidAt() {
        return upkeepPaidAt;
    }

    /**
     * Returns since when this claim's upkeep has gone unpaid, in epoch milliseconds, or {@code 0} if it is
     * paid up.
     *
     * @return the time, or {@code 0}
     */
    public long upkeepUnpaidSince() {
        return upkeepUnpaidSince;
    }

    /**
     * Records an upkeep attempt.
     *
     * @param settledAt    when the attempt was made, in epoch milliseconds
     * @param unpaidSince  since when upkeep has been unpaid, or {@code 0} if this attempt paid it
     */
    public void recordUpkeep(long settledAt, long unpaidSince) {
        this.upkeepPaidAt = settledAt;
        this.upkeepUnpaidSince = unpaidSince;
        markDirty();
    }

    /**
     * Restores upkeep state loaded from storage, without marking the claim dirty.
     *
     * @param paidAt      last settled time, or {@code 0}
     * @param unpaidSince unpaid-since time, or {@code 0}
     */
    @ApiStatus.Internal
    public void restoreUpkeep(long paidAt, long unpaidSince) {
        this.upkeepPaidAt = paidAt;
        this.upkeepUnpaidSince = unpaidSince;
    }

    // ------------------------------------------------------------------ persistence state

    /**
     * Marks the claim as changed since it was last saved.
     */
    public void markDirty() {
        dirty.set(true);
    }

    /**
     * Returns whether the claim has unsaved changes.
     *
     * @return {@code true} if dirty
     */
    public boolean isDirty() {
        return dirty.get();
    }

    /**
     * Clears the dirty flag and reports whether it was set. The storage layer calls this right before it
     * snapshots the claim for saving, so a change made during the save marks it dirty again.
     *
     * @return {@code true} if the claim needed saving
     */
    public boolean consumeDirty() {
        return dirty.getAndSet(false);
    }

    /**
     * Clears the chunks-changed flag and reports whether it was set. Saves of claims whose chunks did not
     * change (a flag toggle, a trust change, upkeep bookkeeping) skip rewriting the chunk rows.
     *
     * @return {@code true} if chunks were added or removed since the last save
     */
    public boolean consumeChunksDirty() {
        return chunksDirty.getAndSet(false);
    }

    /**
     * Marks the chunks as changed again, after a failed save.
     */
    public void markChunksDirty() {
        chunksDirty.set(true);
    }

    // ------------------------------------------------------------------ object

    /** Claims are equal when their ids are equal. */
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || (other instanceof Claim claim && id.equals(claim.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public @NotNull String toString() {
        return "Claim[id=" + id + ", owner=" + ownerId + ", name=" + name + ", world=" + worldId
                + ", chunks=" + chunks.size() + ", members=" + members.size() + ", admin=" + adminClaim + "]";
    }

    private void requireSameWorld(@NotNull ClaimChunk chunk) {
        Objects.requireNonNull(chunk, "chunk");
        if (!worldId.equals(chunk.worldId())) {
            throw new IllegalArgumentException("Chunk " + chunk + " is not in claim world " + worldId);
        }
    }

    private static @NotNull String sanitiseName(@NotNull String raw) {
        Objects.requireNonNull(raw, "name");
        String trimmed = raw.strip();
        return trimmed.length() > MAX_NAME_LENGTH ? trimmed.substring(0, MAX_NAME_LENGTH) : trimmed;
    }
}
