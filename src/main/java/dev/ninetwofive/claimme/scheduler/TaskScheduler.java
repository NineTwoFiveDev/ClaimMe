package dev.ninetwofive.claimme.scheduler;

import dev.ninetwofive.claimme.util.ServerPlatform;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The only way ClaimMe schedules work. No other class may call {@code Bukkit.getScheduler()} or the
 * Folia schedulers directly.
 *
 * <p>The API mirrors Folia's four scheduler kinds, because Folia's model is the stricter one:</p>
 * <ul>
 *   <li><b>Global</b> tasks run on the global region thread (Folia) or the main thread (Paper). Use them
 *       for world-independent state such as weather, time, or console commands.</li>
 *   <li><b>Region</b> tasks ({@code runAtLocation}, {@code runAtChunk}) run on the thread that owns that
 *       chunk. Use them to read or change blocks.</li>
 *   <li><b>Entity</b> tasks ({@code runAtEntity}) follow an entity across regions and stop when it is
 *       removed. Use them for anything touching a player or mob: inventories, messages, teleports.</li>
 *   <li><b>Async</b> tasks run on a worker pool and must never touch world or entity state. Use them for
 *       database and file I/O.</li>
 * </ul>
 *
 * <p>On Paper every non-async task runs on the main thread, so code written against this interface is
 * correct on both platforms. Delays and periods for region, entity and global tasks are in server ticks
 * (20 per second); async tasks use wall-clock time.</p>
 *
 * <p>All methods are safe to call from any thread.</p>
 */
public interface TaskScheduler {

    /**
     * Creates the scheduler for the running platform.
     *
     * @param plugin the owning plugin
     * @return a {@link FoliaTaskScheduler} on Folia, otherwise a {@link PaperTaskScheduler}
     */
    static @NotNull TaskScheduler create(@NotNull Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        return switch (ServerPlatform.current()) {
            case FOLIA -> new FoliaTaskScheduler(plugin);
            case PAPER -> new PaperTaskScheduler(plugin);
        };
    }

    /**
     * Returns the platform this scheduler targets.
     *
     * @return the platform
     */
    @NotNull ServerPlatform platform();

    /**
     * Returns whether the server is running Folia.
     *
     * @return {@code true} on Folia
     */
    default boolean isFolia() {
        return platform() == ServerPlatform.FOLIA;
    }

    // ------------------------------------------------------------------ global

    /**
     * Runs a task on the global region on the next tick.
     *
     * @param task the task
     * @return a handle to the task
     */
    @NotNull TaskHandle runGlobal(@NotNull Runnable task);

    /**
     * Runs a task on the global region after a delay.
     *
     * @param task       the task
     * @param delayTicks delay in ticks; values below 1 run on the next tick
     * @return a handle to the task
     */
    @NotNull TaskHandle runGlobalLater(@NotNull Runnable task, long delayTicks);

    /**
     * Runs a task on the global region repeatedly.
     *
     * @param task        the task
     * @param delayTicks  initial delay in ticks; values below 1 start on the next tick
     * @param periodTicks period in ticks; values below 1 are treated as 1
     * @return a handle to the task
     */
    @NotNull TaskHandle runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ async

    /**
     * Runs a task off the server threads immediately.
     *
     * @param task the task; must not touch worlds, chunks or entities
     * @return a handle to the task
     */
    @NotNull TaskHandle runAsync(@NotNull Runnable task);

    /**
     * Runs a task off the server threads after a delay.
     *
     * @param task  the task; must not touch worlds, chunks or entities
     * @param delay the delay; negative values are treated as 0
     * @param unit  the unit of {@code delay}
     * @return a handle to the task
     */
    @NotNull TaskHandle runAsyncLater(@NotNull Runnable task, long delay, @NotNull TimeUnit unit);

