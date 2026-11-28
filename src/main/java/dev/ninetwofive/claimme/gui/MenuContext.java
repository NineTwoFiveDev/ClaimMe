package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.visual.BorderVisualizer;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The services every menu needs, bundled so menus can open each other without long constructors.
 *
 * @param claims    claim actions and rules
 * @param config    settings and messages
 * @param scheduler the platform scheduler, used to open menus on the viewer's thread
 */
public record MenuContext(@NotNull ClaimService claims, @NotNull ConfigManager config,
                          @NotNull TaskScheduler scheduler, @NotNull BorderVisualizer borders) {

    /**
     * Validates the record.
     */
    public MenuContext {
        Objects.requireNonNull(claims, "claims");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(borders, "borders");
    }

    /**
     * Returns the current message service.
     *
     * @return the messages
     */
    public @NotNull MessageService messages() {
        return config.messages();
    }
}
