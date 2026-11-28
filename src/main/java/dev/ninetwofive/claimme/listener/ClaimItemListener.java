package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.claim.ClaimAnchors;
import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.gui.ChunkMapMenu;
import dev.ninetwofive.claimme.gui.ClaimSettingsMenu;
import dev.ninetwofive.claimme.gui.MenuContext;
import dev.ninetwofive.claimme.model.Claim;
import java.util.List;
import java.util.Objects;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * The zero-command entry points: the claim tool opens the chunk map, and the Claim Anchor claims the chunk
 * it is placed in and opens the claim's settings when right-clicked. New players get an anchor on first join.
 */
public final class ClaimItemListener implements Listener {

    private final MenuContext menus;
    private final ClaimService claims;
    private final ClaimAnchors anchors;
    private final ConfigManager config;

    /**
     * Creates the listener.
     *
     * @param menus   menu services
     * @param anchors the anchor helper
     */
    public ClaimItemListener(@NotNull MenuContext menus, @NotNull ClaimAnchors anchors) {
        this.menus = Objects.requireNonNull(menus, "menus");
        this.claims = menus.claims();
        this.config = menus.config();
        this.anchors = Objects.requireNonNull(anchors, "anchors");
    }

    // ------------------------------------------------------------------ claim tool and anchor clicks

    /**
     * Runs before protection, so using the tool or anchor never shows a "you cannot build here" message.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(@NotNull PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        PluginSettings settings = config.settings();
        if (block != null && settings.anchor().enabled() && block.getType() == settings.anchor().material()
                && anchors.isPlacedAnchor(block)) {
            event.setUseInteractedBlock(Result.DENY);
            event.setUseItemInHand(Result.DENY);
            Claim claim = claims.cache().getClaimAt(block);
            if (claim != null && claims.canManage(player, claim)) {
                new ClaimSettingsMenu(menus, player, claim).open();
            } else {
                new ChunkMapMenu(menus, player).open();
            }
            return;
        }
        ItemStack item = event.getItem();
        if (item != null && item.getType() == settings.claimTool().material() && !player.isSneaking()
                && player.hasPermission("claimme.use")) {
            event.setUseItemInHand(Result.DENY);
            event.setUseInteractedBlock(Result.DENY);
            new ChunkMapMenu(menus, player).open();
        }
    }

    // ------------------------------------------------------------------ placing and breaking anchors

    /**
     * Runs after protection, so an anchor can only be placed where the player could build anyway.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(@NotNull BlockPlaceEvent event) {
        PluginSettings.Anchor settings = config.settings().anchor();
        if (!settings.enabled() || !anchors.isAnchorItem(event.getItemInHand())) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission("claimme.use")) {
            event.setCancelled(true);
            return;
        }
        Block block = event.getBlockPlaced();
        ActionResult result = claims.claimChunk(player, block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
        if (!result.success() && !result.messageKey().equals("claim.already-yours")) {
            event.setCancelled(true);
            claims.report(player, result);
            return;
        }
        Claim claim = claims.cache().getClaimAt(block);
        if (claim == null || !claims.canManage(player, claim)) {
            event.setCancelled(true);
            return;
        }
        if (anchors.hasOtherAnchorInChunk(block, settings.material())) {
            event.setCancelled(true);
            config.messages().send(player, "anchor.one-per-chunk");
            return;
        }
        anchors.markPlaced(block);
        menus.borders().flash(player);
        claims.report(player, result.success() ? result : ActionResult.ok("anchor.placed", claim));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(@NotNull BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() != config.settings().anchor().material() || !anchors.isPlacedAnchor(block)) {
            return;
        }
        anchors.clear(block);
        event.setDropItems(false);
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    anchors.createItem(config.settings().anchor(), config.messages(), 1));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(@NotNull EntityExplodeEvent event) {
        removeAnchors(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(@NotNull BlockExplodeEvent event) {
        removeAnchors(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(@NotNull BlockPistonExtendEvent event) {
        if (containsAnchor(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(@NotNull BlockPistonRetractEvent event) {
        if (containsAnchor(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ first join

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(@NotNull PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PluginSettings.Anchor settings = config.settings().anchor();
        if (player.hasPlayedBefore() || !settings.enabled() || !settings.giveOnFirstJoin()) {
            return;
        }
        ItemStack anchor = anchors.createItem(settings, config.messages(), 1);
        player.getInventory().addItem(anchor).values()
                .forEach(overflow -> player.getWorld().dropItemNaturally(player.getLocation(), overflow));
        config.messages().send(player, "anchor.received");
    }

    // ------------------------------------------------------------------ helpers

    private void removeAnchors(@NotNull List<Block> blocks) {
        Material material = config.settings().anchor().material();
        blocks.removeIf(block -> block.getType() == material && anchors.isPlacedAnchor(block));
    }

    private boolean containsAnchor(@NotNull List<Block> blocks) {
        Material material = config.settings().anchor().material();
        for (Block block : blocks) {
            if (block.getType() == material && anchors.isPlacedAnchor(block)) {
                return true;
            }
        }
        return false;
    }
}
