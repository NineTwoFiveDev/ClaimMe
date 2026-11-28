package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.protection.Culprits;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.Objects;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Stops players without permission from changing blocks in a claim: breaking, placing, buckets, signs,
 * lighting fires, and placing or breaking paintings, item frames, armour stands, boats and minecarts.
 */
public final class BlockProtectionListener implements Listener {

    private static final String DENY_BUILD = "protection.denied-build";
    private static final String DENY_BREAK = "protection.denied-break";

    private final ProtectionService protection;

    /**
     * Creates the listener.
     *
     * @param protection the protection service
     */
    public BlockProtectionListener(@NotNull ProtectionService protection) {
        this.protection = Objects.requireNonNull(protection, "protection");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(@NotNull BlockBreakEvent event) {
        if (!protection.check(event.getPlayer(), event.getBlock(), ClaimPermission.BUILD, DENY_BREAK)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(@NotNull BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (event instanceof BlockMultiPlaceEvent multi) {
            // Beds and doors occupy two blocks, which may straddle a claim border.
            for (BlockState state : multi.getReplacedBlockStates()) {
                if (!protection.check(player, state.getBlock(), ClaimPermission.BUILD, DENY_BUILD)) {
                    event.setCancelled(true);
                    return;
                }
            }
            return;
        }
        if (!protection.check(player, event.getBlockPlaced(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(@NotNull PlayerBucketEmptyEvent event) {
        if (!protection.check(event.getPlayer(), event.getBlock(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(@NotNull PlayerBucketFillEvent event) {
        if (!protection.check(event.getPlayer(), event.getBlockClicked(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEntity(@NotNull PlayerBucketEntityEvent event) {
        if (!protection.check(event.getPlayer(), event.getEntity().getLocation(), ClaimPermission.DAMAGE_ENTITIES,
                "protection.denied-damage")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(@NotNull SignChangeEvent event) {
        if (!protection.check(event.getPlayer(), event.getBlock(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(@NotNull BlockIgniteEvent event) {
        Player player = event.getPlayer() != null ? event.getPlayer() : Culprits.playerBehind(event.getIgnitingEntity());
        if (player == null) {
            // Natural fire is handled by the environment listener.
            return;
        }
        Block block = event.getBlock();
        if (!protection.check(player, block, ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(@NotNull HangingPlaceEvent event) {
        Player player = event.getPlayer();
        if (player != null && !protection.check(player, event.getEntity().getLocation(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreakByEntity(@NotNull HangingBreakByEntityEvent event) {
        Player player = Culprits.playerBehind(event.getRemover());
        if (player != null && !protection.check(player, event.getEntity().getLocation(), ClaimPermission.BUILD, DENY_BREAK)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(@NotNull EntityPlaceEvent event) {
        Player player = event.getPlayer();
        if (player != null && !protection.check(player, event.getEntity().getLocation(), ClaimPermission.BUILD, DENY_BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTakeLecternBook(@NotNull PlayerTakeLecternBookEvent event) {
        if (!protection.check(event.getPlayer(), event.getLectern().getBlock(), ClaimPermission.CONTAINERS,
                "protection.denied-container")) {
            event.setCancelled(true);
        }
    }
}
