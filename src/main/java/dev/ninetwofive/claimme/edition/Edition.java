package dev.ninetwofive.claimme.edition;

import dev.ninetwofive.claimme.claim.ClaimPricing;
import dev.ninetwofive.claimme.command.AdminSubcommand;
import dev.ninetwofive.claimme.gui.ClaimHomeMenu;
import dev.ninetwofive.claimme.gui.Menu;
import dev.ninetwofive.claimme.gui.MenuContext;
import dev.ninetwofive.claimme.visual.BorderRenderer;
import java.util.List;
import java.util.ServiceLoader;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The features that differ between ClaimMe Lite and ClaimMe Premium.
 *
 * <p>The Lite jar contains only this interface's defaults, which make up the Lite feature set. The Premium
 * jar adds an implementation, registered in {@code META-INF/services}, that {@link #load(ClassLoader)}
 * finds. Premium code is compiled into its own source set and is not in the Lite jar at all, so no
 * setting can turn it on there.</p>
 */
public interface Edition {

    /**
     * Finds the Premium edition if it is in the jar, otherwise returns {@link #LITE}.
     *
     * @param loader the plugin's class loader
     * @return the edition
     */
    static @NotNull Edition load(@NotNull ClassLoader loader) {
        return ServiceLoader.load(Edition.class, loader).findFirst().orElse(LITE);
    }

    /** ClaimMe Lite: every default below. */
    Edition LITE = () -> "Lite";

    /**
     * Returns the edition's name, shown in {@code /claimadmin version} and the startup log.
     *
     * @return {@code Lite} or {@code Premium}
     */
    @NotNull String name();

    /**
     * Returns what claiming costs. Called once on enable, before any claim can be made.
     *
     * @param context the plugin's services
     * @return the pricing; Lite is always free
     */
    default @NotNull ClaimPricing createPricing(@NotNull EditionContext context) {
        return ClaimPricing.FREE;
    }

    /**
     * Returns the border renderer to use, or {@code null} for particle borders.
     *
     * @param context the plugin's services
     * @return the renderer, or {@code null}
     */
    default @Nullable BorderRenderer createBorderRenderer(@NotNull EditionContext context) {
        return null;
    }

    /**
     * Returns the menu that {@code /claim}, the claim tool and the Claim Anchor open, and that other menus go
     * back to.
     *
     * @param menus  menu services
     * @param viewer the player
     * @return the menu, not yet open
     */
    default @NotNull Menu mainMenu(@NotNull MenuContext menus, @NotNull Player viewer) {
        return new ClaimHomeMenu(menus, viewer);
    }

    /**
     * Starts the edition's background tasks once everything else is running.
     *
     * @param context the plugin's services
     * @param menus   menu services
     */
    default void enable(@NotNull EditionContext context, @NotNull MenuContext menus) {
    }

    /**
     * Returns extra {@code /claimadmin} subcommands.
     *
     * @param context the plugin's services
     * @return the subcommands, none in Lite
     */
    default @NotNull List<AdminSubcommand> adminSubcommands(@NotNull EditionContext context) {
        return List.of();
    }
}
