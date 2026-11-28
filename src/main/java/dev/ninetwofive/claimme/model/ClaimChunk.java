package dev.ninetwofive.claimme.model;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;

/**
 * An immutable reference to one 16x16 chunk column in a specific world.
 *
 * <p>The world is stored by UUID rather than as a {@link World} so the record can be created, stored and
 * compared without the world being loaded, and from any thread.</p>
 *
 * @param worldId the world's UUID
 * @param x       chunk X coordinate (block X &gt;&gt; 4)
 * @param z       chunk Z coordinate (block Z &gt;&gt; 4)
 */
public record ClaimChunk(@NotNull UUID worldId, int x, int z) {

    /**
     * Validates the record.
     *
     * @throws NullPointerException if {@code worldId} is {@code null}
     */
    public ClaimChunk {
        Objects.requireNonNull(worldId, "worldId");
    }

    /**
     * Packs chunk coordinates into one {@code long}: X in the high 32 bits, Z in the low 32 bits.
     * The mapping is a bijection over all {@code int} pairs, so it is safe as a map key.
     *
     * @param chunkX chunk X
     * @param chunkZ chunk Z
     * @return the packed key
     */
    public static long pack(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * Extracts the chunk X coordinate from a packed key.
     *
     * @param key a key produced by {@link #pack(int, int)}
     * @return chunk X
     */
    public static int unpackX(long key) {
        return (int) (key >> 32);
    }

    /**
     * Extracts the chunk Z coordinate from a packed key.
     *
     * @param key a key produced by {@link #pack(int, int)}
     * @return chunk Z
     */
    public static int unpackZ(long key) {
        return (int) key;
    }

    /**
     * Creates a chunk reference from a packed key.
     *
     * @param worldId the world's UUID
     * @param key     a key produced by {@link #pack(int, int)}
     * @return the chunk reference
     */
    public static @NotNull ClaimChunk fromKey(@NotNull UUID worldId, long key) {
        return new ClaimChunk(worldId, unpackX(key), unpackZ(key));
    }

    /**
     * Creates a chunk reference for the chunk containing a location.
     *
     * @param location a location with a non-null world
     * @return the chunk reference
     * @throws IllegalArgumentException if the location has no world
     */
    public static @NotNull ClaimChunk of(@NotNull Location location) {
        Objects.requireNonNull(location, "location");
        World world = location.getWorld();
        if (world == null) {
            throw new IllegalArgumentException("Location has no world: " + location);
        }
        return new ClaimChunk(world.getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    /**
     * Creates a chunk reference for the chunk containing a block.
     *
     * @param block the block
     * @return the chunk reference
     */
    public static @NotNull ClaimChunk of(@NotNull Block block) {
        Objects.requireNonNull(block, "block");
        return new ClaimChunk(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4);
    }

    /**
     * Returns this chunk's packed key.
     *
     * @return the packed key
     */
    public long key() {
        return pack(x, z);
    }

    /**
     * Returns the chunk offset by the given amounts in the same world.
     *
     * @param dx chunks to move along X
     * @param dz chunks to move along Z
     * @return the offset chunk
     */
    public @NotNull ClaimChunk offset(int dx, int dz) {
        return new ClaimChunk(worldId, x + dx, z + dz);
    }

    /**
     * Returns the four chunks sharing an edge with this one (north, east, south, west).
     *
     * @return the edge neighbours
     */
    public @NotNull List<ClaimChunk> edgeNeighbours() {
        return List.of(offset(0, -1), offset(1, 0), offset(0, 1), offset(-1, 0));
    }

    /**
     * Returns whether {@code other} is in the same world and shares an edge with this chunk.
     *
     * @param other the other chunk
     * @return {@code true} if the chunks are edge-adjacent
     */
    public boolean isAdjacentTo(@NotNull ClaimChunk other) {
        return worldId.equals(other.worldId) && Math.abs(x - other.x) + Math.abs(z - other.z) == 1;
    }

    /**
     * Returns the Chebyshev (king-move) distance to another chunk in the same world, used for buffer zones.
     *
     * @param other the other chunk
     * @return the distance, or {@link Integer#MAX_VALUE} if the chunks are in different worlds
     */
    public int distanceTo(@NotNull ClaimChunk other) {
        if (!worldId.equals(other.worldId)) {
            return Integer.MAX_VALUE;
        }
        return Math.max(Math.abs(x - other.x), Math.abs(z - other.z));
    }

    /**
     * Returns the lowest block X coordinate inside this chunk.
     *
     * @return the minimum block X
     */
    public int minBlockX() {
        return x << 4;
    }

    /**
     * Returns the lowest block Z coordinate inside this chunk.
     *
     * @return the minimum block Z
     */
    public int minBlockZ() {
        return z << 4;
    }
}
