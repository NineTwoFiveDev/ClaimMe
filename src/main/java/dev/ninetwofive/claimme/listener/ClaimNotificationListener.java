package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells players when they walk or teleport into or out of a claim, on the ActionBar (or as a title, if
 * {@code notifications.entry-title} is on).
 *
 * <p>{@link PlayerMoveEvent} fires many times per second per player, so the handler returns immediately
 * unless the player crossed into a different chunk, and only then does two cache lookups.</p>
 */
public final class ClaimNotificationListener implements Listener {

    private final ProtectionService protection;
    private final ConfigManager config;

    /**
     * Creates the listener.
     *
     * @param protection the protection service, for claim lookups and owner names
     * @param config     the configuration
     */
    public ClaimNotificationListener(@NotNull ProtectionService protection, @NotNull ConfigManager config) {
        this.protection = Objects.requireNonNull(protection, "protection");
        this.config = Objects.requireNonNull(config, "config");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(@NotNull PlayerMoveEvent event) {
        handle(event.getPlayer(), event.getFrom(), event.getTo());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(@NotNull PlayerTeleportEvent event) {
        handle(event.getPlayer(), event.getFrom(), event.getTo());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(@NotNull PlayerJoinEvent event) {
        protection.rememberName(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        protection.forget(event.getPlayer().getUniqueId());
    }

    private void handle(@NotNull Player player, @NotNull Location from, @NotNull Location to) {
        if (from.getWorld() == to.getWorld()
                && (from.getBlockX() >> 4) == (to.getBlockX() >> 4)
                && (from.getBlockZ() >> 4) == (to.getBlockZ() >> 4)) {
            return;
        }
        PluginSettings.Notifications settings = config.settings().notifications();
        if (!settings.entryExitActionBar() && !settings.entryTitle()) {
            return;
        }
        Claim fromClaim = protection.claimAt(from);
        Claim toClaim = protection.claimAt(to);
        if (fromClaim == toClaim) {
            return;
        }
        MessageService messages = config.messages();
        if (toClaim != null) {
            String key = toClaim.ownerId().equals(player.getUniqueId()) && !toClaim.isAdminClaim()
                    ? "notifications.enter-own-claim" : "notifications.enter-claim";
            show(player, messages, key, resolvers(toClaim), settings.entryTitle());
        } else {
            show(player, messages, "notifications.leave-claim", resolvers(fromClaim), false);
        }
    }

    private @NotNull TagResolver resolvers(@Nullable Claim claim) {
        if (claim == null) {
            return TagResolver.empty();
        }
        return TagResolver.resolver(Placeholder.unparsed("owner", protection.ownerName(claim)),
                Placeholder.unparsed("claim", claim.name()));
    }

    private static void show(@NotNull Player player, @NotNull MessageService messages, @NotNull String key,
                             @NotNull TagResolver resolvers, boolean asTitle) {
        messages.render(key, resolvers).ifPresent(message -> {
            if (asTitle) {
                player.showTitle(Title.title(Component.empty(), message));
            } else {
                player.sendActionBar(message);
            }
        });
    }
}
