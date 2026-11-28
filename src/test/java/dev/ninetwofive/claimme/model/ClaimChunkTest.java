package dev.ninetwofive.claimme.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ClaimChunkTest {

    private static final UUID WORLD = UUID.randomUUID();

    @ParameterizedTest
    @CsvSource({"0,0", "1,-1", "-1,1", "-1,-1", "2147483647,-2147483648", "-2147483648,2147483647",
            "1875000,-1875000", "-30000,42"})
    void packRoundTrips(int x, int z) {
        long key = ClaimChunk.pack(x, z);
        assertEquals(x, ClaimChunk.unpackX(key));
        assertEquals(z, ClaimChunk.unpackZ(key));
        assertEquals(new ClaimChunk(WORLD, x, z), ClaimChunk.fromKey(WORLD, key));
    }

    @Test
    void packIsCollisionFreeAroundOrigin() {
        Set<Long> keys = new HashSet<>();
        for (int x = -64; x <= 64; x++) {
            for (int z = -64; z <= 64; z++) {
                assertTrue(keys.add(ClaimChunk.pack(x, z)), "collision at " + x + "," + z);
            }
        }
    }

    @Test
    void negativeZDoesNotLeakIntoX() {
        assertNotEquals(ClaimChunk.pack(0, -1), ClaimChunk.pack(-1, -1));
        assertEquals(0, ClaimChunk.unpackX(ClaimChunk.pack(0, -1)));
    }

    @Test
    void adjacencyAndDistance() {
        ClaimChunk origin = new ClaimChunk(WORLD, 0, 0);
        assertTrue(origin.isAdjacentTo(new ClaimChunk(WORLD, 1, 0)));
        assertTrue(origin.isAdjacentTo(new ClaimChunk(WORLD, 0, -1)));
        assertFalse(origin.isAdjacentTo(new ClaimChunk(WORLD, 1, 1)), "diagonals are not adjacent");
        assertFalse(origin.isAdjacentTo(origin));
        assertFalse(origin.isAdjacentTo(new ClaimChunk(UUID.randomUUID(), 1, 0)), "other worlds are not adjacent");
        assertEquals(3, origin.distanceTo(new ClaimChunk(WORLD, -3, 2)));
        assertEquals(Integer.MAX_VALUE, origin.distanceTo(new ClaimChunk(UUID.randomUUID(), 0, 0)));
        assertEquals(4, origin.edgeNeighbours().size());
    }

    @Test
    void blockBoundsUseArithmeticShift() {
        ClaimChunk chunk = new ClaimChunk(WORLD, -1, 2);
        assertEquals(-16, chunk.minBlockX());
        assertEquals(32, chunk.minBlockZ());
    }
}
