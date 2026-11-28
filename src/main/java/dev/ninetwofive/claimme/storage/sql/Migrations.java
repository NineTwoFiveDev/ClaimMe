package dev.ninetwofive.claimme.storage.sql;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Every schema migration ClaimMe ships, in order. Append new migrations to {@link #ALL}; never change one
 * that has been released.
 */
public final class Migrations {

    /** Longest stored claim name. Matches {@link dev.ninetwofive.claimme.model.Claim#MAX_NAME_LENGTH} with headroom. */
    static final int NAME_COLUMN_LENGTH = 64;

    /** Version 1: claims, their chunks and their members. */
    static final Migration V1_INITIAL_SCHEMA = new Migration() {
        @Override
        public int version() {
            return 1;
        }

        @Override
        public @NotNull String description() {
            return "Create claims, claim_chunks and claim_members";
        }

        @Override
        public @NotNull List<String> statements(@NotNull SqlDialect dialect, @NotNull TableNames t) {
            String uuid = dialect.uuidType();
            boolean mysql = dialect == SqlDialect.MYSQL;
            List<String> sql = new ArrayList<>();
            sql.add("CREATE TABLE IF NOT EXISTS " + t.claims() + " ("
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "owner_id " + uuid + " NOT NULL, "
                    + "world_id " + uuid + " NOT NULL, "
                    + "name " + dialect.textType(NAME_COLUMN_LENGTH) + " NOT NULL, "
                    + "flags INT NOT NULL, "
                    + "admin_claim BOOLEAN NOT NULL DEFAULT FALSE, "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL"
                    + (mysql ? ", INDEX " + t.index("claims_owner") + " (owner_id)" : "")
                    + ")" + dialect.tableOptions());
            sql.add("CREATE TABLE IF NOT EXISTS " + t.chunks() + " ("
                    + "world_id " + uuid + " NOT NULL, "
                    + "chunk_x INT NOT NULL, "
                    + "chunk_z INT NOT NULL, "
                    + "claim_id " + uuid + " NOT NULL, "
                    + "PRIMARY KEY (world_id, chunk_x, chunk_z), "
                    + (mysql ? "INDEX " + t.index("chunks_claim") + " (claim_id), " : "")
                    + "FOREIGN KEY (claim_id) REFERENCES " + t.claims() + " (id) ON DELETE CASCADE"
                    + ")" + dialect.tableOptions());
            sql.add("CREATE TABLE IF NOT EXISTS " + t.members() + " ("
                    + "claim_id " + uuid + " NOT NULL, "
                    + "player_id " + uuid + " NOT NULL, "
                    + "role " + dialect.textType(16) + " NOT NULL, "
                    + "PRIMARY KEY (claim_id, player_id), "
                    + (mysql ? "INDEX " + t.index("members_player") + " (player_id), " : "")
                    + "FOREIGN KEY (claim_id) REFERENCES " + t.claims() + " (id) ON DELETE CASCADE"
                    + ")" + dialect.tableOptions());
            if (!mysql) {
                sql.add("CREATE INDEX IF NOT EXISTS " + t.index("claims_owner") + " ON " + t.claims() + " (owner_id)");
                sql.add("CREATE INDEX IF NOT EXISTS " + t.index("chunks_claim") + " ON " + t.chunks() + " (claim_id)");
                sql.add("CREATE INDEX IF NOT EXISTS " + t.index("members_player") + " ON " + t.members() + " (player_id)");
            }
            return sql;
        }
    };

    /** Version 2: upkeep bookkeeping on claims. */
    static final Migration V2_UPKEEP = new Migration() {
        @Override
        public int version() {
            return 2;
        }

        @Override
        public @NotNull String description() {
            return "Add upkeep_paid_at and upkeep_unpaid_since to claims";
        }

        @Override
        public @NotNull List<String> statements(@NotNull SqlDialect dialect, @NotNull TableNames t) {
            return List.of(
                    "ALTER TABLE " + t.claims() + " ADD COLUMN upkeep_paid_at BIGINT NOT NULL DEFAULT 0",
                    "ALTER TABLE " + t.claims() + " ADD COLUMN upkeep_unpaid_since BIGINT NOT NULL DEFAULT 0");
        }
    };

    /** All migrations, oldest first. */
    public static final List<Migration> ALL = List.of(V1_INITIAL_SCHEMA, V2_UPKEEP);

    private Migrations() {
    }

    /**
     * Returns the newest schema version this build understands.
     *
     * @return the latest version
     */
    public static int latestVersion() {
        return ALL.getLast().version();
    }
}
