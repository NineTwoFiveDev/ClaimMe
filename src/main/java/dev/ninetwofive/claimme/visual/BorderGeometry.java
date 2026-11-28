package dev.ninetwofive.claimme.visual;

import dev.ninetwofive.claimme.model.Claim;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Works out which claim borders to draw around a player.
 *
 * <p>Pure and thread-safe: it reads claims through a {@link ChunkLookup} and touches no Bukkit state, so it
 * can run on any thread and is unit-tested directly. A chunk side is a border wherever the chunk on the
 * other side belongs to a different claim or to nobody. Collinear sides of the same colour are merged, so a
 * straight 5-chunk wall is one edge, which keeps the number of client-side entities small.</p>
 */
public final class BorderGeometry {

    private static final int CHUNK = 16;

    /**
     * Looks up the claim owning a chunk.
     */
    @FunctionalInterface
    public interface ChunkLookup {
        /**
         * Returns the claim at a chunk.
         *
         * @param chunkX chunk X
         * @param chunkZ chunk Z
         * @return the claim, or {@code null} for wilderness
         */
        @Nullable Claim claimAt(int chunkX, int chunkZ);
    }

    private BorderGeometry() {
    }

    /**
     * Collects the border edges of every claim in a square of chunks.
     *
     * @param lookup  claim lookup
     * @param viewer  the viewing player, for colouring
     * @param centerX centre chunk X
     * @param centerZ centre chunk Z
     * @param radius  radius in chunks; the square is {@code (2r+1)²} chunks
     * @return merged edges, in a stable order
     */
    public static @NotNull List<BorderEdge> edges(@NotNull ChunkLookup lookup, @NotNull UUID viewer,
                                                  int centerX, int centerZ, int radius) {
        if (radius < 0) {
            throw new IllegalArgumentException("radius must not be negative: " + radius);
        }
        Map<LineKey, List<int[]>> runs = new HashMap<>();
        for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
            for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                Claim claim = lookup.claimAt(cx, cz);
                if (claim == null) {
                    continue;
                }
                BorderRelation relation = BorderRelation.of(claim, viewer);
                int minX = cx * CHUNK;
                int minZ = cz * CHUNK;
                if (differs(claim, lookup.claimAt(cx, cz - 1))) {
                    add(runs, new LineKey(BorderEdge.Axis.X, minZ, 1, relation), minX);
                }
                if (differs(claim, lookup.claimAt(cx, cz + 1))) {
                    add(runs, new LineKey(BorderEdge.Axis.X, minZ + CHUNK, -1, relation), minX);
                }
                if (differs(claim, lookup.claimAt(cx - 1, cz))) {
                    add(runs, new LineKey(BorderEdge.Axis.Z, minX, 1, relation), minZ);
                }
                if (differs(claim, lookup.claimAt(cx + 1, cz))) {
                    add(runs, new LineKey(BorderEdge.Axis.Z, minX + CHUNK, -1, relation), minZ);
                }
            }
        }
        List<BorderEdge> edges = new ArrayList<>();
        for (Map.Entry<LineKey, List<int[]>> entry : runs.entrySet()) {
            LineKey key = entry.getKey();
            List<int[]> starts = entry.getValue();
            starts.sort(Comparator.comparingInt(start -> start[0]));
            int runFrom = starts.getFirst()[0];
            int runTo = runFrom + CHUNK;
            for (int i = 1; i < starts.size(); i++) {
                int start = starts.get(i)[0];
                if (start == runTo) {
                    runTo += CHUNK;
                } else {
                    edges.add(new BorderEdge(key.axis, key.line, runFrom, runTo, key.inward, key.relation));
                    runFrom = start;
                    runTo = start + CHUNK;
                }
            }
            edges.add(new BorderEdge(key.axis, key.line, runFrom, runTo, key.inward, key.relation));
        }
        edges.sort(Comparator.comparing(BorderEdge::axis)
                .thenComparingInt(BorderEdge::line)
                .thenComparingInt(BorderEdge::inward)
                .thenComparing(BorderEdge::relation)
                .thenComparingInt(BorderEdge::from));
        return edges;
    }

    private static boolean differs(@NotNull Claim claim, @Nullable Claim neighbour) {
        return neighbour == null || !neighbour.id().equals(claim.id());
    }

    private static void add(@NotNull Map<LineKey, List<int[]>> runs, @NotNull LineKey key, int start) {
        runs.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new int[] {start});
    }

    private record LineKey(@NotNull BorderEdge.Axis axis, int line, int inward, @NotNull BorderRelation relation) {
    }
}
