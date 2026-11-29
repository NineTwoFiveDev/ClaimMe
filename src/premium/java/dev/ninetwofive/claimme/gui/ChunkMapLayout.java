package dev.ninetwofive.claimme.gui;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * Maps the 9x5 chunk map grid onto world chunk offsets.
 *
 * <p>The centre slot (row 2, column 4) is the player's own chunk. With rotation on, the top row is the
 * direction the player faces and the right-hand column is to their right, so the map reads like looking
 * down at the ground in front of you. With rotation off, the top row is always north.</p>
 */
public final class ChunkMapLayout {

    /** Map width in slots. */
    public static final int COLUMNS = 9;

    /** Map height in slots. */
    public static final int ROWS = 5;

    /** Column of the player's chunk. */
    public static final int CENTER_COLUMN = COLUMNS / 2;

    /** Row of the player's chunk. */
    public static final int CENTER_ROW = ROWS / 2;

    private ChunkMapLayout() {
    }

    /** A cardinal direction with its unit vector in chunk coordinates (north is negative Z). */
    public enum Facing {
        /** Towards negative Z. */
        NORTH(0, -1),
        /** Towards positive X. */
        EAST(1, 0),
        /** Towards positive Z. */
        SOUTH(0, 1),
        /** Towards negative X. */
        WEST(-1, 0);

        private final int dx;
        private final int dz;

        Facing(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        /**
         * Returns the cardinal direction closest to a Minecraft yaw, where 0 is south and 90 is west.
         *
         * @param yaw the yaw in degrees, any range
         * @return the facing
         */
        public static @NotNull Facing fromYaw(float yaw) {
            float normalised = ((yaw % 360f) + 360f) % 360f;
            int quadrant = Math.round(normalised / 90f) % 4;
            return switch (quadrant) {
                case 0 -> SOUTH;
                case 1 -> WEST;
                case 2 -> NORTH;
                default -> EAST;
            };
        }

        /**
         * Returns the message key suffix, for example {@code north}.
         *
         * @return the key
         */
        public @NotNull String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Returns the chunk X offset from the player's chunk for a map slot.
     *
     * @param row    0 (top) to 4
     * @param column 0 (left) to 8
     * @param facing what the top of the map points at
     * @return the X offset in chunks
     */
    public static int offsetX(int row, int column, @NotNull Facing facing) {
        int ahead = CENTER_ROW - row;
        int right = column - CENTER_COLUMN;
        // The right-hand vector is the forward vector turned 90 degrees clockwise: (-dz, dx).
        return ahead * facing.dx + right * -facing.dz;
    }

    /**
     * Returns the chunk Z offset from the player's chunk for a map slot.
     *
     * @param row    0 (top) to 4
     * @param column 0 (left) to 8
     * @param facing what the top of the map points at
     * @return the Z offset in chunks
     */
    public static int offsetZ(int row, int column, @NotNull Facing facing) {
        int ahead = CENTER_ROW - row;
        int right = column - CENTER_COLUMN;
        return ahead * facing.dz + right * facing.dx;
    }

    /**
     * Returns the inventory slot for a map position.
     *
     * @param row    the row
     * @param column the column
     * @return the slot
     */
    public static int slot(int row, int column) {
        return row * COLUMNS + column;
    }
}
