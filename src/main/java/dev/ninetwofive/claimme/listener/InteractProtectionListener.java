package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.protection.Culprits;
import dev.ninetwofive.claimme.protection.InteractionClassifier;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Protects containers and switches: chests and every other inventory block, doors, trapdoors, gates,
 * buttons, levers, pressure plates and tripwire, beds, anvils, signs, flower pots, item frames, armour stands,
 * animals, villagers and storage vehicles. Also stops crop trampling and projectiles pressing buttons or
 * breaking pots.
 */
public final class InteractProtectionListener implements Listener {

    private final ProtectionService protection;

    /**
     * Creates the listener.
     *
     * @param protection the protection service
     */
    public InteractProtectionListener(@NotNull ProtectionService protection) {
        this.protection = Objects.requireNonNull(protection, "protection");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(@NotNull PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.useInteractedBlock() == Result.DENY && event.useItemInHand() == Result.DENY) {
            return;
        }
        BlockFace clickedFace = event.getBlockFace();
        if (protection.claimAt(block) == null
                && (clickedFace == null || protection.claimAt(block.getRelative(clickedFace)) == null)) {
            // Wilderness on both sides: the common case, decided with two map lookups.
            return;
        }
        Player player = event.getPlayer();
        switch (event.getAction()) {
            case PHYSICAL -> {
                ClaimPermission needed = InteractionClassifier.forPhysical(block);
                if (needed != null && !allowedQuietly(player, block, needed)) {
                    event.setCancelled(true);
                }
            }
            case RIGHT_CLICK_BLOCK -> onRightClickBlock(event, player, block);
            case LEFT_CLICK_BLOCK -> {
                // Punching out fire on a face, or punching a dragon egg, changes the claim.
                Block faced = event.getBlockFace() == null ? null : block.getRelative(event.getBlockFace());
                boolean extinguishing = faced != null && (faced.getType() == Material.FIRE || faced.getType() == Material.SOUL_FIRE);
                if ((extinguishing || block.getType() == Material.DRAGON_EGG)
                        && !protection.check(player, extinguishing ? faced : block, ClaimPermission.BUILD,
                        "protection.denied-break")) {
                    event.setCancelled(true);
                }
            }
            default -> {
                // Clicks on air never reach a block.
            }
        }
    }

    private void onRightClickBlock(@NotNull PlayerInteractEvent event, @NotNull Player player, @NotNull Block block) {
        ItemStack item = event.getItem();
        Material held = item == null ? Material.AIR : item.getType();
        // Sneaking with an item in hand uses the item instead of the block.
        boolean usesBlock = !(player.isSneaking() && held != Material.AIR);
        if (usesBlock && event.useInteractedBlock() != Result.DENY) {
            ClaimPermission needed = InteractionClassifier.forBlockUse(block);
            if (needed != null) {
                if (!protection.check(player, block, needed, denyKey(needed))) {
                    event.setUseInteractedBlock(Result.DENY);
                    event.setUseItemInHand(Result.DENY);
                }
                return;
            }
        }
        if (held != Material.AIR && event.useItemInHand() != Result.DENY && InteractionClassifier.isBuildItem(held)) {
            BlockFace face = event.getBlockFace();
            Block target = held.isBlock() || face == null ? block : block.getRelative(face);
            if (!protection.check(player, block, ClaimPermission.BUILD, "protection.denied-build")
                    || (target != block && !protection.check(player, target, ClaimPermission.BUILD, "protection.denied-build"))) {
                event.setUseItemInHand(Result.DENY);
                event.setUseInteractedBlock(Result.DENY);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(@NotNull PlayerInteractEntityEvent event) {
        if (!checkEntity(event.getPlayer(), event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractAtEntity(@NotNull PlayerInteractAtEntityEvent event) {
        if (!checkEntity(event.getPlayer(), event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(@NotNull PlayerArmorStandManipulateEvent event) {
        if (!protection.check(event.getPlayer(), event.getRightClicked().getLocation(), ClaimPermission.INTERACT,
                "protection.denied-interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUnleash(@NotNull PlayerUnleashEntityEvent event) {
        if (!protection.check(event.getPlayer(), event.getEntity().getLocation(), ClaimPermission.INTERACT,
                "protection.denied-interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHitBlock(@NotNull ProjectileHitEvent event) {
        Block block = event.getHitBlock();
        if (block == null) {
            return;
        }
        Player shooter = Culprits.playerBehind(event.getEntity());
        if (shooter == null) {
            return;
        }
        Material type = block.getType();
        ClaimPermission needed = switch (type) {
            case DECORATED_POT, CHORUS_FLOWER, POINTED_DRIPSTONE, TNT -> ClaimPermission.BUILD;
            default -> {
                ClaimPermission use = InteractionClassifier.forBlockUse(block);
                yield use == ClaimPermission.INTERACT ? use : null;
            }
        };
        if (needed != null && !protection.check(shooter, block, needed, denyKey(needed))) {
            event.setCancelled(true);
        }
    }

    private boolean checkEntity(@NotNull Player player, @NotNull Entity entity) {
        ClaimPermission needed = InteractionClassifier.forEntityUse(entity);
        return needed == null || protection.check(player, entity.getLocation(), needed, denyKey(needed));
    }

    private boolean allowedQuietly(@NotNull Player player, @NotNull Block block, @NotNull ClaimPermission needed) {
        var claim = protection.claimAt(block);
        return claim == null || claim.hasPermission(player.getUniqueId(), needed) || protection.canBypass(player);
    }

    private static @NotNull String denyKey(@Nullable ClaimPermission permission) {
        if (permission == null) {
            return "protection.denied-interact";
        }
        return switch (permission) {
            case BUILD -> "protection.denied-build";
            case CONTAINERS -> "protection.denied-container";
            case DAMAGE_ENTITIES -> "protection.denied-damage";
            case TRADE -> "protection.denied-trade";
            case INTERACT, MANAGE -> "protection.denied-interact";
        };
    }
}
