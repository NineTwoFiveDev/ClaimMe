package dev.ninetwofive.claimme.storage.sql;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.storage.ClaimRepository;
import dev.ninetwofive.claimme.storage.ClaimSnapshot;
import dev.ninetwofive.claimme.storage.StorageException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JDBC implementation of {@link ClaimRepository} shared by the SQLite and MySQL repositories.
 *
 * <p><b>Threads.</b> Every operation runs on one dedicated database thread, so operations are applied in
 * submission order: a delete can never be overtaken by an older save, and a load sees every write submitted
 * before it. Claim traffic is a few batched writes per autosave, so one thread is plenty. It is never a
 * server thread and never touches Bukkit.</p>
 *
 * <p><b>Saving.</b> A save upserts the claim row, replaces its member rows, and upserts its chunk rows keyed
 * by (world, x, z). Upserting chunks rather than inserting them means a chunk that moved from one claim to
 * another is simply re-pointed, whichever claim is saved first.</p>
 */
public abstract class AbstractSqlClaimRepository implements ClaimRepository {

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30L;
    private static final String[] CLAIM_COLUMNS = {
            "id", "owner_id", "world_id", "name", "flags", "admin_claim", "created_at", "updated_at",
            "upkeep_paid_at", "upkeep_unpaid_since"};
    private static final String[] CHUNK_COLUMNS = {"world_id", "chunk_x", "chunk_z", "claim_id"};

    protected final Logger logger;
    protected final SqlDialect dialect;
    protected final TableNames tables;
    private final HikariDataSource dataSource;
    private final ExecutorService executor;
    private final SchemaMigrator migrator;
    private final String upsertClaimSql;
    private final String upsertChunkSql;
    private volatile boolean closed;

    /**
     * Opens the connection pool. This connects immediately, so a wrong host or password fails here.
     *
     * @param config  the Hikari configuration, with URL and credentials set
     * @param dialect the SQL dialect
     * @param tables  the table names
     * @param logger  the plugin logger
     * @throws StorageException if the pool cannot connect
     */
    protected AbstractSqlClaimRepository(@NotNull HikariConfig config, @NotNull SqlDialect dialect,
                                         @NotNull TableNames tables, @NotNull Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.migrator = new SchemaMigrator(dialect, tables, Migrations.ALL, logger);
        this.upsertClaimSql = dialect.upsert(tables.claims(), CLAIM_COLUMNS, new String[] {"id"},
                new String[] {"owner_id", "name", "flags", "admin_claim", "updated_at", "upkeep_paid_at",
                        "upkeep_unpaid_since"});
        this.upsertChunkSql = dialect.upsert(tables.chunks(), CHUNK_COLUMNS,
                new String[] {"world_id", "chunk_x", "chunk_z"}, new String[] {"claim_id"});
        try {
            this.dataSource = new HikariDataSource(config);
        } catch (RuntimeException e) {
            throw new StorageException("Could not connect to the database: " + rootMessage(e), e);
        }
        this.executor = Executors.newSingleThreadExecutor(namedThreads("ClaimMe-DB"));
    }

    // ------------------------------------------------------------------ ClaimRepository

