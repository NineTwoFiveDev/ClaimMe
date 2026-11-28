package dev.ninetwofive.claimme.economy;

import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import java.util.Objects;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Claim prices and refunds, on top of an {@link EconomyHook}. Everything is free when
 * {@code economy.enabled} is off or no economy plugin is installed.
 */
public final class EconomyService {

    private final ConfigManager config;
    private final EconomyHook hook;

    /**
     * Creates the service.
     *
     * @param config configuration
     * @param hook   the economy plugin, or {@link EconomyHook#NONE}
     */
    public EconomyService(@NotNull ConfigManager config, @NotNull EconomyHook hook) {
        this.config = Objects.requireNonNull(config, "config");
        this.hook = Objects.requireNonNull(hook, "hook");
    }

    /**
     * Returns whether claims cost money: the economy is enabled in config and a provider is ready.
     *
     * @return {@code true} if charging is active
     */
    public boolean isActive() {
        return config.settings().economy().enabled() && hook.isAvailable();
    }

    /**
     * Returns whether upkeep is charged.
     *
     * @return {@code true} if upkeep is active
     */
    public boolean isUpkeepActive() {
        return isActive() && config.settings().economy().upkeep().enabled();
    }

    /**
     * Returns the price of claiming one chunk, or {@code 0} if claiming is free.
     *
     * @return the price
     */
    public double chunkPrice() {
        return isActive() ? Math.max(0.0, settings().costPerChunk()) : 0.0;
    }

    /**
     * Returns the refund for giving up some chunks, or {@code 0}.
     *
     * @param chunks number of chunks
     * @return the refund
     */
    public double refundFor(int chunks) {
        if (!isActive() || chunks <= 0) {
            return 0.0;
        }
        return EconomyMath.refund(settings().costPerChunk(), settings().refundRatio(), chunks);
    }

    /**
     * Returns the upkeep owed for some chunks for one interval, or {@code 0}.
     *
     * @param chunks number of chunks
     * @return the amount
     */
    public double upkeepFor(int chunks) {
        if (!isUpkeepActive() || chunks <= 0) {
            return 0.0;
        }
        return EconomyMath.upkeep(settings().upkeep().costPerChunk(), chunks);
    }

    /**
     * Returns whether a player can afford an amount. Free amounts are always affordable.
     *
     * @param player the player
     * @param amount the amount
     * @return {@code true} if affordable
     */
    public boolean canAfford(@NotNull OfflinePlayer player, double amount) {
        return amount <= 0.0 || hook.has(player, amount);
    }

    /**
     * Charges a player. Free amounts always succeed.
     *
     * @param player the player
     * @param amount the amount
     * @return {@code true} if paid
     */
    public boolean charge(@NotNull OfflinePlayer player, double amount) {
        return amount <= 0.0 || hook.withdraw(player, amount);
    }

    /**
     * Pays a player. Zero amounts succeed without contacting the economy.
     *
     * @param player the player
     * @param amount the amount
     * @return {@code true} if paid
     */
    public boolean pay(@NotNull OfflinePlayer player, double amount) {
        return amount <= 0.0 || hook.deposit(player, amount);
    }

    /**
     * Formats money for messages.
     *
     * @param amount the amount
     * @return the text
     */
    public @NotNull String format(double amount) {
        return hook.format(amount);
    }

    private @NotNull PluginSettings.Economy settings() {
        return config.settings().economy();
    }
}
