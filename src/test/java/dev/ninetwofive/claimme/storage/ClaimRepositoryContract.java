package dev.ninetwofive.claimme.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.storage.sql.Migrations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link ClaimRepository} must have. Subclasses provide a fresh, empty database.
 */
abstract class ClaimRepositoryContract {

    protected static final UUID WORLD = UUID.randomUUID();
    private final List<ClaimRepository> opened = new ArrayList<>();
    protected ClaimRepository repository;

    /** Opens a repository on the test database. May be called more than once per test. */
    protected abstract ClaimRepository open();

    /** Drops everything from the test database. */
    protected abstract void wipe() throws Exception;

    @BeforeEach
    void setUp() throws Exception {
        wipe();
        repository = openTracked();
        get(repository.initialize());
    }

    @AfterEach
    void tearDown() {
        opened.forEach(ClaimRepository::close);
        opened.clear();
    }

    protected ClaimRepository openTracked() {
        ClaimRepository repo = open();
        opened.add(repo);
        return repo;
    }

    protected static <T> T get(java.util.concurrent.CompletableFuture<T> future) {
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("Database call failed", e);
        }
    }

    private static ClaimSnapshot snapshot(UUID id, UUID owner, String name, int flags, Set<ClaimChunk> chunks,
                                          Map<UUID, ClaimRole> members) {
        return new ClaimSnapshot(id, owner, WORLD, name, flags, false,
                Instant.now().truncatedTo(ChronoUnit.MILLIS), chunks, members);
    }

    private Map<UUID, ClaimSnapshot> loadById() {
        return get(repository.loadAll()).stream().collect(Collectors.toMap(ClaimSnapshot::id, Function.identity()));
    }

    @Test
    void initializeIsIdempotentAndRecordsVersion() {
        assertEquals(Migrations.latestVersion(), get(repository.schemaVersion()));
        ClaimRepository second = openTracked();
        get(second.initialize());
        assertEquals(Migrations.latestVersion(), get(second.schemaVersion()));
    }

    @Test
    void saveAndLoadRoundTripsEveryField() {
        UUID id = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        int flags = ClaimFlag.PVP.bit() | ClaimFlag.VILLAGER_TRADING.bit();
        ClaimSnapshot original = new ClaimSnapshot(id, owner, WORLD, "Base é中🏰", flags, true,
                Instant.ofEpochMilli(1_700_000_000_123L),
                Set.of(new ClaimChunk(WORLD, 0, 0), new ClaimChunk(WORLD, -1, 2147483647)),
                Map.of(friend, ClaimRole.TRUSTED), 1_700_000_500_000L, 1_700_000_400_000L);
        get(repository.save(original));
        assertEquals(List.of(original), get(repository.loadAll()));
    }

    @Test
    void updatesReplaceChunksMembersAndFields() {
        UUID id = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        get(repository.save(snapshot(id, owner, "one", 0,
                Set.of(new ClaimChunk(WORLD, 0, 0), new ClaimChunk(WORLD, 1, 0)), Map.of(a, ClaimRole.TRUSTED))));
        UUID newOwner = UUID.randomUUID();
        ClaimSnapshot updated = new ClaimSnapshot(id, newOwner, WORLD, "two", ClaimFlag.EXPLOSIONS.bit(), false,
                Instant.now().truncatedTo(ChronoUnit.MILLIS), Set.of(new ClaimChunk(WORLD, 1, 0), new ClaimChunk(WORLD, 2, 0)),
                Map.of(b, ClaimRole.TRUSTED));
        get(repository.save(updated));
        ClaimSnapshot loaded = loadById().get(id);
        assertEquals(newOwner, loaded.ownerId());
        assertEquals("two", loaded.name());
        assertEquals(ClaimFlag.EXPLOSIONS.bit(), loaded.flagMask());
        assertEquals(updated.chunks(), loaded.chunks());
        assertEquals(Map.of(b, ClaimRole.TRUSTED), loaded.members());
    }

    @Test
    void chunkMovedBetweenClaimsEndsWithNewOwnerInEitherSaveOrder() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        ClaimChunk contested = new ClaimChunk(WORLD, 5, 5);
        get(repository.save(snapshot(first, UUID.randomUUID(), "a", 0,
                Set.of(contested, new ClaimChunk(WORLD, 5, 6)), Map.of())));
        // The new owner's claim is saved before the old owner's shrink: the upsert must re-point the chunk.
        get(repository.save(snapshot(second, UUID.randomUUID(), "b", 0, Set.of(contested), Map.of())));
        get(repository.save(snapshot(first, UUID.randomUUID(), "a", 0, Set.of(new ClaimChunk(WORLD, 5, 6)), Map.of())));
        Map<UUID, ClaimSnapshot> loaded = loadById();
        assertEquals(Set.of(contested), loaded.get(second).chunks());
        assertEquals(Set.of(new ClaimChunk(WORLD, 5, 6)), loaded.get(first).chunks());
    }

    @Test
    void savesWithoutChunkChangesLeaveChunkRowsAlone() {
        UUID id = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Set<ClaimChunk> chunks = Set.of(new ClaimChunk(WORLD, 0, 0), new ClaimChunk(WORLD, 0, 1));
        get(repository.save(snapshot(id, owner, "before", 0, chunks, Map.of())));
        ClaimSnapshot renamed = new ClaimSnapshot(id, owner, WORLD, "after", ClaimFlag.PVP.bit(), false,
                Instant.now().truncatedTo(ChronoUnit.MILLIS), Set.of(), Map.of(), 0L, 0L, false);
        get(repository.save(renamed));
        ClaimSnapshot loaded = loadById().get(id);
        assertEquals("after", loaded.name());
        assertEquals(ClaimFlag.PVP.bit(), loaded.flagMask());
        assertEquals(chunks, loaded.chunks(), "chunk rows were not touched");
    }

    @Test
    void deleteRemovesClaimWithChildren() {
        UUID keep = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        get(repository.save(snapshot(keep, UUID.randomUUID(), "keep", 0, Set.of(new ClaimChunk(WORLD, 0, 0)), Map.of())));
        get(repository.save(snapshot(gone, UUID.randomUUID(), "gone", 0, Set.of(new ClaimChunk(WORLD, 9, 9)),
                Map.of(UUID.randomUUID(), ClaimRole.TRUSTED))));
        get(repository.delete(gone));
        get(repository.delete(UUID.randomUUID()));
        assertEquals(Set.of(keep), loadById().keySet());
        // The freed chunk can be claimed again without a key conflict.
        get(repository.save(snapshot(UUID.randomUUID(), UUID.randomUUID(), "new", 0, Set.of(new ClaimChunk(WORLD, 9, 9)), Map.of())));
    }

    @Test
    void writesApplyInSubmissionOrder() {
        UUID id = UUID.randomUUID();
        ClaimSnapshot claim = snapshot(id, UUID.randomUUID(), "x", 0, Set.of(new ClaimChunk(WORLD, 3, 3)), Map.of());
        repository.save(claim);
        repository.delete(id);
        repository.save(snapshot(UUID.randomUUID(), UUID.randomUUID(), "y", 0, Set.of(new ClaimChunk(WORLD, 3, 3)), Map.of()));
        Map<UUID, ClaimSnapshot> loaded = loadById();
        assertEquals(1, loaded.size());
        assertTrue(!loaded.containsKey(id), "the delete was not overtaken by the earlier save");
    }

    @Test
    void bulkSaveAndLoad() {
        List<ClaimSnapshot> claims = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            Set<ClaimChunk> chunks = new HashSet<>();
            for (int c = 0; c < 4; c++) {
                chunks.add(new ClaimChunk(WORLD, i, c));
            }
            Map<UUID, ClaimRole> members = new HashMap<>();
            members.put(UUID.randomUUID(), ClaimRole.TRUSTED);
            claims.add(snapshot(UUID.randomUUID(), UUID.randomUUID(), "claim" + i, i, chunks, members));
        }
        get(repository.saveAll(claims));
        Map<UUID, ClaimSnapshot> loaded = loadById();
        assertEquals(1_000, loaded.size());
        for (ClaimSnapshot claim : claims) {
            assertEquals(claim.chunks(), loaded.get(claim.id()).chunks());
            assertEquals(claim.members(), loaded.get(claim.id()).members());
        }
    }

    @Test
    void closedRepositoryRejectsCalls() {
        ClaimRepository repo = openTracked();
        repo.close();
        CompletionException error = assertThrows(CompletionException.class, () -> repo.loadAll().join());
        assertTrue(error.getCause() instanceof StorageException);
    }
}
