package dev.ninetwofive.claimme.claim;

import dev.ninetwofive.permissions.api.Permissions;
import dev.ninetwofive.permissions.api.PermissionsApi;
import dev.ninetwofive.permissions.api.PlayerData;
import java.util.OptionalInt;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Reads limit overrides from NineTwoFivePermissions. This is the only class that touches its API, and it checks
 * that the plugin is enabled before any API class is loaded, so ClaimMe runs fine without it. The API's reads for
 * online players are in-memory lookups, safe on any thread.
 */
final class PermissionsLimits {

    /** NineTwoFivePermissions' plugin name. */
    static final String PLUGIN = "NineTwoFivePermissions";

    /** Passed as the fallback so "nothing set" can be told apart from every real limit. */
    private static final int NOT_SET = Integer.MIN_VALUE;

    private PermissionsLimits() {
    }

    /**
     * Returns the limit NineTwoFivePermissions sets for {@code key}, using its shared rule: meta {@code <key>},
     * then {@code <key>.unlimited}, then the highest granted {@code <key>.<n>}.
     *
     * @param player the player
     * @param key    the limit key, such as {@code claimme.chunks}
     * @return the limit, with {@code 0} meaning unlimited as in ClaimMe's config; empty when NineTwoFivePermissions
     *         is not installed or sets nothing for this player
     */
    static @NotNull OptionalInt override(@NotNull Player player, @NotNull String key) {
        if (!Bukkit.getPluginManager().isPluginEnabled(PLUGIN)) {
            return OptionalInt.empty();
        }
        return Api.override(player, key);
    }

    /** Separate class so the API types are only loaded once the plugin is known to be enabled. */
    private static final class Api {

        static @NotNull OptionalInt override(@NotNull Player player, @NotNull String key) {
            PermissionsApi api = Permissions.apiOrNull();
            if (api == null) {
                return OptionalInt.empty();
            }
            int limit = api.limit(player, key, NOT_SET);
            if (limit == NOT_SET) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(limit == PlayerData.UNLIMITED ? 0 : limit);
        }
    }
}
