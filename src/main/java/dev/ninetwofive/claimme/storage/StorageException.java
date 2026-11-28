package dev.ninetwofive.claimme.storage;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown when the database cannot be reached, migrated, read or written.
 */
public final class StorageException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a message and cause.
     *
     * @param message what failed
     * @param cause   the underlying error
     */
    public StorageException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates an exception with only a message.
     *
     * @param message what failed
     */
    public StorageException(@NotNull String message) {
        super(message);
    }
}
