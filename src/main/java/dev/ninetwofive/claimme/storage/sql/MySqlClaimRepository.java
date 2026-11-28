package dev.ninetwofive.claimme.storage.sql;

import com.zaxxer.hikari.HikariConfig;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.storage.StorageException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Claims stored in MySQL 8+ or MariaDB 10.5+, for networks where several servers share one claim database
 * or owners who want external backups.
 *
 * <p>Uses the MySQL Connector/J driver bundled with Paper and Folia, which also speaks to MariaDB. Prepared
 * statement caching and batched-statement rewriting are on, which makes autosaves a handful of round trips
 * however many claims changed.</p>
 */
public final class MySqlClaimRepository extends AbstractSqlClaimRepository {

    private static final String DRIVER = "com.mysql.cj.jdbc.Driver";

    private final String description;

    /**
     * Connects to a MySQL or MariaDB server.
     *
     * @param mysql  connection settings
     * @param pool   pool settings
     * @param logger the plugin logger
     * @throws StorageException if the driver is missing, the prefix is invalid, or the server is unreachable
     */
    public MySqlClaimRepository(@NotNull PluginSettings.MySql mysql, @NotNull PluginSettings.Pool pool,
                                @NotNull Logger logger) {
        super(config(mysql, pool), SqlDialect.MYSQL, tableNames(mysql), logger);
        this.description = "MySQL (" + mysql.host() + ":" + mysql.port() + "/" + mysql.database() + ")";
    }

    @Override
    public @NotNull String describe() {
        return description;
    }

    private static @NotNull TableNames tableNames(@NotNull PluginSettings.MySql mysql) {
        try {
            return new TableNames(mysql.tablePrefix());
        } catch (IllegalArgumentException e) {
            throw new StorageException("config.yml -> storage.mysql.table-prefix: " + e.getMessage(), e);
        }
    }

    private static @NotNull HikariConfig config(@NotNull PluginSettings.MySql mysql, @NotNull PluginSettings.Pool pool) {
        Objects.requireNonNull(mysql, "mysql");
        Objects.requireNonNull(pool, "pool");
        tableNames(mysql);
        try {
            Class.forName(DRIVER);
        } catch (ClassNotFoundException e) {
            throw new StorageException("The MySQL JDBC driver (" + DRIVER + ") is missing. It ships with Paper "
                    + "and Folia; on other servers add it to the server's libraries.", e);
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("ClaimMe-MySQL");
        config.setDriverClassName(DRIVER);
        config.setJdbcUrl(jdbcUrl(mysql));
        config.setUsername(mysql.username());
        config.setPassword(mysql.password());
        config.setMaximumPoolSize(pool.maximumPoolSize());
        config.setMinimumIdle(Math.min(pool.minimumIdle(), pool.maximumPoolSize()));
        config.setConnectionTimeout(pool.connectionTimeoutMs());
        config.setMaxLifetime(pool.maxLifetimeMs());
        config.setIdleTimeout(pool.idleTimeoutMs());
        if (pool.maxLifetimeMs() > 60_000L) {
            // Ping idle connections so firewalls and wait_timeout do not silently drop them.
            config.setKeepaliveTime(Math.min(300_000L, pool.maxLifetimeMs() / 2));
        }
        config.addDataSourceProperty("cachePrepStmts", "true");
        config.addDataSourceProperty("prepStmtCacheSize", "250");
        config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        config.addDataSourceProperty("useServerPrepStmts", "true");
        config.addDataSourceProperty("rewriteBatchedStatements", "true");
        config.addDataSourceProperty("useUnicode", "true");
        config.addDataSourceProperty("tcpKeepAlive", "true");
        return config;
    }

    private static @NotNull String jdbcUrl(@NotNull PluginSettings.MySql mysql) {
        StringBuilder url = new StringBuilder("jdbc:mysql://")
                .append(mysql.host()).append(':').append(mysql.port()).append('/')
                .append(URLEncoder.encode(mysql.database(), StandardCharsets.UTF_8));
        Map<String, String> properties = mysql.properties();
        if (!properties.isEmpty()) {
            StringJoiner query = new StringJoiner("&", "?", "");
            for (Map.Entry<String, String> property : properties.entrySet()) {
                query.add(URLEncoder.encode(property.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(property.getValue(), StandardCharsets.UTF_8));
            }
            url.append(query);
        }
        return url.toString();
    }
}
