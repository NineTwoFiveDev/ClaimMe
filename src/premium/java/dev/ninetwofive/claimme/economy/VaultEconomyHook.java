package dev.ninetwofive.claimme.economy;

import java.util.Objects;
import java.util.logging.Logger;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EconomyHook} over Vault. The economy provider is looked up lazily, so an economy plugin that
 * enables after ClaimMe is still found. Only load this class when Vault is installed.
 */
public final class VaultEconomyHook implements EconomyHook {

    private final ServicesManager services;
    private final Logger logger;
    private volatile @Nullable Economy economy;
    private volatile boolean announced;

    /**
     * Creates the hook.
     *
     * @param services the server's services manager
     * @param logger   logger for the provider name
     */
    public VaultEconomyHook(@NotNull ServicesManager services, @NotNull Logger logger) {
        this.services = Objects.requireNonNull(services, "services");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    private @Nullable Economy economy() {
        Economy current = economy;
        if (current != null) {
            return current;
        }
        RegisteredServiceProvider<Economy> registration = services.getRegistration(Economy.class);
        if (registration == null) {
            return null;
        }
        current = registration.getProvider();
        economy = current;
        if (!announced) {
            announced = true;
            logger.info("Using " + current.getName() + " through Vault for claim costs and upkeep.");
        }
        return current;
    }

    @Override
    public boolean isAvailable() {
        Economy current = economy();
        return current != null && current.isEnabled();
    }

    @Override
    public boolean has(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        return current != null && current.has(player, amount);
    }

    @Override
    public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        if (current == null) {
            return false;
        }
        EconomyResponse response = current.withdrawPlayer(player, amount);
        return response != null && response.transactionSuccess();
    }

    @Override
    public boolean deposit(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        if (current == null) {
            return false;
        }
        EconomyResponse response = current.depositPlayer(player, amount);
        return response != null && response.transactionSuccess();
    }

    @Override
    public @NotNull String format(double amount) {
        Economy current = economy();
        return current == null ? NONE.format(amount) : current.format(amount);
    }
}