    /**
     * Runs a task off the server threads repeatedly.
     *
     * @param task   the task; must not touch worlds, chunks or entities
     * @param delay  the initial delay; negative values are treated as 0
     * @param period the period; values below 1 are treated as 1
     * @param unit   the unit of {@code delay} and {@code period}
     * @return a handle to the task
     */
    @NotNull TaskHandle runAsyncTimer(@NotNull Runnable task, long delay, long period, @NotNull TimeUnit unit);

    // ------------------------------------------------------------------ region (location)

    /**
     * Runs a task on the region that owns {@code location} on the next tick.
     *
     * @param location a location with a non-null world
     * @param task     the task
     * @return a handle to the task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull TaskHandle runAtLocation(@NotNull Location location, @NotNull Runnable task);

    /**
     * Runs a task on the region that owns {@code location} after a delay.
     *
     * @param location   a location with a non-null world
     * @param task       the task
     * @param delayTicks delay in ticks; values below 1 run on the next tick
     * @return a handle to the task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull TaskHandle runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks);

    /**
     * Runs a task on the region that owns {@code location} repeatedly.
     *
     * @param location    a location with a non-null world
     * @param task        the task
     * @param delayTicks  initial delay in ticks; values below 1 start on the next tick
     * @param periodTicks period in ticks; values below 1 are treated as 1
     * @return a handle to the task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull TaskHandle runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                           long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ region (chunk)

    /**
     * Runs a task on the region that owns the given chunk on the next tick.
     *
     * @param world  the world
     * @param chunkX chunk X coordinate (block X &gt;&gt; 4)
     * @param chunkZ chunk Z coordinate (block Z &gt;&gt; 4)
     * @param task   the task
     * @return a handle to the task
     */
    @NotNull TaskHandle runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task);

    /**
     * Runs a task on the region that owns the given chunk after a delay.
     *
     * @param world      the world
     * @param chunkX     chunk X coordinate
     * @param chunkZ     chunk Z coordinate
     * @param task       the task
     * @param delayTicks delay in ticks; values below 1 run on the next tick
     * @return a handle to the task
     */
    @NotNull TaskHandle runAtChunkLater(@NotNull World world, int chunkX, int chunkZ,
                                        @NotNull Runnable task, long delayTicks);

    /**
     * Runs a task on the region that owns the given chunk repeatedly.
     *
     * @param world       the world
     * @param chunkX      chunk X coordinate
     * @param chunkZ      chunk Z coordinate
     * @param task        the task
     * @param delayTicks  initial delay in ticks; values below 1 start on the next tick
     * @param periodTicks period in ticks; values below 1 are treated as 1
     * @return a handle to the task
     */
    @NotNull TaskHandle runAtChunkTimer(@NotNull World world, int chunkX, int chunkZ,
                                        @NotNull Runnable task, long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ entity

    /**
     * Runs a task on whichever thread owns {@code entity} on the next tick.
     *
     * <p>If the entity is removed before the task runs (a player logs out, a mob despawns), the task is
     * cancelled and {@code retired} runs instead, on an unspecified server thread that must not be assumed
     * to own any region.</p>
     *
     * @param entity  the entity to follow
     * @param task    the task
     * @param retired called instead of the task if the entity is removed, or {@code null}
     * @return a handle to the task; already done if the entity was removed before scheduling
     */
    @NotNull TaskHandle runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired);

    /**
     * Runs a task on whichever thread owns {@code entity} after a delay.
     *
     * @param entity     the entity to follow
     * @param task       the task
     * @param retired    called instead of the task if the entity is removed, or {@code null}
     * @param delayTicks delay in ticks; values below 1 run on the next tick
     * @return a handle to the task; already done if the entity was removed before scheduling
     * @see #runAtEntity(Entity, Runnable, Runnable)
     */
    @NotNull TaskHandle runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                         @Nullable Runnable retired, long delayTicks);

    /**
     * Runs a task on whichever thread owns {@code entity} repeatedly, until cancelled or until the entity
     * is removed (in which case {@code retired} runs once).
     *
     * @param entity      the entity to follow
     * @param task        the task
     * @param retired     called once if the entity is removed, or {@code null}
     * @param delayTicks  initial delay in ticks; values below 1 start on the next tick
     * @param periodTicks period in ticks; values below 1 are treated as 1
     * @return a handle to the task; already done if the entity was removed before scheduling
     * @see #runAtEntity(Entity, Runnable, Runnable)
     */
    @NotNull TaskHandle runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                         @Nullable Runnable retired, long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ thread ownership

    /**
     * Returns whether the current thread is the global region thread (Folia) or the main thread (Paper).
     *
     * @return {@code true} if global state may be touched from here
     */
    boolean isGlobalThread();

    /**
     * Returns whether the current thread owns the region containing {@code location}.
     *
     * @param location a location with a non-null world
     * @return {@code true} if blocks at the location may be touched from here
     */
    boolean isOwnedByCurrentRegion(@NotNull Location location);

    /**
     * Returns whether the current thread owns the region containing the given chunk.
     *
     * @param world  the world
     * @param chunkX chunk X coordinate
     * @param chunkZ chunk Z coordinate
     * @return {@code true} if the chunk may be touched from here
     */
    boolean isOwnedByCurrentRegion(@NotNull World world, int chunkX, int chunkZ);

    /**
     * Returns whether the current thread owns {@code entity}.
     *
     * @param entity the entity
     * @return {@code true} if the entity may be touched from here
     */
    boolean isOwnedByCurrentRegion(@NotNull Entity entity);

    // ------------------------------------------------------------------ convenience

    /**
     * Runs {@code task} immediately if the current thread owns {@code location}, otherwise schedules it on
     * the owning region. Use this from event handlers to avoid a one-tick delay where possible.
     *
     * @param location a location with a non-null world
     * @param task     the task
     */
    default void executeAtLocation(@NotNull Location location, @NotNull Runnable task) {
        if (isOwnedByCurrentRegion(location)) {
            task.run();
        } else {
            runAtLocation(location, task);
        }
    }

    /**
     * Runs {@code task} immediately if the current thread owns {@code entity}, otherwise schedules it on
     * the entity's thread.
     *
     * @param entity the entity
     * @param task   the task
     */
    default void executeAtEntity(@NotNull Entity entity, @NotNull Runnable task) {
        if (isOwnedByCurrentRegion(entity)) {
            task.run();
        } else {
            runAtEntity(entity, task, null);
        }
    }

    /**
     * Returns an {@link Executor} that runs work asynchronously, for use with {@link CompletableFuture}.
     *
     * @return the async executor
     */
    default @NotNull Executor asyncExecutor() {
        return this::runAsync;
    }

    /**
     * Returns an {@link Executor} that runs work on the global region.
     *
     * @return the global executor
     */
    default @NotNull Executor globalExecutor() {
        return this::runGlobal;
    }

    /**
     * Returns an {@link Executor} that runs work on the region owning {@code location}.
     *
     * @param location a location with a non-null world; it is copied, so later changes do not matter
     * @return the region executor
     */
    default @NotNull Executor locationExecutor(@NotNull Location location) {
        Location copy = location.clone();
        return task -> runAtLocation(copy, task);
    }

    /**
     * Returns an {@link Executor} that runs work on the thread owning {@code entity}.
     *
     * <p>Work submitted after the entity is removed is dropped, so a {@link CompletableFuture} stage using
     * this executor never runs for a player who logged out. That is usually the desired behaviour for
     * replying to a player after a database call.</p>
     *
     * @param entity the entity
     * @return the entity executor
     */
    default @NotNull Executor entityExecutor(@NotNull Entity entity) {
        return task -> runAtEntity(entity, task, null);
    }

    /**
     * Computes a value asynchronously.
     *
     * @param supplier the computation; must not touch worlds, chunks or entities
     * @param <T>      the result type
     * @return a future completed with the result, or exceptionally if the supplier throws
     */
    default <T> @NotNull CompletableFuture<T> supplyAsync(@NotNull Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(supplier, asyncExecutor());
    }

    /**
     * Cancels every task this scheduler created. Called from {@code onDisable}.
     */
    void shutdown();
}
