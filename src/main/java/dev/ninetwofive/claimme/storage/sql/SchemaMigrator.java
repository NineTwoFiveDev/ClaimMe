package dev.ninetwofive.claimme.storage.sql;

import dev.ninetwofive.claimme.storage.StorageException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Brings a database up to the latest schema version.
 *
 * <p>Applied versions are recorded in a {@code schema_version} table. Each pending migration runs in its own
 * transaction together with the row recording it, so on SQLite a failed migration leaves no trace. MySQL
 * commits DDL implicitly, which is why every migration uses {@code IF NOT EXISTS} and can be safely retried.
 * On MySQL a named lock stops two servers sharing one database from migrating at once.</p>
 */
public final class SchemaMigrator {

    private static final int LOCK_TIMEOUT_SECONDS = 60;

    private final SqlDialect dialect;
    private final TableNames tables;
    private final List<Migration> migrations;
    private final Logger logger;

    /**
     * Creates a migrator.
     *
     * @param dialect    the database dialect
     * @param tables     the table names
     * @param migrations the migrations, oldest first, with consecutive versions starting at 1
     * @param logger     logger for progress messages
     * @throws IllegalArgumentException if the versions are not 1, 2, 3, ...
     */
    public SchemaMigrator(@NotNull SqlDialect dialect, @NotNull TableNames tables,
                          @NotNull List<Migration> migrations, @NotNull Logger logger) {
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.migrations = List.copyOf(migrations);
        this.logger = Objects.requireNonNull(logger, "logger");
        for (int i = 0; i < this.migrations.size(); i++) {
            if (this.migrations.get(i).version() != i + 1) {
                throw new IllegalArgumentException("Migration versions must be consecutive from 1; found "
                        + this.migrations.get(i).version() + " at position " + (i + 1));
            }
        }
    }

    /**
     * Applies every pending migration.
     *
     * @param connection a connection the migrator may change the auto-commit mode of; it is restored after
     * @return the schema version after migrating
     * @throws StorageException if a migration fails, the lock cannot be taken, or the database was created by
     *                          a newer ClaimMe version
     */
    public int migrate(@NotNull Connection connection) {
        String lockName = "claimme_migrate_" + tables.prefix();
        try {
            if (!dialect.acquireMigrationLock(connection, lockName, LOCK_TIMEOUT_SECONDS)) {
                throw new StorageException("Timed out after " + LOCK_TIMEOUT_SECONDS
                        + "s waiting for another server to finish migrating the database");
            }
            try {
                return migrateLocked(connection);
            } finally {
                dialect.releaseMigrationLock(connection, lockName);
            }
        } catch (SQLException e) {
            throw new StorageException("Database migration failed: " + e.getMessage(), e);
        }
    }

    /**
     * Reads the current schema version without changing anything.
     *
     * @param connection a connection
     * @return the applied version, or 0 if the version table does not exist yet
     * @throws SQLException if the query fails for another reason
     */
    public int currentVersion(@NotNull Connection connection) throws SQLException {
        if (!versionTableExists(connection)) {
            return 0;
        }
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT MAX(version) FROM " + tables.schemaVersion())) {
            return result.next() ? result.getInt(1) : 0;
        }
    }

    private int migrateLocked(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS " + tables.schemaVersion() + " ("
                    + "version INT NOT NULL PRIMARY KEY, "
                    + "description " + dialect.textType(255) + " NOT NULL, "
                    + "applied_at BIGINT NOT NULL)" + dialect.tableOptions());
        }
        int current = currentVersion(connection);
        int latest = migrations.isEmpty() ? 0 : migrations.getLast().version();
        if (current > latest) {
            throw new StorageException("The database schema is version " + current + " but this ClaimMe build "
                    + "only supports up to " + latest + ". Update ClaimMe; downgrading is not supported.");
        }
        boolean previousAutoCommit = connection.getAutoCommit();
        try {
            connection.setAutoCommit(false);
            for (Migration migration : migrations) {
                if (migration.version() <= current) {
                    continue;
                }
                apply(connection, migration);
                current = migration.version();
            }
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
        return current;
    }

    private void apply(@NotNull Connection connection, @NotNull Migration migration) throws SQLException {
        logger.info("Applying database migration " + migration.version() + ": " + migration.description());
        try {
            try (Statement statement = connection.createStatement()) {
                for (String sql : migration.statements(dialect, tables)) {
                    statement.execute(sql);
                }
            }
            try (PreparedStatement record = connection.prepareStatement("INSERT INTO " + tables.schemaVersion()
                    + " (version, description, applied_at) VALUES (?, ?, ?)")) {
                record.setInt(1, migration.version());
                record.setString(2, migration.description());
                record.setLong(3, System.currentTimeMillis());
                record.executeUpdate();
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw new SQLException("Migration " + migration.version() + " (" + migration.description()
                    + ") failed: " + e.getMessage(), e.getSQLState(), e);
        }
    }

    private boolean versionTableExists(@NotNull Connection connection) throws SQLException {
        String table = tables.schemaVersion();
        try (ResultSet tablesFound = connection.getMetaData().getTables(connection.getCatalog(), null, table,
                new String[] {"TABLE"})) {
            if (tablesFound.next()) {
                return true;
            }
        }
        // Some MySQL setups report lower-cased names regardless of how they were created.
        try (ResultSet tablesFound = connection.getMetaData().getTables(connection.getCatalog(), null,
                table.toLowerCase(java.util.Locale.ROOT), new String[] {"TABLE"})) {
            return tablesFound.next();
        }
    }
}
