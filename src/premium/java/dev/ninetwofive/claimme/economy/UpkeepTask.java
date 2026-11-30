package dev.ninetwofive.claimme.economy;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.scheduler.TaskHandle;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Charges claim upkeep through NineTwoFiveBanking.
 *
 * <p>Every few minutes, on the global thread, the task collects each owner's claims whose upkeep is due
 * ({@code economy.upkeep.interval-hours} since it was last settled) and charges the owner once for all of
 * their due chunks. If the payment fails the claims are marked unpaid and the owner is warned; a claim
 * still unpaid {@code economy.upkeep.grace-days} after its first missed payment is released. Admin claims
 * never pay upkeep. The state lives on the claims and is saved with them, so restarts do not reset the
 * schedule.</p>
 */
public final class UpkeepTask {

    /** How often the task looks for due claims, in ticks (5 minutes). */
    private static final long CHECK_PERIOD_TICKS = 20L * 60L * 5L;
    private static final long FIRST_CHECK_TICKS = 20L * 60L;

    private final ClaimCache cache;
    private final ClaimStorageService storage;
    private final ConfigManager config;
    private final EconomyService economy;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private @Nullable TaskHandle task;

    /**
     * Creates the task.
     *
     * @param cache     claim cache
     * @param storage   storage, for releasing claims
     * @param config    configuration
     * @param economy   economy
     * @param scheduler scheduler
     * @param logger    logger
     */
    public UpkeepTask(@NotNull ClaimCache cache, @NotNull ClaimStorageService storage, @NotNull ConfigManager config,
                      @NotNull EconomyService economy, @NotNull TaskScheduler scheduler, @NotNull Logger logger) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.config = Objects.requireNonNull(config, "config");
        this.economy = Objects.requireNonNull(economy, "economy");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Starts checking. Safe to call once; later calls do nothing.
     */
    public void start() {
        if (task == null) {
            task = scheduler.runGlobalTimer(this::run, FIRST_CHECK_TICKS, CHECK_PERIOD_TICKS);
        }
    }

    /**
     * Stops checking.
     */
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /**
     * Runs one upkeep pass now. Must be called on the global thread.
     */
    public void run() {
        if (!economy.isUpkeepActive()) {
            return;
        }
        PluginSettings.Upkeep settings = config.settings().economy().upkeep();
        long now = System.currentTimeMillis();
        long interval = settings.intervalHours() * 3_600_000L;
        long grace = settings.graceDays() * 86_400_000L;

        Map<UUID, List<Claim>> due = new HashMap<>();
        for (Claim claim : cache.allClaims()) {
            if (!claim.isAdminClaim()
                    && UpkeepRules.isDue(claim.upkeepPaidAt(), claim.createdAt().toEpochMilli(), now, interval)) {
                due.computeIfAbsent(claim.ownerId(), ignored -> new ArrayList<>()).add(claim);
            }
        }
        int released = 0;
        for (Map.Entry<UUID, List<Claim>> entry : due.entrySet()) {
            released += settle(entry.getKey(), entry.getValue(), now, grace);
        }
        if (released > 0) {
            logger.info("Released " + released + " claim(s) with unpaid upkeep.");
        }
    }

    private int settle(@NotNull UUID ownerId, @NotNull List<Claim> claims, long now, long grace) {
        int chunks = 0;
        for (Claim claim : claims) {
            chunks += claim.chunkCount();
        }
        double cost = economy.upkeepFor(chunks);
        OfflinePlayer owner = Bukkit.getOfflinePlayer(ownerId);
        if (economy.charge(owner, cost)) {
            for (Claim claim : claims) {
                claim.recordUpkeep(now, 0L);
            }
            if (cost > 0) {
                notify(ownerId, "economy.upkeep-charged",
                        Placeholder.unparsed("cost", economy.format(cost)),
                        Placeholder.unparsed("chunks", Integer.toString(chunks)));
            }
            return 0;
        }
        int released = 0;
        long soonest = Long.MAX_VALUE;
        for (Claim claim : claims) {
            long unpaidSince = claim.upkeepUnpaidSince() > 0 ? claim.upkeepUnpaidSince() : now;
            if (UpkeepRules.isPastGrace(unpaidSince, now, grace)) {
                storage.delete(claim);
                released++;
                notify(ownerId, "economy.upkeep-released", Placeholder.unparsed("claim", claim.name()));
            } else {
                claim.recordUpkeep(now, unpaidSince);
                soonest = Math.min(soonest, UpkeepRules.daysLeft(unpaidSince, now, grace));
            }
        }
        if (soonest != Long.MAX_VALUE) {
            notify(ownerId, "economy.upkeep-failed",
                    Placeholder.unparsed("cost", economy.format(cost)),
                    Placeholder.unparsed("days", Long.toString(soonest)));
        }
        return released;
    }

    private void notify(@NotNull UUID ownerId, @NotNull String key, @NotNull TagResolver... placeholders) {
        Player player = Bukkit.getPlayer(ownerId);
        if (player != null) {
            scheduler.runAtEntity(player, () -> config.messages().send(player, key, placeholders), null);
        }
    }
}
