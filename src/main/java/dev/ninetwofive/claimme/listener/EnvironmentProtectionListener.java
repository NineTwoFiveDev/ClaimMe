package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.protection.Culprits;
import dev.ninetwofive.claimme.protection.ProtectionRules;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Fox;
import org.bukkit.entity.Player;
import org.bukkit.entity.Rabbit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Protects claims from things that are not a player's direct action: pistons and liquids crossing the
 * border, TNT, creeper, wither, bed and respawn-anchor explosions, wind charges, fire, mob griefing, natural
 * mob spawning, trees growing in, and dispensers firing across the border.
 *
 * <p>Most of these events fire constantly (liquid flow especially), so every handler returns after a couple
 * of map lookups when nothing crosses a chunk border or no claim is involved.</p>
 */
public final class EnvironmentProtectionListener implements Listener {

    /** Spawn reasons governed by the mob-spawning flag. Spawners, eggs and commands are never blocked. */
    private static final Set<SpawnReason> NATURAL_SPAWNS = EnumSet.of(SpawnReason.NATURAL, SpawnReason.JOCKEY,
            SpawnReason.MOUNT, SpawnReason.PATROL, SpawnReason.REINFORCEMENTS);

    private final ProtectionService protection;

    /**
     * Creates the listener.
     *
     * @param protection the protection service
     */
    public EnvironmentProtectionListener(@NotNull ProtectionService protection) {
        this.protection = Objects.requireNonNull(protection, "protection");
    }

