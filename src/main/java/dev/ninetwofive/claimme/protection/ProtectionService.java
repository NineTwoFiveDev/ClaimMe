package dev.ninetwofive.claimme.protection;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimPermission;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bridge between Bukkit events and {@link ProtectionRules}: claim lookups, the bypass permission,
 * owner names, and rate-limited denial messages.
 *
 * <p>Every method is safe on any region thread. Messages are sent to the acting player, which on Folia is
 * always owned by the thread firing the player's event.</p>
 */
public final class ProtectionService {

    /** Players with this permission ignore all claim protection. */
    public static final String BYPASS_PERMISSION = "claimme.bypass";

    /** Minimum time between two identical denial messages to one player. */
    private static final long DENY_COOLDOWN_MILLIS = 1_500L;

    private final ClaimCache cache;
    private final ConfigManager config;
    private final Map<UUID, Map<String, Long>> lastDenied = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** The admin-claim owner name, rendered once per loaded messages.yml rather than on every lookup. */
    private volatile @Nullable ServerName serverName;

    /**
     * Creates the service.
     *
     * @param cache  the claim index
     * @param config the configuration, read on every call so reloads apply immediately
     */
    public ProtectionService(@NotNull ClaimCache cache, @NotNull ConfigManager config) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * Returns the claim index.
     *
     * @return the cache
     */
    public @NotNull ClaimCache cache() {
        return cache;
    }

    /**
     * Returns the current settings snapshot.
     *
     * @return the settings
     */
    public @NotNull PluginSettings settings() {
        return config.settings();
    }

    /**
     * Returns the claim at a location.
     *
     * @param location the location
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim claimAt(@NotNull Location location) {
        return cache.getClaimAt(location);
    }

    /**
     * Returns the claim at a block.
     *
     * @param block the block
     * @return the claim, or {@code null} for wilderness
     */
    public @Nullable Claim claimAt(@NotNull Block block) {
        return cache.getClaimAt(block);
    }

    /**
     * Returns whether a player ignores protection.
     *
     * @param player the player
     * @return {@code true} if they hold {@link #BYPASS_PERMISSION}
     */
    public boolean canBypass(@NotNull Player player) {
        return player.hasPermission(BYPASS_PERMISSION);
    }

    /**
     * Checks a player action at a block and tells the player if it is denied.
     *
     * @param player     the acting player
     * @param block      the target block
     * @param permission the action
     * @param denyKey    the {@code messages.yml} key sent on denial
     * @return {@code true} if the action may go ahead
     */
    public boolean check(@NotNull Player player, @NotNull Block block, @NotNull ClaimPermission permission,
                         @NotNull String denyKey) {
        return check(player, claimAt(block), permission, denyKey);
    }

    /**
     * Checks a player action at a location and tells the player if it is denied.
     *
     * @param player     the acting player
     * @param location   the target location
     * @param permission the action
     * @param denyKey    the {@code messages.yml} key sent on denial
     * @return {@code true} if the action may go ahead
     */
    public boolean check(@NotNull Player player, @NotNull Location location, @NotNull ClaimPermission permission,
                         @NotNull String denyKey) {
        return check(player, claimAt(location), permission, denyKey);
    }

    /**
     * Checks a player action in a known claim and tells the player if it is denied.
     *
     * @param player     the acting player
     * @param claim      the claim at the target, or {@code null}
     * @param permission the action
     * @param denyKey    the {@code messages.yml} key sent on denial
     * @return {@code true} if the action may go ahead
     */
    public boolean check(@NotNull Player player, @Nullable Claim claim, @NotNull ClaimPermission permission,
                         @NotNull String denyKey) {
        if (claim == null || ProtectionRules.isAllowed(claim, player.getUniqueId(), permission) || canBypass(player)) {
            return true;
        }
        deny(player, claim, denyKey);
        return false;
    }

    /**
     * Sends a denial message naming the claim owner, at most once per {@code 1.5s} per message.
     *
     * @param player  the player
     * @param claim   the claim that denied them
     * @param denyKey the {@code messages.yml} key
     */
    public void deny(@NotNull Player player, @NotNull Claim claim, @NotNull String denyKey) {
        long now = System.currentTimeMillis();
        Map<String, Long> perKey = lastDenied.computeIfAbsent(player.getUniqueId(), id -> new ConcurrentHashMap<>());
        Long previous = perKey.get(denyKey);
        if (previous != null && now - previous < DENY_COOLDOWN_MILLIS) {
            return;
        }
        perKey.put(denyKey, now);
        config.messages().sendActionBar(player, denyKey, Placeholder.unparsed("owner", ownerName(claim)));
    }

    /**
     * Returns the display name of a claim's owner, or the configured server name for admin claims.
     *
     * @param claim the claim
     * @return the name
     */
    public @NotNull String ownerName(@NotNull Claim claim) {
        if (claim.isAdminClaim()) {
            MessageService messages = config.messages();
            ServerName cached = serverName;
            if (cached == null || cached.source != messages) {
                cached = new ServerName(messages,
                        PlainTextComponentSerializer.plainText().serialize(messages.component("general.server-name")));
                serverName = cached;
            }
            return cached.name;
        }
        return playerName(claim.ownerId());
    }

    /**
     * Returns a player's last known name.
     *
     * @param playerId the player
     * @return the name, or a shortened UUID if the player never joined
     */
    public @NotNull String playerName(@NotNull UUID playerId) {
        String cached = names.get(playerId);
        if (cached != null) {
            return cached;
        }
        String name = Bukkit.getOfflinePlayer(playerId).getName();
        String resolved = name != null ? name : playerId.toString().substring(0, 8);
        names.put(playerId, resolved);
        return resolved;
    }

    /**
     * Records a player's current name. Called on join so renamed players show correctly.
     *
     * @param player the player
     */
    public void rememberName(@NotNull Player player) {
        names.put(player.getUniqueId(), player.getName());
    }

    /**
     * Drops per-player state. Called on quit.
     *
     * @param playerId the player
     */
    public void forget(@NotNull UUID playerId) {
        lastDenied.remove(playerId);
    }

    private record ServerName(@NotNull MessageService source, @NotNull String name) {
    }
}
