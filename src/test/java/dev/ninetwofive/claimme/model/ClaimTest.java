package dev.ninetwofive.claimme.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class ClaimTest {

    private static final UUID WORLD = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID friend = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();

    private Claim newClaim() {
        Claim claim = Claim.create(owner, WORLD, "  Home  ", 0);
        claim.consumeDirty();
        return claim;
    }

    @Test
    void namesAreTrimmedAndCapped() {
        assertEquals("Home", newClaim().name());
        Claim claim = newClaim();
        claim.setName("x".repeat(100));
        assertEquals(Claim.MAX_NAME_LENGTH, claim.name().length());
    }

    @Test
    void rolesResolveOwnerTrustedAndVisitor() {
        Claim claim = newClaim();
        assertEquals(ClaimRole.OWNER, claim.roleOf(owner));
        assertEquals(ClaimRole.VISITOR, claim.roleOf(friend));
        assertTrue(claim.setRole(friend, ClaimRole.TRUSTED));
        assertFalse(claim.setRole(friend, ClaimRole.TRUSTED), "same role is not a change");
        assertEquals(ClaimRole.TRUSTED, claim.roleOf(friend));
        assertTrue(claim.setRole(friend, ClaimRole.VISITOR));
        assertEquals(Map.of(), claim.members());
        assertThrows(IllegalArgumentException.class, () -> claim.setRole(owner, ClaimRole.TRUSTED));
        assertThrows(IllegalArgumentException.class, () -> claim.setRole(friend, ClaimRole.OWNER));
    }

    @Test
    void permissionsCombineRoleAndVisitorFlags() {
        Claim claim = newClaim();
        claim.setRole(friend, ClaimRole.TRUSTED);
        for (ClaimPermission permission : ClaimPermission.values()) {
            assertTrue(claim.hasPermission(owner, permission), "owner " + permission);
            assertEquals(permission != ClaimPermission.MANAGE, claim.hasPermission(friend, permission),
                    "trusted " + permission);
            assertFalse(claim.hasPermission(stranger, permission), "visitor " + permission);
        }
        claim.setFlag(ClaimFlag.VISITOR_CONTAINERS, true);
        claim.setFlag(ClaimFlag.VISITOR_INTERACT, true);
        assertTrue(claim.hasPermission(stranger, ClaimPermission.CONTAINERS));
        assertTrue(claim.hasPermission(stranger, ClaimPermission.INTERACT));
        assertFalse(claim.hasPermission(stranger, ClaimPermission.BUILD), "visitors can never build");
        assertFalse(claim.hasPermission(stranger, ClaimPermission.MANAGE));
    }

    @Test
    void flagsToggleAndMarkDirty() {
        Claim claim = newClaim();
        assertFalse(claim.flag(ClaimFlag.PVP));
        assertTrue(claim.setFlag(ClaimFlag.PVP, true));
        assertTrue(claim.consumeDirty());
        assertFalse(claim.setFlag(ClaimFlag.PVP, true), "no change");
        assertFalse(claim.isDirty());
        assertFalse(claim.toggleFlag(ClaimFlag.PVP));
        assertTrue(claim.toggleFlag(ClaimFlag.EXPLOSIONS));
        assertEquals(ClaimFlag.EXPLOSIONS.bit(), claim.flagMask());
        assertTrue(claim.isDirty());
    }

    @Test
    void contiguityDetectsSplits() {
        Claim claim = newClaim();
        // A straight line of three chunks: removing the middle splits it.
        claim.addChunkInternal(new ClaimChunk(WORLD, 0, 0));
        claim.addChunkInternal(new ClaimChunk(WORLD, 1, 0));
        claim.addChunkInternal(new ClaimChunk(WORLD, 2, 0));
        assertTrue(claim.isContiguous());
        assertFalse(claim.isContiguousWithout(new ClaimChunk(WORLD, 1, 0)));
        assertTrue(claim.isContiguousWithout(new ClaimChunk(WORLD, 2, 0)));
        assertTrue(claim.isAdjacentTo(new ClaimChunk(WORLD, 3, 0)));
        assertFalse(claim.isAdjacentTo(new ClaimChunk(WORLD, 3, 1)));
        claim.addChunkInternal(new ClaimChunk(WORLD, 5, 5));
        assertFalse(claim.isContiguous());
    }

    @Test
    void chunksMustBeInClaimWorld() {
        Claim claim = newClaim();
        assertThrows(IllegalArgumentException.class,
                () -> claim.addChunkInternal(new ClaimChunk(UUID.randomUUID(), 0, 0)));
    }

    @Test
    void defaultMaskUsesConfigThenFallbacks() {
        Logger logger = Logger.getAnonymousLogger();
        int fallback = ClaimFlag.defaultMask(Map.of(), logger);
        assertTrue(ClaimFlag.MOB_SPAWNING.isSetIn(fallback));
        assertFalse(ClaimFlag.PVP.isSetIn(fallback));
        int configured = ClaimFlag.defaultMask(Map.of("pvp", true, "mob-spawning", false, "not-a-flag", true), logger);
        assertTrue(ClaimFlag.PVP.isSetIn(configured));
        assertFalse(ClaimFlag.MOB_SPAWNING.isSetIn(configured));
        assertTrue(ClaimFlag.VILLAGER_TRADING.isSetIn(configured));
        assertEquals(ClaimFlag.MOB_SPAWNING, ClaimFlag.fromKey("MOB_SPAWNING").orElseThrow());
    }
}
