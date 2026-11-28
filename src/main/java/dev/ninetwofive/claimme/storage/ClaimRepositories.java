package dev.ninetwofive.claimme.storage;

import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.storage.sql.MySqlClaimRepository;
import dev.ninetwofive.claimme.storage.sql.SqliteClaimRepository;
import java.nio.file.Path;
import java.util.Objects;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the {@link ClaimRepository} selected by {@code storage.type} in config.yml.
 */
public final class ClaimRepositories {

    private ClaimRepositories() {
    }

    /**
     * Opens the configured repository. This connects immediately but does not migrate; call
     * {@link ClaimRepository#initialize()} next.
     *
     * @param storage    the storage settings
     * @param dataFolder the plugin's data folder, where the SQLite file lives
     * @param logger     the plugin logger
     * @return the repository
     * @throws StorageException if the database cannot be opened
     */
    public static @NotNull ClaimRepository create(@NotNull PluginSettings.Storage storage, @NotNull Path dataFolder,
                                                  @NotNull Logger logger) {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(dataFolder, "dataFolder");
        Objects.requireNonNull(logger, "logger");
        return switch (storage.type()) {
            case SQLITE -> new SqliteClaimRepository(resolveSqliteFile(dataFolder, storage.sqliteFile()), logger);
            case MYSQL -> new MySqlClaimRepository(storage.mysql(), storage.pool(), logger);
        };
    }

    /**
     * Resolves the SQLite file inside the data folder, refusing paths that escape it.
     */
    private static @NotNull Path resolveSqliteFile(@NotNull Path dataFolder, @NotNull String fileName) {
        Path base = dataFolder.toAbsolutePath().normalize();
        Path file = base.resolve(fileName.isBlank() ? "claims.db" : fileName).normalize();
        if (!file.startsWith(base)) {
            throw new StorageException("config.yml -> storage.sqlite.file must stay inside the plugin folder: " + fileName);
        }
        return file;
    }
}
