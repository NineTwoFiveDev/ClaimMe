package dev.ninetwofive.claimme.storage;

import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.storage.sql.MySqlClaimRepository;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import java.util.logging.Logger;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Runs the repository contract against a real MySQL or MariaDB server. Set
 * {@code CLAIMME_TEST_MYSQL=host:port:database:user:password} to enable it; the tables use the prefix
 * {@code cmtest_} and are dropped before each test.
 */
@EnabledIf("configured")
class MySqlClaimRepositoryTest extends ClaimRepositoryContract {

    private static final String PREFIX = "cmtest_";

    static boolean configured() {
        String value = System.getenv("CLAIMME_TEST_MYSQL");
        return value != null && value.split(":", -1).length == 5;
    }

    private static String[] parts() {
        return System.getenv("CLAIMME_TEST_MYSQL").split(":", -1);
    }

    @Override
    protected ClaimRepository open() {
        String[] p = parts();
        PluginSettings.MySql mysql = new PluginSettings.MySql(p[0], Integer.parseInt(p[1]), p[2], p[3], p[4], PREFIX,
                Map.of("useSSL", "false", "allowPublicKeyRetrieval", "true"));
        PluginSettings.Pool pool = new PluginSettings.Pool(4, 1, 10_000L, 1_800_000L, 600_000L);
        return new MySqlClaimRepository(mysql, pool, Logger.getLogger("ClaimMeTest"));
    }

    @Override
    protected void wipe() throws Exception {
        String[] p = parts();
        String url = "jdbc:mysql://" + p[0] + ":" + p[1] + "/" + p[2] + "?useSSL=false&allowPublicKeyRetrieval=true";
        try (Connection connection = DriverManager.getConnection(url, p[3], p[4]);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS " + PREFIX + "claim_chunks, " + PREFIX + "claim_members, "
                    + PREFIX + "claims, " + PREFIX + "schema_version");
        }
    }
}
