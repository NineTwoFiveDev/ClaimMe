package dev.ninetwofive.claimme.scheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Shared bookkeeping for the platform schedulers: argument validation, delay clamping and a registry of
 * live tasks so that {@link #shutdown()} can cancel region and entity tasks, which neither platform can
 * cancel in bulk on its own.
 */
abstract class AbstractTaskScheduler implements TaskScheduler {

    /** Milliseconds in one server tick at the target rate of 20 TPS. */
    protected static final long MILLIS_PER_TICK = 50L;

    protected final Plugin plugin;
    private final Set<TrackedTask> liveTasks = ConcurrentHashMap.newKeySet();

    protected AbstractTaskScheduler(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    /**
     * Creates and registers a new tracked task. It must be registered before the platform task exists.
     *
     * @param repeating whether the task repeats
     * @return the new task handle
     */
    protected final @NotNull TrackedTask track(boolean repeating) {
        TrackedTask task = new TrackedTask(this, repeating);
        liveTasks.add(task);
        return task;
    }

    /**
     * Removes a task from the registry. Called by {@link TrackedTask} when it finishes or is cancelled.
     *
     * @param task the task
     */
    final void untrack(@NotNull TrackedTask task) {
        liveTasks.remove(task);
    }

    /**
     * Schedules through {@code platformCall}, unregistering the task if scheduling itself throws (for
     * example because the plugin is being disabled).
     *
     * @param tracked      the tracked task
     * @param platformCall schedules the platform task and binds its canceller
     * @return the tracked task
     */
    protected final @NotNull TaskHandle schedule(@NotNull TrackedTask tracked, @NotNull Runnable platformCall) {
        try {
            platformCall.run();
        } catch (RuntimeException e) {
            tracked.finish();
            throw e;
        }
        return tracked;
    }

    /**
     * Cancels every live task. Subclasses add platform-level bulk cancellation.
     */
    @Override
    public void shutdown() {
        List<TrackedTask> snapshot = new ArrayList<>(liveTasks);
        for (TrackedTask task : snapshot) {
            task.cancel();
        }
        liveTasks.clear();
    }

    /**
     * Returns the number of tasks still pending or repeating. Useful for diagnostics.
     *
     * @return the live task count
     */
    public int liveTaskCount() {
        return liveTasks.size();
    }

    /**
     * Clamps a tick delay to at least one tick, as Folia requires for delayed tasks.
     *
     * @param ticks the requested delay
     * @return the clamped delay
     */
    protected static long atLeastOneTick(long ticks) {
        return Math.max(1L, ticks);
    }

    /**
     * Returns the world of a location, failing clearly if it is unset.
     *
     * @param location the location
     * @return its world
     * @throws IllegalArgumentException if the location has no world
     */
    protected static @NotNull World requireWorld(@NotNull Location location) {
        Objects.requireNonNull(location, "location");
        World world = location.getWorld();
        if (world == null) {
            throw new IllegalArgumentException("Location has no world: " + location);
        }
        return world;
    }
}
