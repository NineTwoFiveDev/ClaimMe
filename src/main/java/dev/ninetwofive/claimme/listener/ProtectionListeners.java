package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.List;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.jetbrains.annotations.NotNull;

/**
 * Registers the complete protection suite. Kept in one place so the plugin cannot start with only part of
 * it.
 */
public final class ProtectionListeners {

    private ProtectionListeners() {
    }

    /**
     * Registers every protection and notification listener.
     *
     * @param plugin     the owning plugin
     * @param protection the protection service
     * @param config     the configuration manager
     * @return the registered listeners
     */
    public static @NotNull List<Listener> registerAll(@NotNull Plugin plugin, @NotNull ProtectionService protection,
                                                      @NotNull ConfigManager config) {
        List<Listener> listeners = List.of(
                new BlockProtectionListener(protection),
                new InteractProtectionListener(protection),
                new EntityProtectionListener(protection),
                new EnvironmentProtectionListener(protection),
                new ClaimNotificationListener(protection, config));
        PluginManager manager = plugin.getServer().getPluginManager();
        for (Listener listener : listeners) {
            manager.registerEvents(listener, plugin);
        }
        return listeners;
    }
}
