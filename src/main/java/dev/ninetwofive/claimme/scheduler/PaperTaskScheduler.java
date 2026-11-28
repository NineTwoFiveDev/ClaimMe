package dev.ninetwofive.claimme.scheduler;

import dev.ninetwofive.claimme.util.ServerPlatform;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link TaskScheduler} for Paper, Purpur and other single-main-thread servers.
 *
 * <p>This is the one class in ClaimMe allowed to use {@link BukkitScheduler}. Global, region and entity
 * tasks all run on the main thread. Entity tasks reproduce Folia's semantics: if the entity is no longer
 * valid when the task is due, the task is cancelled and the retired callback runs instead.</p>
 *
 * <p>Async delays are converted from wall-clock time to ticks, rounding up, because the Bukkit scheduler
 * only counts ticks.</p>
 */
public final class PaperTaskScheduler extends AbstractTaskScheduler {

    private final BukkitScheduler scheduler;

    /**
     * Creates a Paper scheduler. Use {@link TaskScheduler#create(Plugin)} instead of calling this directly.
     *
     * @param plugin the owning plugin
     */
    PaperTaskScheduler(@NotNull Plugin plugin) {
        super(plugin);
        this.scheduler = Bukkit.getScheduler();
    }

    @Override
    public @NotNull ServerPlatform platform() {
        return ServerPlatform.PAPER;
    }

    // ------------------------------------------------------------------ global

    @Override
    public @NotNull TaskHandle runGlobal(@NotNull Runnable task) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, scheduler.runTask(plugin, body)));
    }

    @Override
    public @NotNull TaskHandle runGlobalLater(@NotNull Runnable task, long delayTicks) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, scheduler.runTaskLater(plugin, body, atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked,
                scheduler.runTaskTimer(plugin, body, atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ async

    @Override
    public @NotNull TaskHandle runAsync(@NotNull Runnable task) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, scheduler.runTaskAsynchronously(plugin, body)));
    }

    @Override
    public @NotNull TaskHandle runAsyncLater(@NotNull Runnable task, long delay, @NotNull TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        long ticks = toTicks(delay, unit, 0L);
        return schedule(tracked, () -> bind(tracked, scheduler.runTaskLaterAsynchronously(plugin, body, ticks)));
    }

    @Override
    public @NotNull TaskHandle runAsyncTimer(@NotNull Runnable task, long delay, long period, @NotNull TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        long delayTicks = toTicks(delay, unit, 0L);
        long periodTicks = toTicks(period, unit, 1L);
        return schedule(tracked, () -> bind(tracked,
                scheduler.runTaskTimerAsynchronously(plugin, body, delayTicks, periodTicks)));
    }

    // ------------------------------------------------------------------ region (location)

    @Override
    public @NotNull TaskHandle runAtLocation(@NotNull Location location, @NotNull Runnable task) {
        requireWorld(location);
        return runGlobal(task);
    }

    @Override
    public @NotNull TaskHandle runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks) {
        requireWorld(location);
        return runGlobalLater(task, delayTicks);
    }

    @Override
    public @NotNull TaskHandle runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                                  long delayTicks, long periodTicks) {
        requireWorld(location);
        return runGlobalTimer(task, delayTicks, periodTicks);
    }

    // ------------------------------------------------------------------ region (chunk)

    @Override
    public @NotNull TaskHandle runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task) {
        Objects.requireNonNull(world, "world");
        return runGlobal(task);
    }

    @Override
    public @NotNull TaskHandle runAtChunkLater(@NotNull World world, int chunkX, int chunkZ,
                                               @NotNull Runnable task, long delayTicks) {
        Objects.requireNonNull(world, "world");
        return runGlobalLater(task, delayTicks);
    }

    @Override
    public @NotNull TaskHandle runAtChunkTimer(@NotNull World world, int chunkX, int chunkZ,
                                               @NotNull Runnable task, long delayTicks, long periodTicks) {
        Objects.requireNonNull(world, "world");
        return runGlobalTimer(task, delayTicks, periodTicks);
    }

    // ------------------------------------------------------------------ entity

    @Override
    public @NotNull TaskHandle runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(false);
        Runnable onRetired = tracked.wrapRetired(retired);
        if (!isAlive(entity)) {
            onRetired.run();
            return tracked;
        }
        Runnable body = tracked.wrap(entityGuard(entity, task, onRetired));
        return schedule(tracked, () -> bind(tracked, scheduler.runTask(plugin, body)));
    }

    @Override
    public @NotNull TaskHandle runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                                @Nullable Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(false);
        Runnable onRetired = tracked.wrapRetired(retired);
        if (!isAlive(entity)) {
            onRetired.run();
            return tracked;
        }
        Runnable body = tracked.wrap(entityGuard(entity, task, onRetired));
        return schedule(tracked, () -> bind(tracked, scheduler.runTaskLater(plugin, body, atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                                @Nullable Runnable retired, long delayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(true);
        Runnable onRetired = tracked.wrapRetired(retired);
        if (!isAlive(entity)) {
            onRetired.run();
            return tracked;
        }
        Runnable guarded = () -> {
            if (isAlive(entity)) {
                task.run();
            } else {
                // Stop the Bukkit timer first so it never fires again, then report retirement once.
                tracked.cancelPlatformOnly();
                onRetired.run();
            }
        };
        Runnable body = tracked.wrap(guarded);
        return schedule(tracked, () -> bind(tracked,
                scheduler.runTaskTimer(plugin, body, atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ thread ownership

    @Override
    public boolean isGlobalThread() {
        return Bukkit.isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Location location) {
        requireWorld(location);
        return Bukkit.isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull World world, int chunkX, int chunkZ) {
        Objects.requireNonNull(world, "world");
        return Bukkit.isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        Objects.requireNonNull(entity, "entity");
        return Bukkit.isPrimaryThread();
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void shutdown() {
        super.shutdown();
        scheduler.cancelTasks(plugin);
    }

    // ------------------------------------------------------------------ helpers

    private static void bind(@NotNull TrackedTask tracked, @NotNull BukkitTask task) {
        tracked.bind(task::cancel);
    }

    /**
     * Wraps a one-shot entity task so the retired callback runs instead if the entity was removed while the
     * task was waiting.
     */
    private static @NotNull Runnable entityGuard(@NotNull Entity entity, @NotNull Runnable task,
                                                 @NotNull Runnable onRetired) {
        return () -> {
            if (isAlive(entity)) {
                task.run();
            } else {
                onRetired.run();
            }
        };
    }

    /**
     * Matches Folia's retirement rule: players retire when they disconnect (not when they die and wait to
     * respawn); other entities retire when they are removed from the world.
     */
    private static boolean isAlive(@NotNull Entity entity) {
        if (entity instanceof Player player) {
            return player.isOnline();
        }
        return entity.isValid();
    }

    /**
     * Converts a wall-clock duration to server ticks, rounding up so a task never runs early.
     */
    private static long toTicks(long amount, @NotNull TimeUnit unit, long minimum) {
        long millis = unit.toMillis(Math.max(0L, amount));
        long ticks = (millis + MILLIS_PER_TICK - 1) / MILLIS_PER_TICK;
        return Math.max(minimum, ticks);
    }
}
