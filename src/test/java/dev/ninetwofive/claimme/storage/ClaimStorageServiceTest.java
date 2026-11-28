package dev.ninetwofive.claimme.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.cache.ClaimCache.ChunkRemoval;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.sql.SqliteClaimRepository;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClaimStorageServiceTest {

    private static final UUID WORLD = UUID.randomUUID();
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Logger LOGGER = Logger.getLogger("ClaimMeTest");

    /** The service only needs a scheduler for the autosave timer, which these tests do not start. */
    private static final TaskScheduler NO_SCHEDULER = (TaskScheduler) Proxy.newProxyInstance(
            TaskScheduler.class.getClassLoader(), new Class<?>[] {TaskScheduler.class}, (proxy, method, args) -> {
                throw new UnsupportedOperationException("not used in this test: " + method.getName());
            });

    @TempDir
    Path folder;

    private ClaimStorageService open(ClaimCache cache) {
        return new ClaimStorageService(new SqliteClaimRepository(folder.resolve("claims.db"), LOGGER), cache,
                NO_SCHEDULER, LOGGER);
    }

    @Test
    void changesSurviveARestart() {
        ClaimCache cache = new ClaimCache();
        ClaimStorageService service = open(cache);
        assertEquals(0, service.loadIntoCache(TIMEOUT));

        UUID owner = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        Claim claim = Claim.create(owner, WORLD, "Home", 0);
        cache.register(claim);
        cache.addChunk(claim, new ClaimChunk(WORLD, 0, 0));
        cache.addChunk(claim, new ClaimChunk(WORLD, 0, 1));
        assertEquals(1, service.saveDirty().join());
        assertEquals(0, service.saveDirty().join(), "nothing changed since the last save");

        claim.setRole(friend, ClaimRole.TRUSTED);
        claim.setFlag(ClaimFlag.PVP, true);
        // Not saved explicitly: shutdown must flush it.
        service.shutdown(TIMEOUT);

        ClaimCache reloaded = new ClaimCache();
        ClaimStorageService second = open(reloaded);
        assertEquals(1, second.loadIntoCache(TIMEOUT));
        Claim loaded = reloaded.getClaimAt(WORLD, 0, 1);
        assertEquals(claim.id(), loaded.id());
        assertEquals(ClaimRole.TRUSTED, loaded.roleOf(friend));
        assertTrue(loaded.flag(ClaimFlag.PVP));
        assertFalse(loaded.isDirty(), "freshly loaded claims match storage");
        assertEquals(2, reloaded.chunkCountOwnedBy(owner));
        second.shutdown(TIMEOUT);
    }

    @Test
    void removingTheLastChunkDeletesTheClaim() {
        ClaimCache cache = new ClaimCache();
        ClaimStorageService service = open(cache);
        service.loadIntoCache(TIMEOUT);
        Claim claim = Claim.create(UUID.randomUUID(), WORLD, "Tiny", 0);
        ClaimChunk only = new ClaimChunk(WORLD, 7, 7);
        cache.register(claim);
        cache.addChunk(claim, only);
        service.save(claim).join();

        assertEquals(ChunkRemoval.CLAIM_DELETED, service.removeChunk(claim, only));
        service.shutdown(TIMEOUT);

        ClaimCache reloaded = new ClaimCache();
        ClaimStorageService second = open(reloaded);
        assertEquals(0, second.loadIntoCache(TIMEOUT));
        second.shutdown(TIMEOUT);
    }

    @Test
    void deletedClaimsAreNotResurrectedByAutosave() {
        ClaimCache cache = new ClaimCache();
        ClaimStorageService service = open(cache);
        service.loadIntoCache(TIMEOUT);
        Claim claim = Claim.create(UUID.randomUUID(), WORLD, "Doomed", 0);
        cache.register(claim);
        cache.addChunk(claim, new ClaimChunk(WORLD, 1, 1));
        service.save(claim).join();
        claim.setName("Renamed");
        service.delete(claim).join();
        assertEquals(0, service.saveDirty().join(), "unregistered claims are not saved");
        service.shutdown(TIMEOUT);

        ClaimStorageService second = open(new ClaimCache());
        assertEquals(0, second.loadIntoCache(TIMEOUT));
        second.shutdown(TIMEOUT);
    }
}
