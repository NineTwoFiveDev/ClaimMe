package dev.ninetwofive.claimme.storage.sql;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * One forward-only schema change. Versions start at 1 and increase by 1; a released migration must never be
 * edited, only followed by a new one.
 */
public interface Migration {

    /**
     * Returns this migration's version.
     *
     * @return the version, starting at 1
     */
    int version();

    /**
     * Returns a short description stored alongside the version.
     *
     * @return the description
     */
    @NotNull String description();

    /**
     * Returns the statements to run, in order, for a dialect.
     *
     * @param dialect the database dialect
     * @param tables  the table names
     * @return the SQL statements
     */
    @NotNull List<String> statements(@NotNull SqlDialect dialect, @NotNull TableNames tables);
}
