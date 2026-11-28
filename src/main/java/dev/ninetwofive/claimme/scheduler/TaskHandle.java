package dev.ninetwofive.claimme.scheduler;

/**
 * A platform-independent handle to a task submitted through {@link TaskScheduler}.
 *
 * <p>Handles are thread-safe: {@link #cancel()} may be called from any thread, including from
 * inside the task itself, and is idempotent.</p>
 */
public interface TaskHandle {

    /**
     * Cancels the task. A one-shot task that has not started will never run; a repeating task
     * will not run again. Calling this on a finished or already-cancelled task has no effect.
     */
    void cancel();

    /**
     * Returns whether {@link #cancel()} was called, or the task was cancelled because the entity it
     * was bound to was removed.
     *
     * @return {@code true} if the task was cancelled
     */
    boolean isCancelled();

    /**
     * Returns whether the task will never run again, either because it was cancelled or because it
     * was a one-shot task that has completed.
     *
     * @return {@code true} if the task is finished
     */
    boolean isDone();

    /**
     * Returns whether this task was scheduled to repeat.
     *
     * @return {@code true} for timer tasks
     */
    boolean isRepeating();
}
