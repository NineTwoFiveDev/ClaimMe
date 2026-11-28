package dev.ninetwofive.claimme.edition;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/**
 * The services an {@link Edition} builds its features from.
 *
 * @param plugin    the plugin
 * @param scheduler the platform scheduler
 * @param config    settings and messages
 * @param cache     the claim index
 * @param storage   persistence
 */
public record EditionContext(@NotNull JavaPlugin plugin, @NotNull TaskScheduler scheduler,
                             @NotNull ConfigManager config, @NotNull ClaimCache cache,
                             @NotNull ClaimStorageService storage) {

    /**
     * Validates the record.
     */
    public EditionContext {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(cache, "cache");
        Objects.requireNonNull(storage, "storage");
    }

    /**
     * Returns the plugin's logger.
     *
     * @return the logger
     */
    public @NotNull Logger logger() {
        return plugin.getLogger();
    }
}
