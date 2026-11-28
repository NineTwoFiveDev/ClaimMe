package dev.ninetwofive.claimme.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.cache.ClaimCache.ChunkRemoval;
import dev.ninetwofive.claimme.cache.ClaimCache.IndexResult;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ClaimCacheTest {

    private static final UUID WORLD = UUID.randomUUID();
    private static final UUID OTHER_WORLD = UUID.randomUUID();
    private final ClaimCache cache = new ClaimCache();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    private static ClaimChunk chunk(int x, int z) {
        return new ClaimChunk(WORLD, x, z);
    }

    private Claim claimWith(UUID owner, ClaimChunk... chunks) {
        Claim claim = Claim.create(owner, WORLD, "test", 0);
        for (ClaimChunk c : chunks) {
            claim.addChunkInternal(c);
        }
        return claim;
    }

    @Test
    void registerIndexesEveryChunk() {
        Claim claim = claimWith(alice, chunk(0, 0), chunk(-1, 0), chunk(0, -1));
        assertSame(IndexResult.Success.INSTANCE, cache.register(claim));
        assertSame(claim, cache.getClaimAt(WORLD, 0, 0));
        assertSame(claim, cache.getClaimAt(WORLD, -1, 0));
        assertSame(claim, cache.getClaimAt(chunk(0, -1)));
        assertNull(cache.getClaimAt(WORLD, 1, 1));
        assertNull(cache.getClaimAt(OTHER_WORLD, 0, 0), "worlds are separate");
        assertEquals(1, cache.claimCountOwnedBy(alice));
        assertEquals(3, cache.chunkCountOwnedBy(alice));
        assertEquals(3, cache.claimedChunkCount());
        assertSame(IndexResult.AlreadyRegistered.INSTANCE, cache.register(claim));
    }

    @Test
    void conflictingRegistrationIsRolledBack() {
        Claim first = claimWith(alice, chunk(5, 5));
        cache.register(first);
        Claim second = claimWith(bob, chunk(4, 5), chunk(5, 5), chunk(6, 5));
        IndexResult result = cache.register(second);
        IndexResult.Conflict conflict = assertInstanceOf(IndexResult.Conflict.class, result);
        assertSame(first, conflict.existing());
        assertEquals(chunk(5, 5), conflict.chunk());
        assertNull(cache.getClaimAt(chunk(4, 5)), "partially placed chunks are undone");
        assertNull(cache.getClaimAt(chunk(6, 5)));
        assertTrue(cache.getById(second.id()).isEmpty());
        assertEquals(0, cache.claimCountOwnedBy(bob));
    }

    @Test
    void addAndRemoveChunks() {
        Claim claim = claimWith(alice, chunk(0, 0));
        cache.register(claim);
        assertSame(IndexResult.Success.INSTANCE, cache.addChunk(claim, chunk(1, 0)));
        assertSame(IndexResult.Unchanged.INSTANCE, cache.addChunk(claim, chunk(1, 0)));
        assertSame(IndexResult.WrongWorld.INSTANCE, cache.addChunk(claim, new ClaimChunk(OTHER_WORLD, 2, 0)));
        assertEquals(2, claim.chunkCount());

        Claim rival = claimWith(bob, chunk(10, 10));
        cache.register(rival);
        assertInstanceOf(IndexResult.Conflict.class, cache.addChunk(rival, chunk(1, 0)));

        assertEquals(ChunkRemoval.NOT_IN_CLAIM, cache.removeChunk(rival, chunk(1, 0)), "cannot remove another's chunk");
        assertEquals(ChunkRemoval.REMOVED, cache.removeChunk(claim, chunk(1, 0)));
        assertNull(cache.getClaimAt(chunk(1, 0)));
        assertEquals(ChunkRemoval.CLAIM_DELETED, cache.removeChunk(claim, chunk(0, 0)));
        assertTrue(cache.getById(claim.id()).isEmpty());
        assertEquals(0, cache.claimCountOwnedBy(alice));
        assertSame(IndexResult.NotRegistered.INSTANCE, cache.addChunk(claim, chunk(0, 0)));
    }

    @Test
    void unregisterFreesChunksButKeepsClaimData() {
        Claim claim = claimWith(alice, chunk(0, 0), chunk(0, 1));
        cache.register(claim);
        assertTrue(cache.unregister(claim));
        assertFalse(cache.unregister(claim));
        assertNull(cache.getClaimAt(chunk(0, 0)));
        assertEquals(2, claim.chunkCount(), "storage still needs the chunk list");
        assertEquals(0, cache.claimedChunkCount());
    }

    @Test
    void transferUpdatesOwnerIndex() {
        Claim claim = claimWith(alice, chunk(0, 0));
        cache.register(claim);
        claim.setRole(bob, dev.ninetwofive.claimme.model.ClaimRole.TRUSTED);
        assertTrue(cache.transferOwnership(claim, bob));
        assertFalse(cache.transferOwnership(claim, bob));
        assertEquals(bob, claim.ownerId());
        assertEquals(0, cache.claimCountOwnedBy(alice));
        assertEquals(Set.of(claim), cache.claimsOwnedBy(bob));
        assertTrue(claim.members().isEmpty(), "new owner is no longer listed as a member");
    }

    @Test
    void areaQueries() {
        Claim near = claimWith(alice, chunk(2, 2));
        Claim far = claimWith(bob, chunk(20, 20));
        Claim neighbour = claimWith(bob, chunk(-1, 0));
        cache.register(near);
        cache.register(far);
        cache.register(neighbour);
        assertEquals(Set.of(near, neighbour), cache.claimsNear(chunk(0, 0), 2));
        assertEquals(Set.of(), cache.claimsNear(new ClaimChunk(OTHER_WORLD, 0, 0), 5));
        assertSame(neighbour, cache.findForeignClaimWithin(chunk(0, 0), 1, alice).orElseThrow());
        assertTrue(cache.findForeignClaimWithin(chunk(3, 3), 1, alice).isEmpty(), "own claims never block");
        assertTrue(cache.findForeignClaimWithin(chunk(0, 0), 0, alice).isEmpty());
    }

    @Test
    void concurrentClaimsNeverShareAChunk() throws Exception {
        int threads = 16;
        int side = 40;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Claim> claims = new ArrayList<>();
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Claim claim = Claim.create(UUID.randomUUID(), WORLD, "racer" + t, 0);
            cache.register(claim);
            claims.add(claim);
            int offset = t;
            futures.add(pool.submit(() -> {
                start.await();
                // Every thread walks the same grid in a different order.
                for (int i = 0; i < side * side; i++) {
                    int index = (i * 7 + offset * 131) % (side * side);
                    cache.addChunk(claim, chunk(index % side, index / side));
                    if (i % 5 == 0) {
                        cache.removeChunk(claim, chunk((index + 1) % side, (index + 1) / side % side));
                    }
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        int indexed = 0;
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                Claim owner = cache.getClaimAt(chunk(x, z));
                if (owner != null) {
                    indexed++;
                    assertTrue(owner.containsChunk(chunk(x, z)), "index and claim agree at " + x + "," + z);
                }
            }
        }
        int fromClaims = 0;
        for (Claim claim : claims) {
            for (ClaimChunk c : claim.chunks()) {
                Claim indexedOwner = cache.getClaimAt(c);
                assertSame(claim, indexedOwner, "chunk " + c + " is owned by exactly one claim");
            }
            fromClaims += claim.chunkCount();
        }
        assertEquals(indexed, fromClaims);
        assertEquals(indexed, cache.claimedChunkCount());
    }

    @Test
    void versionChangesAfterEveryWrite() {
        ClaimCache cache = new ClaimCache();
        UUID world = UUID.randomUUID();
        Claim claim = Claim.create(UUID.randomUUID(), world, "v", 0);
        long start = cache.version();
        cache.register(claim);
        long registered = cache.version();
        assertTrue(registered > start);
        cache.addChunk(claim, new ClaimChunk(world, 0, 0));
        long added = cache.version();
        assertTrue(added > registered);
        cache.touch();
        assertTrue(cache.version() > added);
    }
}
