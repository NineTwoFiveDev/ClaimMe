package dev.ninetwofive.claimme.visual;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One straight piece of a claim's border, in block coordinates.
 *
 * <p>An edge lies on a chunk boundary line. If {@link #axis()} is {@link Axis#X} the edge runs along the X
 * axis at {@code z = line}, from {@code x = from} up to (not including) {@code x = to}; for {@link Axis#Z} it
 * runs along Z at {@code x = line}. {@link #inward()} is {@code +1} or {@code -1} and points from the line
 * into the claim, so renderers can draw the edge just inside the claim it belongs to and two neighbouring
 * claims never draw on top of each other.</p>
 *
 * @param axis     the axis the edge runs along
 * @param line     the fixed coordinate of the boundary line
 * @param from     first block coordinate covered, inclusive
 * @param to       last block coordinate covered, exclusive
 * @param inward   {@code +1} or {@code -1}: the direction from the line into the claim
 * @param relation the viewer's relation to the claim, for colouring
 */
public record BorderEdge(@NotNull Axis axis, int line, int from, int to, int inward,
                         @NotNull BorderRelation relation) {

    /** The axis an edge runs along. */
    public enum Axis {
        /** Runs along X, at a fixed Z. */
        X,
        /** Runs along Z, at a fixed X. */
        Z
    }

    /**
     * Validates the record.
     */
    public BorderEdge {
        Objects.requireNonNull(axis, "axis");
        Objects.requireNonNull(relation, "relation");
        if (to <= from) {
            throw new IllegalArgumentException("edge must have positive length: " + from + ".." + to);
        }
        if (inward != 1 && inward != -1) {
            throw new IllegalArgumentException("inward must be +1 or -1: " + inward);
        }
    }

    /**
     * Returns the length of the edge in blocks.
     *
     * @return the length
     */
    public int length() {
        return to - from;
    }

    /**
     * Returns the horizontal distance from a point to the nearest point of this edge.
     *
     * @param x point X
     * @param z point Z
     * @return the distance in blocks
     */
    public double distanceTo(double x, double z) {
        double along = axis == Axis.X ? x : z;
        double across = axis == Axis.X ? z : x;
        double clamped = Math.max(from, Math.min(to, along));
        double dAlong = along - clamped;
        double dAcross = across - line;
        return Math.sqrt(dAlong * dAlong + dAcross * dAcross);
    }
}
