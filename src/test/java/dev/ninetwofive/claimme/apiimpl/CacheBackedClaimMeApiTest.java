package dev.ninetwofive.claimme.apiimpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.api.ChunkCoord;
import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CacheBackedClaimMeApiTest {

    private static final UUID WORLD = UUID.randomUUID();
    private static final UUID OTHER_WORLD = UUID.randomUUID();
    private final ClaimCache cache = new ClaimCache();
    private final ClaimMeApi api = new CacheBackedClaimMeApi(cache);
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID carol = UUID.randomUUID();

    private Claim register(UUID owner, int... xz) {
        Claim claim = Claim.create(owner, WORLD, "test", 0);
        for (int i = 0; i < xz.length; i += 2) {
            claim.addChunkInternal(new ClaimChunk(WORLD, xz[i], xz[i + 1]));
        }
        cache.register(claim);
        return claim;
    }

    @Test
    void reportsApiVersionAndRadius() {
        assertEquals(ClaimMeApi.API_VERSION, api.apiVersion());
        assertEquals(2, api.apiVersion());
        assertEquals(ClaimCache.MAX_QUERY_RADIUS, api.maxQueryRadius());
    }

    @Test
    void ownerLookupsCoverEveryClaimAndWorld() {
        Claim home = register(alice, 0, 0, 1, 0);
        Claim far = register(alice, 5000, 5000);
        Claim elsewhere = Claim.create(alice, OTHER_WORLD, "other", 0);
        elsewhere.addChunkInternal(new ClaimChunk(OTHER_WORLD, 0, 0));
        elsewhere.addChunkInternal(new ClaimChunk(OTHER_WORLD, 0, 1));
        elsewhere.addChunkInternal(new ClaimChunk(OTHER_WORLD, 0, 2));
        cache.register(elsewhere);
        register(bob, 10, 10);

        Set<ClaimInfo> owned = api.claimsOwnedBy(alice);
        assertEquals(Set.of(home.id(), far.id(), elsewhere.id()),
                owned.stream().map(ClaimInfo::id).collect(java.util.stream.Collectors.toSet()));
        assertThrows(UnsupportedOperationException.class, () -> owned.clear());
        assertEquals(6, api.ownedChunkCount(alice));
        assertEquals(1, api.ownedChunkCount(bob));
        assertEquals(0, api.ownedChunkCount(carol));
        assertTrue(api.claimsOwnedBy(carol).isEmpty());

        cache.transferOwnership(far, bob);
        assertEquals(5, api.ownedChunkCount(alice));
        assertEquals(2, api.ownedChunkCount(bob));
    }

    @Test
    void claimAtReturnsSnapshot() {
        Claim claim = register(alice, 0, 0, 1, 0);
        claim.setRole(bob, ClaimRole.TRUSTED);

        ClaimInfo info = api.claimAt(WORLD, 1, 0);
        assertNotNull(info);
        assertEquals(claim.id(), info.id());
        assertEquals(alice, info.ownerId());
        assertEquals(WORLD, info.worldId());
        assertEquals("test", info.name());
        assertFalse(info.isAdminClaim());
        assertEquals(2, info.chunkCount());
        assertEquals(Set.of(new ChunkCoord(0, 0), new ChunkCoord(1, 0)), info.chunks());
        assertTrue(info.isTrusted(alice), "owner counts as trusted");
        assertTrue(info.isTrusted(bob));
        assertFalse(info.isTrusted(carol));
        assertThrows(UnsupportedOperationException.class, () -> info.chunks().add(new ChunkCoord(5, 5)));

        assertNull(api.claimAt(WORLD, 2, 0));
        assertNull(api.claimAt(OTHER_WORLD, 0, 0));
    }

    @Test
    void snapshotDoesNotChangeWithLiveClaim() {
        Claim claim = register(alice, 0, 0);
        ClaimInfo before = api.claimAt(WORLD, 0, 0);
        assertNotNull(before);

        cache.addChunk(claim, new ClaimChunk(WORLD, 0, 1));
        claim.setRole(bob, ClaimRole.TRUSTED);

        assertEquals(1, before.chunkCount());
        assertFalse(before.isTrusted(bob));
        ClaimInfo after = api.claimAt(WORLD, 0, 0);
        assertNotNull(after);
        assertEquals(2, after.chunkCount());
        assertTrue(after.isTrusted(bob));
    }

    @Test
    void isClaimed() {
        register(alice, 3, -4);
        assertTrue(api.isClaimed(WORLD, 3, -4));
        assertFalse(api.isClaimed(WORLD, 3, -3));
        assertFalse(api.isClaimed(OTHER_WORLD, 3, -4));
    }

    @Test
    void hasClaimWithinHonoursRadius() {
        register(alice, 10, 10);
        assertFalse(api.hasClaimWithin(WORLD, 7, 10, 2, null));
        assertTrue(api.hasClaimWithin(WORLD, 8, 10, 2, null));
        assertTrue(api.hasClaimWithin(WORLD, 8, 8, 2, null), "square area includes corners");
        assertTrue(api.hasClaimWithin(WORLD, 10, 10, 0, null));
        assertFalse(api.hasClaimWithin(WORLD, 11, 10, 0, null), "radius 0 checks only the chunk");
        assertFalse(api.hasClaimWithin(OTHER_WORLD, 10, 10, 5, null));
    }

    @Test
    void hasClaimWithinIgnoresOwner() {
        register(alice, 0, 0);
        assertFalse(api.hasClaimWithin(WORLD, 1, 1, 1, alice));
        assertTrue(api.hasClaimWithin(WORLD, 1, 1, 1, bob));
        register(bob, 2, 2);
        assertTrue(api.hasClaimWithin(WORLD, 1, 1, 1, alice), "another owner's claim still counts");
    }

    @Test
    void hasClaimWithinClampsRadius() {
        int max = api.maxQueryRadius();
        register(alice, max + 1, 0);
        assertFalse(api.hasClaimWithin(WORLD, 0, 0, max + 10, null), "radius is clamped to the maximum");
        assertTrue(api.hasClaimWithin(WORLD, 1, 0, max + 10, null));
        assertFalse(api.hasClaimWithin(WORLD, max + 3, 0, -5, null), "negative radius checks only the chunk");
    }

    @Test
    void claimsNearReturnsDistinctSnapshots() {
        Claim a = register(alice, 0, 0, 0, 1, 0, 2);
        Claim b = register(bob, 3, 0);
        register(carol, 20, 20);

        Set<ClaimInfo> near = api.claimsNear(WORLD, 1, 1, 2);
        assertEquals(2, near.size());
        Set<UUID> ids = Set.of(a.id(), b.id());
        for (ClaimInfo info : near) {
            assertTrue(ids.contains(info.id()));
        }
        assertTrue(api.claimsNear(WORLD, 100, 100, 3).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> near.clear());
    }

    @Test
    void dataVersionChangesOnWrites() {
        long start = api.dataVersion();
        Claim claim = register(alice, 0, 0);
        long registered = api.dataVersion();
        assertNotEquals(start, registered);
        cache.addChunk(claim, new ClaimChunk(WORLD, 1, 0));
        assertNotEquals(registered, api.dataVersion());
        long unchanged = api.dataVersion();
        api.claimAt(WORLD, 0, 0);
        api.hasClaimWithin(WORLD, 0, 0, 3, null);
        assertEquals(unchanged, api.dataVersion(), "reads do not bump the version");
    }

    @Test
    void adminClaimsAreReported() {
        Claim admin = new Claim(UUID.randomUUID(), alice, WORLD, "spawn", 0, java.time.Instant.now(), true);
        admin.addChunkInternal(new ClaimChunk(WORLD, 50, 50));
        cache.register(admin);
        ClaimInfo info = api.claimAt(WORLD, 50, 50);
        assertNotNull(info);
        assertTrue(info.isAdminClaim());
    }
}
