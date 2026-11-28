package dev.ninetwofive.claimme.storage;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.cache.ClaimCache.ChunkRemoval;
import dev.ninetwofive.claimme.cache.ClaimCache.IndexResult;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.scheduler.TaskHandle;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the {@link ClaimCache} and the {@link ClaimRepository} in step.
 *
 * <p>All claims are loaded into memory once at startup. After that the cache is the source of truth and the
 * database only receives writes: changed claims are saved in batches on an autosave timer (and on demand
 * with {@link #save(Claim)}), deletions are written immediately, and everything still unsaved is flushed on
 * shutdown. No method here blocks a server thread except {@link #loadIntoCache} and {@link #shutdown}, which
 * run during enable and disable.</p>
 */
public final class ClaimStorageService {

    private final ClaimRepository repository;
    private final ClaimCache cache;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private volatile @Nullable TaskHandle autosaveTask;

    /**
     * Creates the service.
     *
     * @param repository the database
     * @param cache      the in-memory index
     * @param scheduler  the platform scheduler, for the autosave timer
     * @param logger     the plugin logger
     */
    public ClaimStorageService(@NotNull ClaimRepository repository, @NotNull ClaimCache cache,
                               @NotNull TaskScheduler scheduler, @NotNull Logger logger) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Migrates the schema and loads every claim into the cache, blocking until done. Call once from
     * {@code onEnable}, before any listener is registered, so protection is never off.
     *
     * @param timeout how long to wait for the database
     * @return the number of claims loaded
     * @throws StorageException if migration or loading fails or times out
     */
    public int loadIntoCache(@NotNull Duration timeout) {
        await(repository.initialize(), timeout, "migrating the database");
        List<ClaimSnapshot> stored = await(repository.loadAll(), timeout, "loading claims");
        int loaded = 0;
        for (ClaimSnapshot snapshot : stored) {
            if (snapshot.chunks().isEmpty()) {
                logger.warning("Skipping claim " + snapshot.id() + " (" + snapshot.name() + "): it has no chunks.");
                continue;
            }
            IndexResult result = cache.register(snapshot.toClaim());
            if (result instanceof IndexResult.Conflict conflict) {
                logger.warning("Skipping claim " + snapshot.id() + ": chunk " + conflict.chunk().x() + ","
                        + conflict.chunk().z() + " already belongs to claim " + conflict.existing().id() + ".");
            } else if (result.isSuccess()) {
                loaded++;
            }
        }
        return loaded;
    }

    /**
     * Starts saving changed claims every {@code intervalSeconds}. Calling it again replaces the timer.
     *
     * @param intervalSeconds the autosave interval
     */
    public void startAutosave(int intervalSeconds) {
        stopAutosave();
        long interval = Math.max(1, intervalSeconds);
        this.autosaveTask = scheduler.runAsyncTimer(() -> saveDirty().exceptionally(error -> null),
                interval, interval, TimeUnit.SECONDS);
    }

    /**
     * Saves every claim that changed since it was last saved, in one transaction. Claims whose save fails
     * are marked dirty again so the next autosave retries them.
     *
     * @return a future with the number of claims saved
     */
    public @NotNull CompletableFuture<Integer> saveDirty() {
        List<Claim> dirty = new ArrayList<>();
        List<ClaimSnapshot> snapshots = new ArrayList<>();
        for (Claim claim : cache.allClaims()) {
            if (claim.consumeDirty()) {
                dirty.add(claim);
                snapshots.add(ClaimSnapshot.of(claim, claim.consumeChunksDirty()));
            }
        }
        if (snapshots.isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        return repository.saveAll(snapshots)
                .thenApply(ignored -> snapshots.size())
                .whenComplete((count, error) -> {
                    if (error != null) {
                        for (int i = 0; i < dirty.size(); i++) {
                            dirty.get(i).markDirty();
                            if (snapshots.get(i).chunksChanged()) {
                                dirty.get(i).markChunksDirty();
                            }
                        }
                        logger.log(Level.WARNING, "Autosave of " + dirty.size()
                                + " claims failed; they will be retried.", error);
                    }
                });
    }

    /**
     * Saves one claim now, for changes that should not wait for the autosave, such as a new claim.
     *
     * @param claim the claim
     * @return a future completed once committed
     */
    public @NotNull CompletableFuture<Void> save(@NotNull Claim claim) {
        Objects.requireNonNull(claim, "claim");
        claim.consumeDirty();
        boolean chunksChanged = claim.consumeChunksDirty();
        return repository.save(ClaimSnapshot.of(claim, chunksChanged)).whenComplete((ignored, error) -> {
            if (error != null) {
                claim.markDirty();
                if (chunksChanged) {
                    claim.markChunksDirty();
                }
            }
        });
    }

    /**
     * Removes a claim from the cache, then from the database.
     *
     * @param claim the claim
     * @return a future completed once the deletion is committed
     */
    public @NotNull CompletableFuture<Void> delete(@NotNull Claim claim) {
        Objects.requireNonNull(claim, "claim");
        cache.unregister(claim);
        return repository.delete(claim.id());
    }

    /**
     * Removes one chunk from a claim. If it was the claim's last chunk, the claim is deleted from the
     * database as well; otherwise the change is saved by the next autosave.
     *
     * @param claim the claim
     * @param chunk the chunk
     * @return what happened to the claim
     */
    public @NotNull ChunkRemoval removeChunk(@NotNull Claim claim, @NotNull ClaimChunk chunk) {
        ChunkRemoval removal = cache.removeChunk(claim, chunk);
        if (removal == ChunkRemoval.CLAIM_DELETED) {
            repository.delete(claim.id());
        }
        return removal;
    }

    /**
     * Returns the repository's description, for logs and {@code /claimadmin version}.
     *
     * @return the description
     */
    public @NotNull String describe() {
        return repository.describe();
    }

    /**
     * Stops autosaving, writes every unsaved claim and closes the database, blocking for up to
     * {@code timeout}. Call from {@code onDisable}.
     *
     * @param timeout how long to wait for the final save
     */
    public void shutdown(@NotNull Duration timeout) {
        stopAutosave();
        try {
            int saved = await(saveDirty(), timeout, "saving claims on shutdown");
            if (saved > 0) {
                logger.info("Saved " + saved + " changed claims.");
            }
        } catch (StorageException e) {
            logger.log(Level.SEVERE, e.getMessage(), e);
        } finally {
            repository.close();
        }
    }

    private void stopAutosave() {
        TaskHandle task = autosaveTask;
        if (task != null) {
            task.cancel();
            autosaveTask = null;
        }
    }

    private static <T> T await(@NotNull CompletableFuture<T> future, @NotNull Duration timeout, @NotNull String what) {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new StorageException("Timed out after " + timeout.toSeconds() + "s " + what, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof StorageException storage) {
                throw storage;
            }
            throw new StorageException("Failed " + what + ": " + cause.getMessage(), cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("Interrupted while " + what, e);
        }
    }
}
