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
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Releases the claims of players who have not been online for {@code expiration.inactive-days}.
 *
 * <p>Runs every {@code expiration.check-interval-minutes}. A player's last-seen time comes from the server's
 * own player data, which Paper reads from disk for offline players, so the scan runs on an async thread
 * and only the releases hop to the global thread; a server with thousands of owners never stalls a tick. The claim's creation time also
 * counts as activity, so claims imported for players who never joined this server get a full period
 * before they expire. Admin claims never expire.</p>
 */
public final class ExpirationTask {

    private static final long FIRST_CHECK_SECONDS = 120L;

    private final ClaimCache cache;
    private final ClaimStorageService storage;
    private final ConfigManager config;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private @Nullable TaskHandle task;

    /**
     * Creates the task.
     *
     * @param cache     claim cache
     * @param storage   storage, for releasing claims
     * @param config    configuration
     * @param scheduler scheduler
     * @param logger    logger
     */
    public ExpirationTask(@NotNull ClaimCache cache, @NotNull ClaimStorageService storage, @NotNull ConfigManager config,
                          @NotNull TaskScheduler scheduler, @NotNull Logger logger) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.config = Objects.requireNonNull(config, "config");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Starts checking, using the interval from config at the time of the call.
     */
    public void start() {
        if (task == null) {
            long period = Math.max(1L, config.settings().expiration().checkIntervalMinutes());
            task = scheduler.runAsyncTimer(this::scan, FIRST_CHECK_SECONDS, period * 60L, TimeUnit.SECONDS);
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
     * Runs one expiry pass: finds expired claims on the calling (async) thread, then releases them on the
     * global thread.
     */
    public void scan() {
        PluginSettings.Expiration settings = config.settings().expiration();
        if (settings.inactiveDays() <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<UUID, List<Claim>> byOwner = new HashMap<>();
        for (Claim claim : cache.allClaims()) {
            if (!claim.isAdminClaim()) {
                byOwner.computeIfAbsent(claim.ownerId(), ignored -> new ArrayList<>()).add(claim);
            }
        }
        List<Claim> expired = new ArrayList<>();
        for (Map.Entry<UUID, List<Claim>> entry : byOwner.entrySet()) {
            OfflinePlayer owner = Bukkit.getOfflinePlayer(entry.getKey());
            if (owner.isOnline()) {
                continue;
            }
            long lastSeen = owner.getLastSeen();
            for (Claim claim : entry.getValue()) {
                if (UpkeepRules.isInactive(lastSeen, claim.createdAt().toEpochMilli(), now, settings.inactiveDays())) {
                    expired.add(claim);
                }
            }
        }
        if (expired.isEmpty()) {
            return;
        }
        scheduler.runGlobal(() -> {
            int released = 0;
            for (Claim claim : expired) {
                // Skip claims that changed hands or were removed since the scan.
                if (cache.getById(claim.id()).orElse(null) == claim && !Bukkit.getOfflinePlayer(claim.ownerId()).isOnline()) {
                    storage.delete(claim);
                    released++;
                }
            }
            if (released > 0) {
                logger.info("Released " + released + " claim(s) of players inactive for " + settings.inactiveDays()
                        + " days or more.");
            }
        });
    }
}