    // ------------------------------------------------------------------ pistons

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(@NotNull BlockPistonExtendEvent event) {
        if (!pistonMayMove(event.getBlock(), event.getBlocks(), true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(@NotNull BlockPistonRetractEvent event) {
        if (!pistonMayMove(event.getBlock(), event.getBlocks(), false)) {
            event.setCancelled(true);
        }
    }

    /**
     * Checks every block a piston moves, at both its old and new position, against the piston's own claim.
     */
    private boolean pistonMayMove(@NotNull Block piston, @NotNull List<Block> moved, boolean extending) {
        BlockFace facing = facing(piston.getBlockData());
        if (facing == null) {
            return true;
        }
        Claim pistonClaim = protection.claimAt(piston);
        if (extending && !crossing(pistonClaim, piston.getRelative(facing), ClaimFlag.PISTON_PUSH_IN)) {
            return false;
        }
        BlockFace travel = extending ? facing : facing.getOppositeFace();
        for (Block block : moved) {
            if (!crossing(pistonClaim, block, ClaimFlag.PISTON_PUSH_IN)
                    || !crossing(pistonClaim, block.getRelative(travel), ClaimFlag.PISTON_PUSH_IN)) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ liquids and dispensers

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(@NotNull BlockFromToEvent event) {
        Block from = event.getBlock();
        Block to = event.getToBlock();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) {
            // Claims are whole chunks, so flow inside one chunk never crosses a border.
            return;
        }
        if (!crossing(protection.claimAt(from), to, ClaimFlag.LIQUID_FLOW_IN)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(@NotNull BlockDispenseEvent event) {
        Block dispenser = event.getBlock();
        BlockFace facing = facing(dispenser.getBlockData());
        if (facing == null) {
            return;
        }
        Block target = dispenser.getRelative(facing);
        if (!crossing(protection.claimAt(dispenser), target, null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStructureGrow(@NotNull StructureGrowEvent event) {
        Claim origin = protection.claimAt(event.getLocation());
        Player player = event.getPlayer();
        event.getBlocks().removeIf(state -> !crossing(origin, state.getBlock(), null)
                || (player != null && !allowedQuietly(player, state.getBlock(), ClaimPermission.BUILD)));
    }

    // ------------------------------------------------------------------ explosions

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(@NotNull EntityExplodeEvent event) {
        Entity source = event.getEntity();
        if (source instanceof AbstractWindCharge) {
            Player shooter = Culprits.playerBehind(source);
            if (shooter != null) {
                // Wind charges toggle doors, buttons and levers: treat them as the shooter using them.
                event.blockList().removeIf(block -> !allowedQuietly(shooter, block, ClaimPermission.INTERACT));
                return;
            }
        }
        filterExplosion(event.blockList(), Culprits.isMobBehind(source));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(@NotNull BlockExplodeEvent event) {
        filterExplosion(event.blockList(), false);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(@NotNull HangingBreakEvent event) {
        if (event.getCause() != HangingBreakEvent.RemoveCause.EXPLOSION) {
            return;
        }
        Claim claim = protection.claimAt(event.getEntity().getLocation());
        boolean mob = event instanceof HangingBreakByEntityEvent byEntity && Culprits.isMobBehind(byEntity.getRemover());
        boolean allowed = mob ? ProtectionRules.isMobExplosionAllowed(claim, forceExplosions())
                : ProtectionRules.isExplosionAllowed(claim, forceExplosions());
        if (!allowed) {
            event.setCancelled(true);
        }
    }

    private void filterExplosion(@NotNull List<Block> blocks, boolean mob) {
        if (blocks.isEmpty()) {
            return;
        }
        boolean force = forceExplosions();
        blocks.removeIf(block -> {
            Claim claim = protection.claimAt(block);
            return mob ? !ProtectionRules.isMobExplosionAllowed(claim, force)
                    : !ProtectionRules.isExplosionAllowed(claim, force);
        });
    }

    private boolean forceExplosions() {
        return protection.settings().protection().forceExplosionProtection();
    }

    // ------------------------------------------------------------------ fire

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(@NotNull BlockSpreadEvent event) {
        Material source = event.getSource().getType();
        if ((source == Material.FIRE || source == Material.SOUL_FIRE)
                && !ProtectionRules.isNaturalEventAllowed(protection.claimAt(event.getBlock()), ClaimFlag.FIRE_SPREAD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(@NotNull BlockBurnEvent event) {
        if (!ProtectionRules.isNaturalEventAllowed(protection.claimAt(event.getBlock()), ClaimFlag.FIRE_SPREAD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onNaturalIgnite(@NotNull BlockIgniteEvent event) {
        if (event.getPlayer() != null || Culprits.playerBehind(event.getIgnitingEntity()) != null) {
            // Player-lit fire is a build action, handled by the block listener.
            return;
        }
        BlockIgniteEvent.IgniteCause cause = event.getCause();
        if ((cause == BlockIgniteEvent.IgniteCause.SPREAD || cause == BlockIgniteEvent.IgniteCause.LAVA
                || cause == BlockIgniteEvent.IgniteCause.LIGHTNING || cause == BlockIgniteEvent.IgniteCause.FIREBALL)
                && !ProtectionRules.isNaturalEventAllowed(protection.claimAt(event.getBlock()), ClaimFlag.FIRE_SPREAD)) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ mobs

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(@NotNull EntityChangeBlockEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof FallingBlock || entity instanceof Player) {
            // Sand and gravel falling are physics; players are handled by the block listener.
            return;
        }
        Player culprit = Culprits.playerBehind(entity);
        if (culprit != null) {
            if (!allowedQuietly(culprit, event.getBlock(), ClaimPermission.BUILD)) {
                event.setCancelled(true);
            }
            return;
        }
        if (isGriefingMob(entity)
                && !ProtectionRules.isNaturalEventAllowed(protection.claimAt(event.getBlock()), ClaimFlag.MOB_GRIEFING)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityTrample(@NotNull EntityInteractEvent event) {
        Block block = event.getBlock();
        if ((block.getType() == Material.FARMLAND || block.getType() == Material.TURTLE_EGG)
                && !ProtectionRules.isNaturalEventAllowed(protection.claimAt(block), ClaimFlag.MOB_GRIEFING)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityFormBlock(@NotNull EntityBlockFormEvent event) {
        // Frost Walker boots freezing water in someone else's claim.
        if (event.getEntity() instanceof Player player && !allowedQuietly(player, event.getBlock(), ClaimPermission.BUILD)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(@NotNull CreatureSpawnEvent event) {
        if (NATURAL_SPAWNS.contains(event.getSpawnReason())
                && !ProtectionRules.isNaturalEventAllowed(protection.claimAt(event.getLocation()), ClaimFlag.MOB_SPAWNING)) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ helpers

    private boolean crossing(@Nullable Claim source, @NotNull Block target, @Nullable ClaimFlag flag) {
        return ProtectionRules.isCrossingAllowed(source, protection.claimAt(target), flag);
    }

    private boolean allowedQuietly(@NotNull Player player, @NotNull Block block, @NotNull ClaimPermission permission) {
        return ProtectionRules.isAllowed(protection.claimAt(block), player.getUniqueId(), permission)
                || protection.canBypass(player);
    }

    private static boolean isGriefingMob(@NotNull Entity entity) {
        // Hostile mobs (endermen, ravagers, withers, silverfish, zombies breaking doors) plus crop thieves.
        // Villagers farming and sheep eating grass are left alone.
        return entity instanceof Enemy || entity instanceof Rabbit || entity instanceof Fox;
    }

    private static @Nullable BlockFace facing(@NotNull BlockData data) {
        return data instanceof Directional directional ? directional.getFacing() : null;
    }
}
