package dev.ninetwofive.claimme.storage.sql;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;

/**
 * The SQL differences between SQLite and MySQL/MariaDB that ClaimMe relies on. Everything else is portable.
 */
public enum SqlDialect {

    /** SQLite 3.24 or newer. */
    SQLITE {
        @Override
        public @NotNull String upsert(@NotNull String table, @NotNull String[] columns, @NotNull String[] keyColumns,
                                      @NotNull String[] updateColumns) {
            StringBuilder sql = insertPrefix(table, columns);
            sql.append(" ON CONFLICT(").append(String.join(", ", keyColumns)).append(") DO UPDATE SET ");
            for (int i = 0; i < updateColumns.length; i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append(updateColumns[i]).append(" = excluded.").append(updateColumns[i]);
            }
            return sql.toString();
        }

        @Override
        public @NotNull String uuidType() {
            return "TEXT";
        }

        @Override
        public @NotNull String textType(int maxLength) {
            return "TEXT";
        }

        @Override
        public @NotNull String tableOptions() {
            return "";
        }

        @Override
        public boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name, int timeoutSeconds) {
            // A SQLite file is only ever used by one server, and the pool has a single connection.
            return true;
        }

        @Override
        public void releaseMigrationLock(@NotNull Connection connection, @NotNull String name) {
            // Nothing to release; see acquireMigrationLock.
        }
    },

    /** MySQL 8 or MariaDB 10.5 or newer. */
    MYSQL {
        @Override
        public @NotNull String upsert(@NotNull String table, @NotNull String[] columns, @NotNull String[] keyColumns,
                                      @NotNull String[] updateColumns) {
            StringBuilder sql = insertPrefix(table, columns);
            sql.append(" ON DUPLICATE KEY UPDATE ");
            for (int i = 0; i < updateColumns.length; i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                // VALUES() is deprecated in MySQL 8.0.20+ but still supported, and it is the only form MariaDB accepts.
                sql.append(updateColumns[i]).append(" = VALUES(").append(updateColumns[i]).append(')');
            }
            return sql.toString();
        }

        @Override
        public @NotNull String uuidType() {
            return "CHAR(36)";
        }

        @Override
        public @NotNull String textType(int maxLength) {
            return "VARCHAR(" + maxLength + ")";
        }

        @Override
        public @NotNull String tableOptions() {
            return " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci";
        }

        @Override
        public boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name, int timeoutSeconds)
                throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
                statement.setString(1, name);
                statement.setInt(2, timeoutSeconds);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() && result.getInt(1) == 1;
                }
            }
        }

        @Override
        public void releaseMigrationLock(@NotNull Connection connection, @NotNull String name) throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                statement.setString(1, name);
                statement.executeQuery().close();
            }
        }
    };

    /**
     * Builds an insert-or-update statement with one {@code ?} per column, in column order.
     *
     * @param table         the table name
     * @param columns       every inserted column
     * @param keyColumns    the primary or unique key that detects a conflict
     * @param updateColumns the columns to overwrite on conflict
     * @return the SQL
     */
    public abstract @NotNull String upsert(@NotNull String table, @NotNull String[] columns,
                                           @NotNull String[] keyColumns, @NotNull String[] updateColumns);

    /**
     * Returns the column type used to store a UUID as text.
     *
     * @return the SQL type
     */
    public abstract @NotNull String uuidType();

    /**
     * Returns a bounded text column type.
     *
     * @param maxLength the maximum length in characters
     * @return the SQL type
     */
    public abstract @NotNull String textType(int maxLength);

    /**
     * Returns the suffix appended to {@code CREATE TABLE} statements.
     *
     * @return the table options, possibly empty
     */
    public abstract @NotNull String tableOptions();

    /**
     * Takes a database-wide lock so two servers sharing a database do not migrate it at the same time.
     *
     * @param connection     the connection that will run the migration
     * @param name           the lock name
     * @param timeoutSeconds how long to wait
     * @return {@code true} if the lock was obtained
     * @throws SQLException if the database rejects the call
     */
    public abstract boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name,
                                                 int timeoutSeconds) throws SQLException;

    /**
     * Releases the lock taken by {@link #acquireMigrationLock}.
     *
     * @param connection the same connection
     * @param name       the lock name
     * @throws SQLException if the database rejects the call
     */
    public abstract void releaseMigrationLock(@NotNull Connection connection, @NotNull String name)
            throws SQLException;

    private static @NotNull StringBuilder insertPrefix(@NotNull String table, @NotNull String[] columns) {
        StringBuilder sql = new StringBuilder("INSERT INTO ").append(table).append(" (")
                .append(String.join(", ", columns)).append(") VALUES (");
        for (int i = 0; i < columns.length; i++) {
            sql.append(i == 0 ? "?" : ", ?");
        }
        return sql.append(')');
    }
}
