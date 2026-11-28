package dev.ninetwofive.claimme.storage;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNull;

/**
 * Persistent storage for claims. Every method is non-blocking: work runs on the repository's own database
 * threads and the returned future completes there. Never call {@code join()} on these futures from a
 * server thread except during startup and shutdown.
 *
 * <p>Operations are applied in the order they are submitted: a delete queued after a save always wins, and
 * a load sees every write queued before it.</p>
 */
public interface ClaimRepository extends AutoCloseable {

    /**
     * Connects, then creates or upgrades the schema to the latest version.
     *
     * @return a future completed once the schema is current
     */
    @NotNull CompletableFuture<Void> initialize();

    /**
     * Reads every claim with its chunks and members.
     *
     * @return a future with all stored claims
     */
    @NotNull CompletableFuture<List<ClaimSnapshot>> loadAll();

    /**
     * Inserts or replaces one claim, including its chunks and members, in a single transaction.
     *
     * @param claim the claim to store
     * @return a future completed once committed
     */
    @NotNull CompletableFuture<Void> save(@NotNull ClaimSnapshot claim);

    /**
     * Inserts or replaces several claims in a single transaction.
     *
     * @param claims the claims to store
     * @return a future completed once committed
     */
    @NotNull CompletableFuture<Void> saveAll(@NotNull Collection<ClaimSnapshot> claims);

    /**
     * Deletes a claim with its chunks and members. Deleting a claim that does not exist succeeds.
     *
     * @param claimId the claim id
     * @return a future completed once committed
     */
    @NotNull CompletableFuture<Void> delete(@NotNull UUID claimId);

    /**
     * Returns the schema version currently applied to the database.
     *
     * @return a future with the version, 0 if the schema has never been created
     */
    @NotNull CompletableFuture<Integer> schemaVersion();

    /**
     * Returns a short description for logs, for example {@code SQLite (claims.db)}.
     *
     * @return the description
     */
    @NotNull String describe();

    /**
     * Waits for queued writes to finish (up to a timeout), then closes the connection pool. Further calls
     * fail with {@link StorageException}.
     */
    @Override
    void close();
}
