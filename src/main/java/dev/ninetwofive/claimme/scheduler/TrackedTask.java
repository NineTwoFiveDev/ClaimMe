package dev.ninetwofive.claimme.scheduler;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The {@link TaskHandle} implementation shared by both schedulers.
 *
 * <p>A tracked task is registered with its scheduler <em>before</em> the platform task is created,
 * which removes any race between a fast-running task finishing and the scheduler recording it.
 * The wrapped runnable checks the cancellation flag before every run, so cancellation is reliable
 * even if it races with the platform scheduler dispatching the task.</p>
 */
final class TrackedTask implements TaskHandle {

    private final AbstractTaskScheduler owner;
    private final boolean repeating;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean finished = new AtomicBoolean();
    private volatile @Nullable Runnable platformCanceller;

    TrackedTask(@NotNull AbstractTaskScheduler owner, boolean repeating) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.repeating = repeating;
    }

    /**
     * Wraps the user task so that it honours cancellation and deregisters itself after a one-shot run.
     *
     * @param task the user task
     * @return the runnable to hand to the platform scheduler
     */
    @NotNull Runnable wrap(@NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return () -> {
            if (cancelled.get() || finished.get()) {
                return;
            }
            try {
                task.run();
            } finally {
                if (!repeating) {
                    finish();
                }
            }
        };
    }

    /**
     * Wraps an entity "retired" callback. Retirement always ends the task, repeating or not.
     *
     * @param retired the user callback, or {@code null} for none
     * @return the runnable to hand to the platform scheduler
     */
    @NotNull Runnable wrapRetired(@Nullable Runnable retired) {
        return () -> {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            owner.untrack(this);
            if (retired != null && !cancelled.get()) {
                retired.run();
            }
            cancelled.set(true);
        };
    }

    /**
     * Attaches the platform-specific cancel action once the platform task exists.
     * If {@link #cancel()} was already called, the platform task is cancelled immediately.
     *
     * @param canceller action that cancels the underlying platform task
     */
    void bind(@NotNull Runnable canceller) {
        this.platformCanceller = Objects.requireNonNull(canceller, "canceller");
        if (cancelled.get()) {
            canceller.run();
        }
    }

    /**
     * Cancels the underlying platform task without marking this handle cancelled. Used when a task ends
     * itself because its entity retired, so the retired callback still runs.
     */
    void cancelPlatformOnly() {
        Runnable canceller = platformCanceller;
        if (canceller != null) {
            canceller.run();
        }
    }

    /** Marks a one-shot task as completed without running it again, and deregisters it. */
    void finish() {
        if (finished.compareAndSet(false, true)) {
            owner.untrack(this);
        }
    }

    @Override
    public void cancel() {
        if (!cancelled.compareAndSet(false, true)) {
            return;
        }
        finished.set(true);
        Runnable canceller = platformCanceller;
        if (canceller != null) {
            canceller.run();
        }
        owner.untrack(this);
    }

    @Override
    public boolean isCancelled() {
        return cancelled.get();
    }

    @Override
    public boolean isDone() {
        return finished.get() || cancelled.get();
    }

    @Override
    public boolean isRepeating() {
        return repeating;
    }
}