    @Override
    public @NotNull CompletableFuture<Void> initialize() {
        return submit(executor, connection -> {
            int version = migrator.migrate(connection);
            logger.info("Database schema is at version " + version + " (" + describe() + ").");
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<List<ClaimSnapshot>> loadAll() {
        return submit(executor, this::loadAllNow);
    }

    @Override
    public @NotNull CompletableFuture<Void> save(@NotNull ClaimSnapshot claim) {
        Objects.requireNonNull(claim, "claim");
        return saveAll(List.of(claim));
    }

    @Override
    public @NotNull CompletableFuture<Void> saveAll(@NotNull Collection<ClaimSnapshot> claims) {
        List<ClaimSnapshot> batch = List.copyOf(claims);
        if (batch.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return submit(executor, connection -> {
            inTransaction(connection, () -> writeClaims(connection, batch));
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<Void> delete(@NotNull UUID claimId) {
        Objects.requireNonNull(claimId, "claimId");
        return submit(executor, connection -> {
            inTransaction(connection, () -> {
                // Child rows are removed explicitly too, so deletion works even if foreign keys are off.
                deleteByClaim(connection, tables.chunks(), claimId);
                deleteByClaim(connection, tables.members(), claimId);
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM " + tables.claims() + " WHERE id = ?")) {
                    statement.setString(1, claimId.toString());
                    statement.executeUpdate();
                }
            });
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<Integer> schemaVersion() {
        return submit(executor, migrator::currentVersion);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                List<Runnable> dropped = executor.shutdownNow();
                logger.severe("Database operations did not finish within " + SHUTDOWN_TIMEOUT_SECONDS + "s; "
                        + dropped.size() + " queued operations were abandoned.");
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            dataSource.close();
        }
    }

    // ------------------------------------------------------------------ writes

    private void writeClaims(@NotNull Connection connection, @NotNull List<ClaimSnapshot> batch) throws SQLException {
        long now = System.currentTimeMillis();
        try (PreparedStatement claimRows = connection.prepareStatement(upsertClaimSql)) {
            for (ClaimSnapshot claim : batch) {
                claimRows.setString(1, claim.id().toString());
                claimRows.setString(2, claim.ownerId().toString());
                claimRows.setString(3, claim.worldId().toString());
                claimRows.setString(4, claim.name());
                claimRows.setInt(5, claim.flagMask());
                claimRows.setBoolean(6, claim.adminClaim());
                claimRows.setLong(7, claim.createdAt().toEpochMilli());
                claimRows.setLong(8, now);
                claimRows.setLong(9, claim.upkeepPaidAt());
                claimRows.setLong(10, claim.upkeepUnpaidSince());
                claimRows.addBatch();
            }
            claimRows.executeBatch();
        }
        try (PreparedStatement clearChunks = connection.prepareStatement(
                "DELETE FROM " + tables.chunks() + " WHERE claim_id = ?");
             PreparedStatement clearMembers = connection.prepareStatement(
                     "DELETE FROM " + tables.members() + " WHERE claim_id = ?")) {
            for (ClaimSnapshot claim : batch) {
                if (claim.chunksChanged()) {
                    clearChunks.setString(1, claim.id().toString());
                    clearChunks.addBatch();
                }
                clearMembers.setString(1, claim.id().toString());
                clearMembers.addBatch();
            }
            clearChunks.executeBatch();
            clearMembers.executeBatch();
        }
        try (PreparedStatement chunkRows = connection.prepareStatement(upsertChunkSql);
             PreparedStatement memberRows = connection.prepareStatement("INSERT INTO " + tables.members()
                     + " (claim_id, player_id, role) VALUES (?, ?, ?)")) {
            for (ClaimSnapshot claim : batch) {
                String claimId = claim.id().toString();
                // Unchanged chunk rows are left alone: a flag toggle on a 4,000-chunk claim writes one row.
                for (ClaimChunk chunk : claim.chunksChanged() ? claim.chunks() : Set.<ClaimChunk>of()) {
                    chunkRows.setString(1, chunk.worldId().toString());
                    chunkRows.setInt(2, chunk.x());
                    chunkRows.setInt(3, chunk.z());
                    chunkRows.setString(4, claimId);
                    chunkRows.addBatch();
                }
                for (Map.Entry<UUID, ClaimRole> member : claim.members().entrySet()) {
                    memberRows.setString(1, claimId);
                    memberRows.setString(2, member.getKey().toString());
                    memberRows.setString(3, member.getValue().key());
                    memberRows.addBatch();
                }
            }
            chunkRows.executeBatch();
            memberRows.executeBatch();
        }
    }

    private static void deleteByClaim(@NotNull Connection connection, @NotNull String table, @NotNull UUID claimId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + table + " WHERE claim_id = ?")) {
            statement.setString(1, claimId.toString());
            statement.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ reads

    private @NotNull List<ClaimSnapshot> loadAllNow(@NotNull Connection connection) throws SQLException {
        Map<UUID, ClaimRow> claims = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT id, owner_id, world_id, name, flags, "
                + "admin_claim, created_at, upkeep_paid_at, upkeep_unpaid_since FROM " + tables.claims());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                UUID id = parseUuid(rows.getString("id"), tables.claims() + ".id");
                UUID owner = parseUuid(rows.getString("owner_id"), tables.claims() + ".owner_id");
                UUID world = parseUuid(rows.getString("world_id"), tables.claims() + ".world_id");
                if (id == null || owner == null || world == null) {
                    continue;
                }
                claims.put(id, new ClaimRow(id, owner, world, Objects.requireNonNullElse(rows.getString("name"), ""),
                        rows.getInt("flags"), rows.getBoolean("admin_claim"),
                        Instant.ofEpochMilli(rows.getLong("created_at")),
                        rows.getLong("upkeep_paid_at"), rows.getLong("upkeep_unpaid_since")));
            }
        }
        Map<UUID, Set<ClaimChunk>> chunks = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT world_id, chunk_x, chunk_z, claim_id FROM " + tables.chunks());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                UUID claimId = parseUuid(rows.getString("claim_id"), tables.chunks() + ".claim_id");
                UUID world = parseUuid(rows.getString("world_id"), tables.chunks() + ".world_id");
                ClaimRow owner = claimId == null ? null : claims.get(claimId);
                if (owner == null || world == null) {
                    continue;
                }
                if (!world.equals(owner.worldId())) {
                    logger.warning("Ignoring chunk " + rows.getInt("chunk_x") + "," + rows.getInt("chunk_z")
                            + " of claim " + claimId + ": it is in a different world from the claim.");
                    continue;
                }
                chunks.computeIfAbsent(claimId, id -> new HashSet<>())
                        .add(new ClaimChunk(world, rows.getInt("chunk_x"), rows.getInt("chunk_z")));
            }
        }
        Map<UUID, Map<UUID, ClaimRole>> members = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT claim_id, player_id, role FROM " + tables.members());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                UUID claimId = parseUuid(rows.getString("claim_id"), tables.members() + ".claim_id");
                UUID player = parseUuid(rows.getString("player_id"), tables.members() + ".player_id");
                String rawRole = Objects.requireNonNullElse(rows.getString("role"), "");
                Optional<ClaimRole> role = ClaimRole.fromKey(rawRole);
                if (claimId == null || player == null || !claims.containsKey(claimId)) {
                    continue;
                }
                if (role.isEmpty() || role.get() == ClaimRole.OWNER) {
                    logger.warning("Ignoring member " + player + " of claim " + claimId + ": unknown role '" + rawRole + "'.");
                    continue;
                }
                members.computeIfAbsent(claimId, id -> new HashMap<>()).put(player, role.get());
            }
        }
        List<ClaimSnapshot> result = new ArrayList<>(claims.size());
        for (ClaimRow row : claims.values()) {
            result.add(new ClaimSnapshot(row.id(), row.ownerId(), row.worldId(), row.name(), row.flags(),
                    row.admin(), row.createdAt(), chunks.getOrDefault(row.id(), Set.of()),
                    members.getOrDefault(row.id(), Map.of()), row.upkeepPaidAt(), row.upkeepUnpaidSince()));
        }
        return result;
    }

    private @Nullable UUID parseUuid(@Nullable String raw, @NotNull String column) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            logger.warning("Ignoring row with invalid UUID '" + raw + "' in " + column + ".");
            return null;
        }
    }

    // ------------------------------------------------------------------ plumbing

    /**
     * Runs work on the database thread with a pooled connection.
     */
    private <T> @NotNull CompletableFuture<T> submit(@NotNull ExecutorService executor, @NotNull SqlWork<T> work) {
        if (closed) {
            return CompletableFuture.failedFuture(new StorageException("The database connection is closed"));
        }
        try {
            return CompletableFuture.supplyAsync(() -> {
                try (Connection connection = dataSource.getConnection()) {
                    return work.run(connection);
                } catch (SQLException e) {
                    logger.log(Level.SEVERE, "Database operation failed: " + e.getMessage(), e);
                    throw new CompletionException(new StorageException("Database operation failed: " + e.getMessage(), e));
                } catch (StorageException e) {
                    logger.log(Level.SEVERE, e.getMessage(), e);
                    throw new CompletionException(e);
                }
            }, executor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(new StorageException("The database connection is closed", e));
        }
    }

    private static void inTransaction(@NotNull Connection connection, @NotNull SqlBlock block) throws SQLException {
        boolean previous = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            block.run();
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        } finally {
            connection.setAutoCommit(previous);
        }
    }

    private static @NotNull ThreadFactory namedThreads(@NotNull String name) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, name + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /**
     * Returns the innermost exception message, which is usually the useful one for connection errors.
     *
     * @param error the error
     * @return its root cause's message
     */
    protected static @NotNull String rootMessage(@NotNull Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return Objects.requireNonNullElse(root.getMessage(), root.getClass().getSimpleName());
    }

    /** Work that needs a connection and may return a value. */
    @FunctionalInterface
    private interface SqlWork<T> {
        T run(@NotNull Connection connection) throws SQLException;
    }

    /** Work inside a transaction. */
    @FunctionalInterface
    private interface SqlBlock {
        void run() throws SQLException;
    }

    /** A claim row before its chunks and members are attached. */
    private record ClaimRow(@NotNull UUID id, @NotNull UUID ownerId, @NotNull UUID worldId, @NotNull String name,
                            int flags, boolean admin, @NotNull Instant createdAt, long upkeepPaidAt,
                            long upkeepUnpaidSince) {
    }
}
