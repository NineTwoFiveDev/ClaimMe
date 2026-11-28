package dev.ninetwofive.claimme.claim;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.cache.ClaimCache.ChunkRemoval;
import dev.ninetwofive.claimme.cache.ClaimCache.IndexResult;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.economy.EconomyService;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.protection.ProtectionService;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Every claim change a player can make, with all the rules applied: claiming and unclaiming chunks,
 * deleting claims, toggling flags, and trusting players. Menus, the Claim Anchor and commands all go
 * through here, so the rules are enforced in one place.
 *
 * <p>Call from the acting player's thread (it reads their statistics and permissions). Changes are written
 * to the cache immediately and saved to the database asynchronously.</p>
 */
public final class ClaimService {

    private final ClaimCache cache;
    private final ClaimStorageService storage;
    private final ConfigManager config;
    private final ProtectionService protection;
    private final EconomyService economy;

    /**
     * Creates the service.
     *
     * @param cache      the claim index
     * @param storage    persistence
     * @param config     settings and messages
     * @param protection owner names and bypass checks
     * @param economy    claim prices and refunds
     */
    public ClaimService(@NotNull ClaimCache cache, @NotNull ClaimStorageService storage, @NotNull ConfigManager config,
                        @NotNull ProtectionService protection, @NotNull EconomyService economy) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.config = Objects.requireNonNull(config, "config");
        this.protection = Objects.requireNonNull(protection, "protection");
        this.economy = Objects.requireNonNull(economy, "economy");
    }

    /**
     * Returns the claim index.
     *
     * @return the cache
     */
    public @NotNull ClaimCache cache() {
        return cache;
    }

    /**
     * Returns the protection service, for owner names.
     *
     * @return the protection service
     */
    public @NotNull ProtectionService protection() {
        return protection;
    }

    // ------------------------------------------------------------------ limits

    /**
     * Returns how many chunks a player may own in total.
     *
     * @param player the player
     * @return the allowance, or {@link ClaimLimits#UNLIMITED}
     */
    public int maxChunks(@NotNull Player player) {
        if (protection.canBypass(player)) {
            return ClaimLimits.UNLIMITED;
        }
        PluginSettings.Claims claims = config.settings().claims();
        return ClaimLimits.maxChunks(claims.startingChunks(), claims.chunksPerInterval(), claims.earnIntervalMinutes(),
                player.getStatistic(Statistic.PLAY_ONE_MINUTE), claims.maxChunksPerPlayer(),
                ClaimLimits.chunkPermission(player));
    }

    /**
     * Returns how many separate claims a player may own.
     *
     * @param player the player
     * @return the allowance, or {@link ClaimLimits#UNLIMITED}
     */
    public int maxClaims(@NotNull Player player) {
        if (protection.canBypass(player)) {
            return ClaimLimits.UNLIMITED;
        }
        return ClaimLimits.maxClaims(config.settings().claims().maxClaimsPerPlayer(), ClaimLimits.claimPermission(player));
    }

    // ------------------------------------------------------------------ claim / unclaim

    /**
     * Claims a chunk for a player. A chunk touching one of the player's claims extends it; otherwise a new
     * claim is created.
     *
     * @param player the player
     * @param world  the chunk's world
     * @param chunkX chunk X
     * @param chunkZ chunk Z
     * @return the outcome
     */
    public @NotNull ActionResult claimChunk(@NotNull Player player, @NotNull World world, int chunkX, int chunkZ) {
        PluginSettings.Claims rules = config.settings().claims();
        UUID playerId = player.getUniqueId();
        boolean bypass = protection.canBypass(player);
        if (!rules.isClaimingAllowed(world.getName()) && !bypass) {
            return ActionResult.fail("claim.world-disabled");
        }
        ClaimChunk chunk = new ClaimChunk(world.getUID(), chunkX, chunkZ);
        Claim existing = cache.getClaimAt(chunk);
        if (existing != null) {
            return existing.ownerId().equals(playerId) && !existing.isAdminClaim()
                    ? ActionResult.fail("claim.already-yours")
                    : ActionResult.fail("claim.already-claimed", owner(existing));
        }
        if (!bypass && rules.bufferChunks() > 0
                && cache.findForeignClaimWithin(chunk, rules.bufferChunks(), playerId).isPresent()) {
            return ActionResult.fail("claim.too-close");
        }
        int used = cache.chunkCountOwnedBy(playerId);
        int max = maxChunks(player);
        if (used >= max) {
            return ActionResult.fail("claim.limit-reached", Placeholder.unparsed("max", ClaimLimits.format(max)));
        }
        double price = economy.chunkPrice();
        if (!economy.canAfford(player, price)) {
            return ActionResult.fail("economy.cannot-afford", Placeholder.unparsed("cost", economy.format(price)));
        }
        Optional<Claim> adjacent = adjacentOwnClaim(playerId, chunk);
        Claim target;
        boolean created = false;
        if (adjacent.isPresent()) {
            target = adjacent.get();
            IndexResult added = cache.addChunk(target, chunk);
            if (!added.isSuccess()) {
                return conflictResult(added);
            }
        } else {
            int claims = cache.claimCountOwnedBy(playerId);
            int maxClaims = maxClaims(player);
            if (claims >= maxClaims) {
                return ActionResult.fail("claim.claim-limit-reached",
                        Placeholder.unparsed("max", ClaimLimits.format(maxClaims)));
            }
            target = Claim.create(playerId, world.getUID(), defaultName(player),
                    config.settings().protection().defaultFlagMask());
            cache.register(target);
            IndexResult added = cache.addChunk(target, chunk);
            if (!added.isSuccess()) {
                cache.unregister(target);
                return conflictResult(added);
            }
            created = true;
        }
        if (!economy.charge(player, price)) {
            // The balance changed between the check and the charge: undo the claim.
            if (created) {
                cache.unregister(target);
            } else {
                cache.removeChunk(target, chunk);
            }
            return ActionResult.fail("economy.cannot-afford", Placeholder.unparsed("cost", economy.format(price)));
        }
        if (price > 0) {
            config.messages().send(player, "economy.claim-charged", Placeholder.unparsed("cost", economy.format(price)));
        }
        storage.save(target);
        return ActionResult.ok("claim.created", target,
                Placeholder.unparsed("used", Integer.toString(used + 1)),
                Placeholder.unparsed("max", ClaimLimits.format(max)),
                Placeholder.unparsed("claim", target.name()));
    }

    /**
     * Unclaims a chunk. The owner (or a bypassing admin) may do this, as long as it would not split the
     * claim in two when {@code require-adjacent-chunks} is on. Removing the last chunk deletes the claim.
     *
     * @param player the player
     * @param world  the chunk's world
     * @param chunkX chunk X
     * @param chunkZ chunk Z
     * @return the outcome
     */
    public @NotNull ActionResult unclaimChunk(@NotNull Player player, @NotNull World world, int chunkX, int chunkZ) {
        ClaimChunk chunk = new ClaimChunk(world.getUID(), chunkX, chunkZ);
        Claim claim = cache.getClaimAt(chunk);
        if (claim == null) {
            return ActionResult.fail("claim.not-claimed");
        }
        if (!canManage(player, claim)) {
            return ActionResult.fail("claim.not-owner", owner(claim));
        }
        if (config.settings().claims().requireAdjacentChunks() && !claim.isContiguousWithout(chunk)) {
            return ActionResult.fail("claim.would-split");
        }
        ChunkRemoval removal = storage.removeChunk(claim, chunk);
        if (removal != ChunkRemoval.NOT_IN_CLAIM) {
            refund(player, claim, 1);
        }
        return switch (removal) {
            case REMOVED -> ActionResult.ok("claim.removed", claim, Placeholder.unparsed("claim", claim.name()));
            case CLAIM_DELETED -> ActionResult.ok("claim.deleted", claim, Placeholder.unparsed("claim", claim.name()));
            case NOT_IN_CLAIM -> ActionResult.fail("claim.not-claimed");
        };
    }

    /**
     * Deletes a whole claim.
     *
     * @param player the player
     * @param claim  the claim
     * @return the outcome
     */
    public @NotNull ActionResult deleteClaim(@NotNull Player player, @NotNull Claim claim) {
        if (!canManage(player, claim)) {
            return ActionResult.fail("claim.not-owner", owner(claim));
        }
        int chunks = claim.chunkCount();
        storage.delete(claim);
        refund(player, claim, chunks);
        return ActionResult.ok("claim.deleted", claim, Placeholder.unparsed("claim", claim.name()));
    }

    /**
     * Pays the claim's owner back part of the price of chunks they gave up. Admin claims are never
     * refunded. The acting player is told if they are the owner.
     */
    private void refund(@NotNull Player actor, @NotNull Claim claim, int chunks) {
        if (claim.isAdminClaim()) {
            return;
        }
        double amount = economy.refundFor(chunks);
        if (amount <= 0) {
            return;
        }
        OfflinePlayer owner = actor.getUniqueId().equals(claim.ownerId())
                ? actor : Bukkit.getOfflinePlayer(claim.ownerId());
        if (economy.pay(owner, amount) && owner == actor) {
            config.messages().send(actor, "economy.refunded", Placeholder.unparsed("cost", economy.format(amount)));
        }
    }

    // ------------------------------------------------------------------ settings

    /**
     * Flips a claim flag.
     *
     * @param player the player
     * @param claim  the claim
     * @param flag   the flag
     * @return the outcome; its message names the flag and its new state
     */
    public @NotNull ActionResult toggleFlag(@NotNull Player player, @NotNull Claim claim, @NotNull ClaimFlag flag) {
        if (!canManage(player, claim)) {
            return ActionResult.fail("claim.not-owner", owner(claim));
        }
        boolean enabled = claim.toggleFlag(flag);
        storage.save(claim);
        var messages = config.messages();
        return ActionResult.ok("flags.toggled", claim,
                Placeholder.component("flag", messages.component(flag.messageKey())),
                Placeholder.component("state", messages.component(enabled ? "flags.state-on" : "flags.state-off")));
    }

    /**
     * Trusts a player in a claim.
     *
     * @param actor      the player making the change
     * @param claim      the claim
     * @param targetId   the player to trust
     * @param targetName their name, for the message
     * @return the outcome
     */
    public @NotNull ActionResult trust(@NotNull Player actor, @NotNull Claim claim, @NotNull UUID targetId,
                                       @NotNull String targetName) {
        if (!canManage(actor, claim)) {
            return ActionResult.fail("claim.not-owner", owner(claim));
        }
        if (targetId.equals(claim.ownerId())) {
            return ActionResult.fail("trust.self");
        }
        claim.setRole(targetId, ClaimRole.TRUSTED);
        cache.touch();
        storage.save(claim);
        return ActionResult.ok("trust.added", claim, Placeholder.unparsed("player", targetName),
                Placeholder.component("role", config.messages().component("trust.roles.trusted")));
    }

    /**
     * Removes a player's trust from a claim.
     *
     * @param actor      the player making the change
     * @param claim      the claim
     * @param targetId   the player to remove
     * @param targetName their name, for the message
     * @return the outcome
     */
    public @NotNull ActionResult untrust(@NotNull Player actor, @NotNull Claim claim, @NotNull UUID targetId,
                                         @NotNull String targetName) {
        if (!canManage(actor, claim)) {
            return ActionResult.fail("claim.not-owner", owner(claim));
        }
        if (targetId.equals(claim.ownerId())) {
            return ActionResult.fail("trust.self");
        }
        claim.setRole(targetId, ClaimRole.VISITOR);
        cache.touch();
        storage.save(claim);
        return ActionResult.ok("trust.removed", claim, Placeholder.unparsed("player", targetName));
    }

    /**
     * Returns whether a player may change a claim's settings, trust and chunks.
     *
     * @param player the player
     * @param claim  the claim
     * @return {@code true} for the owner and bypassing admins
     */
    public boolean canManage(@NotNull Player player, @NotNull Claim claim) {
        return claim.hasPermission(player.getUniqueId(), ClaimPermission.MANAGE) || protection.canBypass(player);
    }

    /**
     * Sends a result's message to the player in chat.
     *
     * @param player the player
     * @param result the result
     */
    public void report(@NotNull Player player, @NotNull ActionResult result) {
        config.messages().send(player, result.messageKey(), result.placeholders());
    }

    // ------------------------------------------------------------------ helpers

    private @NotNull Optional<Claim> adjacentOwnClaim(@NotNull UUID playerId, @NotNull ClaimChunk chunk) {
        for (ClaimChunk neighbour : chunk.edgeNeighbours()) {
            Claim claim = cache.getClaimAt(neighbour);
            if (claim != null && claim.ownerId().equals(playerId) && !claim.isAdminClaim()) {
                return Optional.of(claim);
            }
        }
        return Optional.empty();
    }

    private @NotNull ActionResult conflictResult(@NotNull IndexResult result) {
        if (result instanceof IndexResult.Conflict conflict) {
            return ActionResult.fail("claim.already-claimed", owner(conflict.existing()));
        }
        return ActionResult.fail("claim.not-claimed");
    }

    private @NotNull String defaultName(@NotNull Player player) {
        return PlainTextComponentSerializer.plainText().serialize(
                config.messages().component("claim.default-name", Placeholder.unparsed("player", player.getName())));
    }

    private @NotNull net.kyori.adventure.text.minimessage.tag.resolver.TagResolver owner(@Nullable Claim claim) {
        return Placeholder.unparsed("owner", claim == null ? "" : protection.ownerName(claim));
    }
}
