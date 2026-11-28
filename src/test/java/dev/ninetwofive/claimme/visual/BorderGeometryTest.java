package dev.ninetwofive.claimme.visual;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BorderGeometryTest {

    private static final UUID WORLD = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final Map<Long, Claim> chunks = new HashMap<>();

    private void put(Claim claim, int cx, int cz) {
        chunks.put(((long) cx << 32) | (cz & 0xFFFFFFFFL), claim);
    }

    private List<BorderEdge> edges(UUID viewer, int radius) {
        return BorderGeometry.edges((cx, cz) -> chunks.get(((long) cx << 32) | (cz & 0xFFFFFFFFL)),
                viewer, 0, 0, radius);
    }

    @Test
    void singleChunkHasFourEdges() {
        put(Claim.create(alice, WORLD, "a", 0), 0, 0);
        List<BorderEdge> edges = edges(alice, 2);
        assertEquals(4, edges.size());
        assertTrue(edges.stream().allMatch(e -> e.length() == 16 && e.relation() == BorderRelation.OWN));
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.X, 0, 0, 16, 1, BorderRelation.OWN)), "north");
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.X, 16, 0, 16, -1, BorderRelation.OWN)), "south");
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.Z, 0, 0, 16, 1, BorderRelation.OWN)), "west");
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.Z, 16, 0, 16, -1, BorderRelation.OWN)), "east");
    }

    @Test
    void straightRunsMergeAndInnerSidesVanish() {
        Claim claim = Claim.create(alice, WORLD, "a", 0);
        for (int x = -1; x <= 1; x++) {
            put(claim, x, 0);
        }
        List<BorderEdge> edges = edges(alice, 2);
        assertEquals(4, edges.size(), "a 3x1 strip is one rectangle");
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.X, 0, -16, 32, 1, BorderRelation.OWN)));
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.X, 16, -16, 32, -1, BorderRelation.OWN)));
    }

    @Test
    void touchingClaimsEachDrawTheirOwnSide() {
        Claim mine = Claim.create(alice, WORLD, "a", 0);
        Claim theirs = Claim.create(bob, WORLD, "b", 0);
        put(mine, 0, 0);
        put(theirs, 1, 0);
        List<BorderEdge> edges = edges(alice, 2);
        assertEquals(8, edges.size());
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.Z, 16, 0, 16, -1, BorderRelation.OWN)));
        assertTrue(edges.contains(new BorderEdge(BorderEdge.Axis.Z, 16, 0, 16, 1, BorderRelation.OTHER)));
    }

    @Test
    void relationFollowsTheViewer() {
        Claim claim = Claim.create(alice, WORLD, "a", 0);
        claim.setRole(bob, ClaimRole.TRUSTED);
        put(claim, 0, 0);
        assertTrue(edges(bob, 1).stream().allMatch(e -> e.relation() == BorderRelation.TRUSTED));
        assertTrue(edges(UUID.randomUUID(), 1).stream().allMatch(e -> e.relation() == BorderRelation.OTHER));
    }

    @Test
    void claimsOutsideTheRadiusAreIgnored() {
        put(Claim.create(alice, WORLD, "a", 0), 5, 5);
        assertTrue(edges(alice, 2).isEmpty());
    }

    @Test
    void distanceToEdge() {
        BorderEdge edge = new BorderEdge(BorderEdge.Axis.X, 0, 0, 16, 1, BorderRelation.OWN);
        assertEquals(3.0, edge.distanceTo(8, 3), 1e-9);
        assertEquals(5.0, edge.distanceTo(20, 3), 1e-9);
    }
}
