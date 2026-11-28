package dev.ninetwofive.claimme.scheduler;

import dev.ninetwofive.claimme.util.ServerPlatform;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link TaskScheduler} backed by Folia's regionised schedulers: {@link GlobalRegionScheduler},
 * {@link RegionScheduler}, {@link AsyncScheduler} and the per-entity
 * {@link io.papermc.paper.threadedregions.scheduler.EntityScheduler}.
 *
 * <p>Folia rejects delays below one tick for delayed and repeating tasks, so those are clamped.</p>
 */
public final class FoliaTaskScheduler extends AbstractTaskScheduler {

    private final GlobalRegionScheduler globalScheduler;
    private final RegionScheduler regionScheduler;
    private final AsyncScheduler asyncScheduler;

    /**
     * Creates a Folia scheduler. Use {@link TaskScheduler#create(Plugin)} instead of calling this directly.
     *
     * @param plugin the owning plugin
     */
    FoliaTaskScheduler(@NotNull Plugin plugin) {
        super(plugin);
        this.globalScheduler = Bukkit.getGlobalRegionScheduler();
        this.regionScheduler = Bukkit.getRegionScheduler();
        this.asyncScheduler = Bukkit.getAsyncScheduler();
    }

    @Override
    public @NotNull ServerPlatform platform() {
        return ServerPlatform.FOLIA;
    }

    // ------------------------------------------------------------------ global

    @Override
    public @NotNull TaskHandle runGlobal(@NotNull Runnable task) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, globalScheduler.run(plugin, t -> body.run())));
    }

    @Override
    public @NotNull TaskHandle runGlobalLater(@NotNull Runnable task, long delayTicks) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked,
                globalScheduler.runDelayed(plugin, t -> body.run(), atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, globalScheduler.runAtFixedRate(plugin, t -> body.run(),
                atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ async

    @Override
    public @NotNull TaskHandle runAsync(@NotNull Runnable task) {
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, asyncScheduler.runNow(plugin, t -> body.run())));
    }

    @Override
    public @NotNull TaskHandle runAsyncLater(@NotNull Runnable task, long delay, @NotNull TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked,
                asyncScheduler.runDelayed(plugin, t -> body.run(), Math.max(0L, delay), unit)));
    }

    @Override
    public @NotNull TaskHandle runAsyncTimer(@NotNull Runnable task, long delay, long period, @NotNull TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, asyncScheduler.runAtFixedRate(plugin, t -> body.run(),
                Math.max(0L, delay), Math.max(1L, period), unit)));
    }

    // ------------------------------------------------------------------ region (location)

    @Override
    public @NotNull TaskHandle runAtLocation(@NotNull Location location, @NotNull Runnable task) {
        requireWorld(location);
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, regionScheduler.run(plugin, location, t -> body.run())));
    }

    @Override
    public @NotNull TaskHandle runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks) {
        requireWorld(location);
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked,
                regionScheduler.runDelayed(plugin, location, t -> body.run(), atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                                  long delayTicks, long periodTicks) {
        requireWorld(location);
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, regionScheduler.runAtFixedRate(plugin, location,
                t -> body.run(), atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ region (chunk)

    @Override
    public @NotNull TaskHandle runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task) {
        Objects.requireNonNull(world, "world");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked,
                regionScheduler.run(plugin, world, chunkX, chunkZ, t -> body.run())));
    }

    @Override
    public @NotNull TaskHandle runAtChunkLater(@NotNull World world, int chunkX, int chunkZ,
                                               @NotNull Runnable task, long delayTicks) {
        Objects.requireNonNull(world, "world");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, regionScheduler.runDelayed(plugin, world, chunkX, chunkZ,
                t -> body.run(), atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runAtChunkTimer(@NotNull World world, int chunkX, int chunkZ,
                                               @NotNull Runnable task, long delayTicks, long periodTicks) {
        Objects.requireNonNull(world, "world");
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        return schedule(tracked, () -> bind(tracked, regionScheduler.runAtFixedRate(plugin, world, chunkX, chunkZ,
                t -> body.run(), atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ entity

    @Override
    public @NotNull TaskHandle runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        Runnable onRetired = tracked.wrapRetired(retired);
        return schedule(tracked, () -> bindEntity(tracked, onRetired,
                entity.getScheduler().run(plugin, t -> body.run(), onRetired)));
    }

    @Override
    public @NotNull TaskHandle runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                                @Nullable Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(false);
        Runnable body = tracked.wrap(task);
        Runnable onRetired = tracked.wrapRetired(retired);
        return schedule(tracked, () -> bindEntity(tracked, onRetired,
                entity.getScheduler().runDelayed(plugin, t -> body.run(), onRetired, atLeastOneTick(delayTicks))));
    }

    @Override
    public @NotNull TaskHandle runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                                @Nullable Runnable retired, long delayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        TrackedTask tracked = track(true);
        Runnable body = tracked.wrap(task);
        Runnable onRetired = tracked.wrapRetired(retired);
        return schedule(tracked, () -> bindEntity(tracked, onRetired, entity.getScheduler().runAtFixedRate(plugin,
                t -> body.run(), onRetired, atLeastOneTick(delayTicks), atLeastOneTick(periodTicks))));
    }

    // ------------------------------------------------------------------ thread ownership

    @Override
    public boolean isGlobalThread() {
        return Bukkit.isGlobalTickThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Location location) {
        requireWorld(location);
        return Bukkit.isOwnedByCurrentRegion(location);
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull World world, int chunkX, int chunkZ) {
        Objects.requireNonNull(world, "world");
        return Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        Objects.requireNonNull(entity, "entity");
        return Bukkit.isOwnedByCurrentRegion(entity);
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void shutdown() {
        super.shutdown();
        globalScheduler.cancelTasks(plugin);
        asyncScheduler.cancelTasks(plugin);
    }

    // ------------------------------------------------------------------ helpers

    private static void bind(@NotNull TrackedTask tracked, @NotNull ScheduledTask scheduled) {
        tracked.bind(scheduled::cancel);
    }

    /**
     * Binds an entity task. Folia returns {@code null} when the entity is already removed, in which case the
     * retired callback is run now so callers see the same behaviour as removal after scheduling.
     */
    private static void bindEntity(@NotNull TrackedTask tracked, @NotNull Runnable onRetired,
                                   @Nullable ScheduledTask scheduled) {
        if (scheduled == null) {
            onRetired.run();
            return;
        }
        tracked.bind(scheduled::cancel);
    }
}
