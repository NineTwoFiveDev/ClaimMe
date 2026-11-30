package dev.ninetwofive.claimme.economy;

import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * The money operations ClaimMe needs from an economy plugin. {@link BankingEconomyHook} implements it
 * over NineTwoFiveBanking; {@link #NONE} is used when NineTwoFiveBanking is missing.
 */
public interface EconomyHook {

    /** No economy: nothing is available, every charge fails, balances are zero. */
    EconomyHook NONE = new EconomyHook() {
        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public boolean has(@NotNull OfflinePlayer player, double amount) {
            return false;
        }

        @Override
        public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
            return false;
        }

        @Override
        public boolean deposit(@NotNull OfflinePlayer player, double amount) {
            return false;
        }

        @Override
        public @NotNull String format(double amount) {
            return String.format(java.util.Locale.ROOT, "%.2f", amount);
        }
    };

    /**
     * Returns whether an economy plugin is ready.
     *
     * @return {@code true} if money can be moved
     */
    boolean isAvailable();

    /**
     * Returns whether a player has at least an amount.
     *
     * @param player the player
     * @param amount the amount
     * @return {@code true} if they can afford it
     */
    boolean has(@NotNull OfflinePlayer player, double amount);

    /**
     * Takes money from a player.
     *
     * @param player the player
     * @param amount the amount, positive
     * @return {@code true} if the money was taken
     */
    boolean withdraw(@NotNull OfflinePlayer player, double amount);

    /**
     * Gives money to a player.
     *
     * @param player the player
     * @param amount the amount, positive
     * @return {@code true} if the money was given
     */
    boolean deposit(@NotNull OfflinePlayer player, double amount);

    /**
     * Formats an amount the way the economy plugin shows money, such as {@code $1,250.00}.
     *
     * @param amount the amount
     * @return the text
     */
    @NotNull String format(double amount);
}
