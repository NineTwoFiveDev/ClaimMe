package dev.ninetwofive.claimme.storage.sql;

import com.zaxxer.hikari.HikariConfig;
import dev.ninetwofive.claimme.storage.StorageException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Claims stored in a local SQLite file. The default backend: no setup, no external server.
 *
 * <p>SQLite allows only one writer at a time, so the pool holds a single connection. The file is opened in
 * WAL mode with {@code synchronous=NORMAL}, which is durable across crashes of the Minecraft server and much
 * faster than the default rollback journal. Foreign keys are switched on for every connection. The JDBC
 * driver ({@code org.sqlite.JDBC}) is bundled with Paper and Folia.</p>
 */
public final class SqliteClaimRepository extends AbstractSqlClaimRepository {

    private static final String DRIVER = "org.sqlite.JDBC";

    private final Path file;

    /**
     * Opens (creating if needed) a SQLite database.
     *
     * @param file   the database file
     * @param logger the plugin logger
     * @throws StorageException if the driver is missing or the file cannot be opened
     */
    public SqliteClaimRepository(@NotNull Path file, @NotNull Logger logger) {
        super(config(file), SqlDialect.SQLITE, new TableNames(""), logger);
        this.file = file;
    }

    @Override
    public @NotNull String describe() {
        return "SQLite (" + file.getFileName() + ")";
    }

    private static @NotNull HikariConfig config(@NotNull Path file) {
        Objects.requireNonNull(file, "file");
        requireDriver();
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new StorageException("Could not create the folder for " + file + ": " + e.getMessage(), e);
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("ClaimMe-SQLite");
        config.setDriverClassName(DRIVER);
        config.setJdbcUrl("jdbc:sqlite:" + file.toAbsolutePath());
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        // A single long-lived connection: SQLite connections never go stale.
        config.setMaxLifetime(0L);
        config.setIdleTimeout(0L);
        config.setConnectionTimeout(30_000L);
        // sqlite-jdbc reads these as PRAGMAs when it opens the connection.
        config.addDataSourceProperty("foreign_keys", "true");
        config.addDataSourceProperty("journal_mode", "WAL");
        config.addDataSourceProperty("synchronous", "NORMAL");
        config.addDataSourceProperty("busy_timeout", "10000");
        return config;
    }

    private static void requireDriver() {
        try {
            Class.forName(DRIVER);
        } catch (ClassNotFoundException e) {
            throw new StorageException("The SQLite JDBC driver is missing. It ships with Paper and Folia; "
                    + "on other servers set storage.type to mysql.", e);
        }
    }
}
