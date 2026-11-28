package dev.ninetwofive.claimme.config;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown when a configuration file cannot be read, parsed, updated or written.
 */
public final class ConfigException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a message and cause.
     *
     * @param message what failed, including the file name
     * @param cause   the underlying error
     */
    public ConfigException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
