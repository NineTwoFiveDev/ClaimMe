package dev.ninetwofive.claimme.protection;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProtectionRulesTest {

    private static final UUID WORLD = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID visitor = UUID.randomUUID();

    private Claim claim(UUID owner, ClaimFlag... flags) {
        int mask = 0;
        for (ClaimFlag flag : flags) {
            mask |= flag.bit();
        }
        return Claim.create(owner, WORLD, "c", mask);
    }

    @Test
    void wildernessAllowsEverything() {
        for (ClaimPermission permission : ClaimPermission.values()) {
            assertTrue(ProtectionRules.isAllowed(null, visitor, permission));
        }
        assertTrue(ProtectionRules.isExplosionAllowed(null, true));
        assertTrue(ProtectionRules.isPvpAllowed(null, null));
        assertTrue(ProtectionRules.isNaturalEventAllowed(null, ClaimFlag.FIRE_SPREAD));
    }

    @Test
    void playerActionsFollowRoles() {
        Claim claim = claim(alice);
        claim.setRole(bob, ClaimRole.TRUSTED);
        assertTrue(ProtectionRules.isAllowed(claim, alice, ClaimPermission.BUILD));
        assertTrue(ProtectionRules.isAllowed(claim, bob, ClaimPermission.CONTAINERS));
        assertFalse(ProtectionRules.isAllowed(claim, visitor, ClaimPermission.BUILD));
        assertFalse(ProtectionRules.isAllowed(claim, visitor, ClaimPermission.INTERACT));
    }

    @Test
    void crossingRules() {
        Claim alicesHome = claim(alice);
        Claim alicesFarm = claim(alice);
        Claim bobsBase = claim(bob);
        Claim bobsOpenBase = claim(bob, ClaimFlag.LIQUID_FLOW_IN);
        assertTrue(ProtectionRules.isCrossingAllowed(alicesHome, null, ClaimFlag.LIQUID_FLOW_IN), "into wilderness");
        assertTrue(ProtectionRules.isCrossingAllowed(alicesHome, alicesHome, ClaimFlag.LIQUID_FLOW_IN), "same claim");
        assertTrue(ProtectionRules.isCrossingAllowed(alicesHome, alicesFarm, ClaimFlag.PISTON_PUSH_IN), "same owner");
        assertFalse(ProtectionRules.isCrossingAllowed(alicesHome, bobsBase, ClaimFlag.LIQUID_FLOW_IN), "into a stranger");
        assertFalse(ProtectionRules.isCrossingAllowed(null, bobsBase, ClaimFlag.LIQUID_FLOW_IN), "from wilderness");
        assertTrue(ProtectionRules.isCrossingAllowed(null, bobsOpenBase, ClaimFlag.LIQUID_FLOW_IN), "flag lets it in");
        assertFalse(ProtectionRules.isCrossingAllowed(null, bobsOpenBase, ClaimFlag.PISTON_PUSH_IN), "other flag");
        assertFalse(ProtectionRules.isCrossingAllowed(null, bobsOpenBase, null), "no flag means never");
    }

    @Test
    void explosionsFollowFlagUnlessForced() {
        Claim closed = claim(alice);
        Claim open = claim(alice, ClaimFlag.EXPLOSIONS);
        assertFalse(ProtectionRules.isExplosionAllowed(closed, false));
        assertTrue(ProtectionRules.isExplosionAllowed(open, false));
        assertFalse(ProtectionRules.isExplosionAllowed(open, true), "force overrides the flag");
    }

    @Test
    void mobExplosionsAlsoNeedMobGriefing() {
        Claim explosionsOnly = claim(alice, ClaimFlag.EXPLOSIONS);
        Claim both = claim(alice, ClaimFlag.EXPLOSIONS, ClaimFlag.MOB_GRIEFING);
        Claim griefOnly = claim(alice, ClaimFlag.MOB_GRIEFING);
        assertFalse(ProtectionRules.isMobExplosionAllowed(explosionsOnly, false), "mob griefing off stops creepers");
        assertFalse(ProtectionRules.isMobExplosionAllowed(griefOnly, false));
        assertTrue(ProtectionRules.isMobExplosionAllowed(both, false));
        assertFalse(ProtectionRules.isMobExplosionAllowed(both, true));
        assertTrue(ProtectionRules.isMobExplosionAllowed(null, true));
    }

    @Test
    void pvpNeedsBothSidesToAllowIt() {
        Claim arena = claim(alice, ClaimFlag.PVP);
        Claim peaceful = claim(bob);
        assertTrue(ProtectionRules.isPvpAllowed(arena, arena));
        assertTrue(ProtectionRules.isPvpAllowed(arena, null));
        assertFalse(ProtectionRules.isPvpAllowed(arena, peaceful), "no shooting into a safe claim");
        assertFalse(ProtectionRules.isPvpAllowed(peaceful, null), "no shooting out of a safe claim");
    }
}
