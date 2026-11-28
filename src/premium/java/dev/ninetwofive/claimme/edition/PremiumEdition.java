package dev.ninetwofive.claimme.edition;

import dev.ninetwofive.claimme.claim.ClaimPricing;
import dev.ninetwofive.claimme.command.AdminSubcommand;
import dev.ninetwofive.claimme.command.ImportSubcommand;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.economy.EconomyHook;
import dev.ninetwofive.claimme.economy.EconomyService;
import dev.ninetwofive.claimme.economy.ExpirationTask;
import dev.ninetwofive.claimme.economy.UpkeepTask;
import dev.ninetwofive.claimme.economy.VaultEconomyHook;
import dev.ninetwofive.claimme.gui.ChunkMapMenu;
import dev.ninetwofive.claimme.gui.Menu;
import dev.ninetwofive.claimme.gui.MenuContext;
import dev.ninetwofive.claimme.migration.GriefPreventionImporter;
import dev.ninetwofive.claimme.visual.BorderRenderer;
import dev.ninetwofive.claimme.visual.DisplayBorderRenderer;
import java.util.List;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * ClaimMe Premium: the chunk map, glowing wall borders, Vault prices and upkeep, inactive-claim expiry and
 * the GriefPrevention import. Found through {@code META-INF/services}, so it is used whenever it is in the
 * jar. Needs a public no-argument constructor for {@link java.util.ServiceLoader}.
 */
public final class PremiumEdition implements Edition {

    private @Nullable EconomyService economy;

    @Override
    public @NotNull String name() {
        return "Premium";
    }

    @Override
    public @NotNull ClaimPricing createPricing(@NotNull EditionContext context) {
        return economy(context);
    }

    @Override
    public @Nullable BorderRenderer createBorderRenderer(@NotNull EditionContext context) {
        if (context.config().settings().visuals().borderMode() != PluginSettings.BorderMode.DISPLAY) {
            return null;
        }
        return new DisplayBorderRenderer(context.plugin(), context.scheduler(),
                () -> context.config().settings().visuals());
    }

    @Override
    public @NotNull Menu mainMenu(@NotNull MenuContext menus, @NotNull Player viewer) {
        return new ChunkMapMenu(menus, viewer);
    }

    @Override
    public void enable(@NotNull EditionContext context, @NotNull MenuContext menus) {
        new UpkeepTask(context.cache(), context.storage(), context.config(), economy(context), context.scheduler(),
                context.logger()).start();
        new ExpirationTask(context.cache(), context.storage(), context.config(), context.scheduler(),
                context.logger()).start();
    }

    @Override
    public @NotNull List<AdminSubcommand> adminSubcommands(@NotNull EditionContext context) {
        GriefPreventionImporter importer = new GriefPreventionImporter(context.cache(), context.storage(),
                () -> context.config().settings().protection().defaultFlagMask());
        return List.of(new ImportSubcommand(context.plugin(), context.scheduler(), context.config(), importer));
    }

    /**
     * Returns the economy, creating it on first use. Vault's economy provider is looked up lazily, so one
     * that enables after ClaimMe is still found.
     */
    private synchronized @NotNull EconomyService economy(@NotNull EditionContext context) {
        EconomyService current = economy;
        if (current == null) {
            EconomyHook hook = context.plugin().getServer().getPluginManager().isPluginEnabled("Vault")
                    ? new VaultEconomyHook(context.plugin().getServer().getServicesManager(), context.logger())
                    : EconomyHook.NONE;
            current = new EconomyService(context.config(), hook);
            economy = current;
        }
        return current;
    }
}
