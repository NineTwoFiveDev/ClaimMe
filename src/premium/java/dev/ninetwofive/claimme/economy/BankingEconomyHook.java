package dev.ninetwofive.claimme.economy;

import dev.ninetwofive.banking.api.Banking;
import dev.ninetwofive.banking.api.Economy;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * {@link EconomyHook} over NineTwoFiveBanking. Only load this class when NineTwoFiveBanking is enabled, because
 * it links against its API.
 *
 * <p>The economy is looked up on every call, so a reload of NineTwoFiveBanking is picked up. Its withdraw checks
 * the balance and takes the money in one atomic step, so a player can never be charged into the negative.</p>
 */
public final class BankingEconomyHook implements EconomyHook {

    private final Logger logger;
    private volatile boolean announced;

    /**
     * Creates the hook.
     *
     * @param logger logger for the one-time "using NineTwoFiveBanking" line
     */
    public BankingEconomyHook(@NotNull Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    private Economy economy() {
        Economy current = Banking.economyOrNull();
        if (current != null && !announced) {
            announced = true;
            logger.info("Using NineTwoFiveBanking for claim costs and upkeep.");
        }
        return current;
    }

    @Override
    public boolean isAvailable() {
        return economy() != null;
    }

    @Override
    public boolean has(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        return current != null && current.has(player.getUniqueId(), toDecimal(amount));
    }

    @Override
    public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        return current != null && current.withdraw(player.getUniqueId(), toDecimal(amount)).isSuccess();
    }

    @Override
    public boolean deposit(@NotNull OfflinePlayer player, double amount) {
        Economy current = economy();
        return current != null && current.deposit(player.getUniqueId(), toDecimal(amount)).isSuccess();
    }

    @Override
    public @NotNull String format(double amount) {
        Economy current = economy();
        return current == null ? NONE.format(amount) : current.format(toDecimal(amount));
    }

    /** {@code BigDecimal.valueOf} uses the double's shortest text form, so 0.1 becomes 0.1, not 0.1000000000000000055. */
    private static BigDecimal toDecimal(double amount) {
        return BigDecimal.valueOf(amount);
    }
}
