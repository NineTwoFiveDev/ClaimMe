package dev.ninetwofive.claimme.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.ninetwofive.claimme.gui.ChunkMapLayout.Facing;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChunkMapLayoutTest {

    @Test
    void yawMapsToCardinalDirections() {
        assertEquals(Facing.SOUTH, Facing.fromYaw(0f));
        assertEquals(Facing.WEST, Facing.fromYaw(90f));
        assertEquals(Facing.NORTH, Facing.fromYaw(180f));
        assertEquals(Facing.NORTH, Facing.fromYaw(-180f));
        assertEquals(Facing.EAST, Facing.fromYaw(-90f));
        assertEquals(Facing.EAST, Facing.fromYaw(270f));
        assertEquals(Facing.SOUTH, Facing.fromYaw(44f));
        assertEquals(Facing.WEST, Facing.fromYaw(46f));
        assertEquals(Facing.SOUTH, Facing.fromYaw(-719f));
    }

    @Test
    void centreIsThePlayersChunk() {
        for (Facing facing : Facing.values()) {
            assertEquals(0, ChunkMapLayout.offsetX(2, 4, facing));
            assertEquals(0, ChunkMapLayout.offsetZ(2, 4, facing));
        }
    }

    @Test
    void topRowIsAheadAndRightColumnIsToTheRight() {
        // Facing north: ahead is -Z, right is +X (east).
        assertEquals(-2, ChunkMapLayout.offsetZ(0, 4, Facing.NORTH));
        assertEquals(4, ChunkMapLayout.offsetX(2, 8, Facing.NORTH));
        // Facing east: ahead is +X, right is +Z (south).
        assertEquals(2, ChunkMapLayout.offsetX(0, 4, Facing.EAST));
        assertEquals(4, ChunkMapLayout.offsetZ(2, 8, Facing.EAST));
        // Facing south: ahead is +Z, right is -X (west).
        assertEquals(2, ChunkMapLayout.offsetZ(0, 4, Facing.SOUTH));
        assertEquals(-4, ChunkMapLayout.offsetX(2, 8, Facing.SOUTH));
        // Facing west: ahead is -X, right is -Z (north).
        assertEquals(-2, ChunkMapLayout.offsetX(0, 4, Facing.WEST));
        assertEquals(-4, ChunkMapLayout.offsetZ(2, 8, Facing.WEST));
    }

    @Test
    void everySlotShowsADifferentChunk() {
        for (Facing facing : Facing.values()) {
            Set<Long> seen = new HashSet<>();
            for (int row = 0; row < ChunkMapLayout.ROWS; row++) {
                for (int column = 0; column < ChunkMapLayout.COLUMNS; column++) {
                    long key = ((long) ChunkMapLayout.offsetX(row, column, facing) << 32)
                            | (ChunkMapLayout.offsetZ(row, column, facing) & 0xFFFFFFFFL);
                    assertEquals(true, seen.add(key), facing + " repeats a chunk");
                }
            }
            assertEquals(45, seen.size());
        }
    }
}
