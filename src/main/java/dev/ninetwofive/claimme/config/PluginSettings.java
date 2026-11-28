package dev.ninetwofive.claimme.config;

import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.visual.BorderRelation;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * An immutable, validated snapshot of {@code config.yml}.
 *
 * <p>Hot paths such as protection listeners read settings through this record rather than the YAML tree,
 * so lookups are plain field reads. On reload a new snapshot is built and swapped in atomically by
 * {@link ConfigManager}; code that holds a reference keeps a consistent view.</p>
 *
 * @param debug         verbose logging
 * @param locale        locale for number and date formatting
 * @param storage       database settings
 * @param claims        claim limits and rules
 * @param claimTool     the claim tool item
 * @param anchor        the Claim Anchor item
 * @param visuals       border rendering
 * @param notifications entry and exit messages
 * @param protection    default flags for new claims
 * @param economy       Vault pricing and upkeep
 * @param expiration    inactive-claim expiry
 * @param gui           menu behaviour
 * @param hooks         optional integrations
 */
public record PluginSettings(
        boolean debug,
        @NotNull Locale locale,
        @NotNull Storage storage,
        @NotNull Claims claims,
        @NotNull ClaimTool claimTool,
        @NotNull Anchor anchor,
        @NotNull Visuals visuals,
        @NotNull Notifications notifications,
        @NotNull Protection protection,
        @NotNull Economy economy,
        @NotNull Expiration expiration,
        @NotNull Gui gui,
        @NotNull Hooks hooks) {

    /**
     * Builds a snapshot from a loaded {@code config.yml}, logging a warning for every invalid value.
     *
     * @param root   the document root
     * @param logger the plugin logger
     * @return the validated settings
     */
    public static @NotNull PluginSettings from(@NotNull Section root, @NotNull Logger logger) {
        SettingsReader r = new SettingsReader(root, logger, "config.yml");
        return new PluginSettings(
                r.bool("debug", false),
                r.locale("locale", Locale.US),
                new Storage(
                        r.enumValue("storage.type", StorageType.SQLITE, StorageType::valueOf),
                        r.intBetween("storage.autosave-interval-seconds", 30, 5, 3600),
                        r.string("storage.sqlite.file", "claims.db"),
                        new MySql(
                                r.string("storage.mysql.host", "localhost"),
                                r.intBetween("storage.mysql.port", 3306, 1, 65535),
                                r.string("storage.mysql.database", "claimme"),
                                r.string("storage.mysql.username", "claimme"),
                                r.string("storage.mysql.password", ""),
                                r.string("storage.mysql.table-prefix", "claimme_"),
                                r.stringMap("storage.mysql.properties")),
                        new Pool(
                                r.intAtLeast("storage.pool.maximum-pool-size", 10, 1),
                                r.intAtLeast("storage.pool.minimum-idle", 2, 0),
                                r.longAtLeast("storage.pool.connection-timeout-ms", 10_000L, 250L),
                                r.longAtLeast("storage.pool.max-lifetime-ms", 1_800_000L, 30_000L),
                                r.longAtLeast("storage.pool.idle-timeout-ms", 600_000L, 10_000L))),
                new Claims(
                        Set.copyOf(r.stringList("claims.disabled-worlds", List.of())),
                        r.intAtLeast("claims.starting-chunks", 4, 0),
                        r.intAtLeast("claims.chunks-per-hour-played", 1, 0),
                        r.intAtLeast("claims.max-chunks-per-player", 64, 0),
                        r.intAtLeast("claims.max-claims-per-player", 5, 0),
                        r.intAtLeast("claims.buffer-chunks", 0, 0),
                        r.bool("claims.require-adjacent-chunks", true)),
                new ClaimTool(r.material("claim-tool.material", Material.GOLDEN_SHOVEL)),
                new Anchor(
                        r.bool("claim-anchor.enabled", true),
                        r.material("claim-anchor.material", Material.LODESTONE),
                        r.string("claim-anchor.name", "<gold>Claim Anchor</gold>"),
                        r.stringList("claim-anchor.lore", List.of()),
                        r.bool("claim-anchor.give-on-first-join", true)),
                new Visuals(
                        r.enumValue("visuals.border-mode", BorderMode.PACKET, BorderMode::parse),
                        r.intBetween("visuals.duration-seconds", 10, 1, 600),
                        r.intBetween("visuals.render-distance", 48, 8, 128),
                        r.intBetween("visuals.refresh-ticks", 10, 2, 100),
                        r.doubleBetween("visuals.wall-height", 3.0, 0.25, 16.0),
                        r.color("visuals.colors.own", TextColor.color(0x55FF55)),
                        r.color("visuals.colors.trusted", TextColor.color(0x55FFFF)),
                        r.color("visuals.colors.other", TextColor.color(0xFF5555)),
                        r.color("visuals.colors.admin", TextColor.color(0xFFAA00)),
                        r.material("visuals.blocks.own", Material.LIME_STAINED_GLASS),
                        r.material("visuals.blocks.trusted", Material.LIGHT_BLUE_STAINED_GLASS),
                        r.material("visuals.blocks.other", Material.RED_STAINED_GLASS),
                        r.material("visuals.blocks.admin", Material.ORANGE_STAINED_GLASS)),
                new Notifications(
                        r.bool("notifications.entry-exit-actionbar", true),
                        r.bool("notifications.entry-title", false)),
                protection(r, logger),
                new Economy(
                        r.bool("economy.enabled", false),
                        r.doubleAtLeast("economy.cost-per-chunk", 100.0, 0.0),
                        r.doubleBetween("economy.refund-ratio", 0.5, 0.0, 1.0),
                        new Upkeep(
                                r.bool("economy.upkeep.enabled", false),
                                r.doubleAtLeast("economy.upkeep.cost-per-chunk", 5.0, 0.0),
                                r.intAtLeast("economy.upkeep.interval-hours", 24, 1),
                                r.intAtLeast("economy.upkeep.grace-days", 3, 0))),
                new Expiration(
                        r.intAtLeast("expiration.inactive-days", 60, 0),
                        r.intAtLeast("expiration.check-interval-minutes", 60, 1)),
                new Gui(
                        r.bool("gui.sounds", true),
                        r.bool("gui.chunk-map.follow-player-facing", true)),
                new Hooks(
                        r.bool("hooks.placeholderapi", true),
                        r.bool("hooks.bluemap", true),
                        r.bool("hooks.dynmap", true)));
    }

    private static @NotNull Protection protection(@NotNull SettingsReader r, @NotNull Logger logger) {
        Map<String, Boolean> defaults = r.booleanMap("protection.default-flags");
        return new Protection(defaults, ClaimFlag.defaultMask(defaults, logger),
                r.bool("protection.force-explosion-protection", false));
    }

    /** Supported database backends. */
    public enum StorageType {
        /** A local SQLite file. Zero configuration, single server only. */
        SQLITE,
        /** MySQL or MariaDB over JDBC. Required to share claims across a network. */
        MYSQL
    }

    /** How claim borders are drawn. */
    public enum BorderMode {
        /** Glowing client-side block display walls via PacketEvents; falls back to {@link #PARTICLE}. */
        PACKET,
        /** Coloured dust particles sent only to the viewer; needs no other plugin. */
        PARTICLE;

        /**
         * Parses a mode, accepting {@code display} (the name used by early builds) as {@link #PARTICLE}.
         *
         * @param name the upper-case name
         * @return the mode
         * @throws IllegalArgumentException if unknown
         */
        public static @NotNull BorderMode parse(@NotNull String name) {
            return "DISPLAY".equals(name) ? PARTICLE : valueOf(name);
        }
    }

    /**
     * Database settings.
     *
     * @param type                    backend
     * @param autosaveIntervalSeconds seconds between saves of changed claims
     * @param sqliteFile SQLite file name inside the plugin folder
     * @param mysql      MySQL connection settings
     * @param pool       connection pool settings
     */
    public record Storage(@NotNull StorageType type, int autosaveIntervalSeconds, @NotNull String sqliteFile,
                          @NotNull MySql mysql, @NotNull Pool pool) {
    }

    /**
     * MySQL or MariaDB connection settings.
     *
     * @param host        server host
     * @param port        server port
     * @param database    schema name
     * @param username    user
     * @param password    password
     * @param tablePrefix prefix for every table name
     * @param properties  extra JDBC URL properties
     */
    public record MySql(@NotNull String host, int port, @NotNull String database, @NotNull String username,
                        @NotNull String password, @NotNull String tablePrefix,
                        @NotNull Map<String, String> properties) {

        /** Hides the password so settings can be logged safely. */
        @Override
        public @NotNull String toString() {
            return "MySql[host=" + host + ", port=" + port + ", database=" + database + ", username=" + username
                    + ", password=***, tablePrefix=" + tablePrefix + ", properties=" + properties + "]";
        }
    }

    /**
     * HikariCP pool settings.
     *
     * @param maximumPoolSize     maximum connections
     * @param minimumIdle         minimum idle connections
     * @param connectionTimeoutMs wait for a connection before failing
     * @param maxLifetimeMs       maximum connection age
     * @param idleTimeoutMs       idle time before a connection is closed
     */
    public record Pool(int maximumPoolSize, int minimumIdle, long connectionTimeoutMs, long maxLifetimeMs,
                       long idleTimeoutMs) {
    }

    /**
     * Claim limits and placement rules.
     *
     * @param disabledWorlds        worlds where new claims cannot be made
     * @param startingChunks        chunks a new player may claim
     * @param chunksPerHourPlayed   chunks earned per hour of play
     * @param maxChunksPerPlayer    chunk cap, 0 for unlimited
     * @param maxClaimsPerPlayer    claim count cap, 0 for unlimited
     * @param bufferChunks          required gap between different owners' claims
     * @param requireAdjacentChunks whether a claim must be one connected area
     */
    public record Claims(@NotNull Set<String> disabledWorlds, int startingChunks, int chunksPerHourPlayed,
                         int maxChunksPerPlayer, int maxClaimsPerPlayer, int bufferChunks,
                         boolean requireAdjacentChunks) {

        /**
         * Returns whether new claims may be created in a world.
         *
         * @param worldName the world name
         * @return {@code true} if claiming is allowed
         */
        public boolean isClaimingAllowed(@NotNull String worldName) {
            return !disabledWorlds.contains(worldName);
        }
    }

    /**
     * The claim tool.
     *
     * @param material the item that shows borders and opens the chunk map
     */
    public record ClaimTool(@NotNull Material material) {
    }

    /**
     * The Claim Anchor item.
     *
     * @param enabled         whether anchors can be used
     * @param material        the block material
     * @param name            MiniMessage display name
     * @param lore            MiniMessage lore lines
     * @param giveOnFirstJoin give one anchor to new players
     */
    public record Anchor(boolean enabled, @NotNull Material material, @NotNull String name,
                         @NotNull List<String> lore, boolean giveOnFirstJoin) {
    }

    /**
     * Border rendering.
     *
     * @param borderMode      packet or particle
     * @param durationSeconds how long borders stay visible after a flash or after the tool is put away
     * @param renderDistance  maximum render distance in blocks
     * @param refreshTicks    ticks between border refreshes
     * @param wallHeight      wall height in blocks
     * @param ownColor        colour for the viewer's own claims
     * @param trustedColor    colour for claims the viewer is trusted in
     * @param otherColor      colour for other players' claims
     * @param adminColor      colour for admin claims
     * @param ownBlock        wall block for the viewer's own claims
     * @param trustedBlock    wall block for trusted claims
     * @param otherBlock      wall block for other players' claims
     * @param adminBlock      wall block for admin claims
     */
    public record Visuals(@NotNull BorderMode borderMode, int durationSeconds, int renderDistance,
                          int refreshTicks, double wallHeight,
                          @NotNull TextColor ownColor, @NotNull TextColor trustedColor,
                          @NotNull TextColor otherColor, @NotNull TextColor adminColor,
                          @NotNull Material ownBlock, @NotNull Material trustedBlock,
                          @NotNull Material otherBlock, @NotNull Material adminBlock) {

        /**
         * Returns the glow colour for a relation.
         *
         * @param relation the viewer's relation to the claim
         * @return the colour
         */
        public @NotNull TextColor color(@NotNull BorderRelation relation) {
            return switch (relation) {
                case OWN -> ownColor;
                case TRUSTED -> trustedColor;
                case OTHER -> otherColor;
                case ADMIN -> adminColor;
            };
        }

        /**
         * Returns the wall block for a relation.
         *
         * @param relation the viewer's relation to the claim
         * @return the block material
         */
        public @NotNull Material material(@NotNull BorderRelation relation) {
            return switch (relation) {
                case OWN -> ownBlock;
                case TRUSTED -> trustedBlock;
                case OTHER -> otherBlock;
                case ADMIN -> adminBlock;
            };
        }
    }

    /**
     * Claim entry and exit notifications.
     *
     * @param entryExitActionBar show ActionBar messages
     * @param entryTitle         show a title on entry instead
     */
    public record Notifications(boolean entryExitActionBar, boolean entryTitle) {
    }

    /**
     * Protection defaults.
     *
     * @param defaultFlags             flag name to default value for new claims, as written in config
     * @param defaultFlagMask          the same defaults as a {@link ClaimFlag} bit mask for new claims
     * @param forceExplosionProtection block explosions in all claims regardless of flags
     */
    public record Protection(@NotNull Map<String, Boolean> defaultFlags, int defaultFlagMask,
                             boolean forceExplosionProtection) {
    }

    /**
     * Vault pricing.
     *
     * @param enabled      charge for claims
     * @param costPerChunk price per chunk
     * @param refundRatio  share refunded on unclaim, 0 to 1
     * @param upkeep       recurring upkeep
     */
    public record Economy(boolean enabled, double costPerChunk, double refundRatio, @NotNull Upkeep upkeep) {
    }

    /**
     * Recurring claim upkeep.
     *
     * @param enabled       charge upkeep
     * @param costPerChunk  price per chunk per interval
     * @param intervalHours hours between charges
     * @param graceDays     unpaid days before the claim is released
     */
    public record Upkeep(boolean enabled, double costPerChunk, int intervalHours, int graceDays) {
    }

    /**
     * Inactive-claim expiry.
     *
     * @param inactiveDays         days offline before claims are released, 0 to disable
     * @param checkIntervalMinutes minutes between checks
     */
    public record Expiration(int inactiveDays, int checkIntervalMinutes) {

        /**
         * Returns whether expiry is enabled.
         *
         * @return {@code true} if inactive claims expire
         */
        public boolean enabled() {
            return inactiveDays > 0;
        }
    }

    /**
     * Menu behaviour.
     *
     * @param sounds                play click sounds
     * @param chunkMapFollowsFacing rotate the chunk map to the player's facing
     */
    public record Gui(boolean sounds, boolean chunkMapFollowsFacing) {
    }

    /**
     * Optional integrations, each used only if the other plugin is installed.
     *
     * @param placeholderApi register PlaceholderAPI placeholders
     * @param blueMap        draw claims on BlueMap
     * @param dynmap         draw claims on Dynmap
     */
    public record Hooks(boolean placeholderApi, boolean blueMap, boolean dynmap) {
    }
}
