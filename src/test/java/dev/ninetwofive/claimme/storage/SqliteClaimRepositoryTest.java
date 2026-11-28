package dev.ninetwofive.claimme.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.storage.sql.SqliteClaimRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteClaimRepositoryTest extends ClaimRepositoryContract {

    @TempDir
    Path folder;

    private Path file() {
        return folder.resolve("data").resolve("claims.db");
    }

    @Override
    protected ClaimRepository open() {
        return new SqliteClaimRepository(file(), Logger.getLogger("ClaimMeTest"));
    }

    @Override
    protected void wipe() throws Exception {
        Files.deleteIfExists(file());
    }

    @Test
    void createsTheDatabaseFolder() {
        assertTrue(Files.isRegularFile(file()));
    }

    @Test
    void foreignKeysAreEnforced() throws Exception {
        UUID id = UUID.randomUUID();
        get(repository.save(new ClaimSnapshot(id, UUID.randomUUID(), WORLD, "fk", 0, false, Instant.now(),
                Set.of(new ClaimChunk(WORLD, 1, 2)), Map.of())));
        repository.close();
        // A raw connection with the same pragma the pool sets: deleting the parent must cascade.
        Properties pragmas = new Properties();
        pragmas.setProperty("foreign_keys", "true");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file(), pragmas);
             Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM claims WHERE id = '" + id + "'");
            try (ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM claim_chunks")) {
                rows.next();
                assertEquals(0, rows.getInt(1));
            }
        }
    }

    @Test
    void refusesADatabaseFromANewerVersion() throws Exception {
        repository.close();
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file());
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO schema_version (version, description, applied_at) VALUES (99, 'future', 0)");
        }
        ClaimRepository future = openTracked();
        AssertionError error = assertThrows(AssertionError.class, () -> get(future.initialize()));
        assertTrue(String.valueOf(error.getCause().getCause().getMessage()).contains("version 99"),
                error.getCause().getCause().getMessage());
    }
}
