package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.edition.Edition;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.visual.BorderVisualizer;
import java.util.Objects;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * The services every menu needs, bundled so menus can open each other without long constructors.
 *
 * @param claims    claim actions and rules
 * @param config    settings and messages
 * @param scheduler the platform scheduler, used to open menus on the viewer's thread
 * @param borders   claim border display
 * @param edition   Lite or Premium, which decides the main menu
 */
public record MenuContext(@NotNull ClaimService claims, @NotNull ConfigManager config,
                          @NotNull TaskScheduler scheduler, @NotNull BorderVisualizer borders,
                          @NotNull Edition edition) {

    /**
     * Validates the record.
     */
    public MenuContext {
        Objects.requireNonNull(claims, "claims");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(borders, "borders");
        Objects.requireNonNull(edition, "edition");
    }

    /**
     * Returns the current message service.
     *
     * @return the messages
     */
    public @NotNull MessageService messages() {
        return config.messages();
    }

    /**
     * Returns the edition's main menu: the chunk map in Premium, the claim menu in Lite.
     *
     * @param viewer the player
     * @return the menu, not yet open
     */
    public @NotNull Menu mainMenu(@NotNull Player viewer) {
        return edition.mainMenu(this, viewer);
    }
}
