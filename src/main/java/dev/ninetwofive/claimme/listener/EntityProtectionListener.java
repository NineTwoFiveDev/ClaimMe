package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimPermission;
import dev.ninetwofive.claimme.protection.Culprits;
import dev.ninetwofive.claimme.protection.InteractionClassifier;
import dev.ninetwofive.claimme.protection.ProtectionRules;
import dev.ninetwofive.claimme.protection.ProtectionService;
import java.util.Collection;
import java.util.Objects;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Protects entities in claims: PvP follows the claim's flag at both players' positions; animals, pets,
 * villagers and golems are safe from visitors; armour stands, item frames, paintings, boats and minecarts
 * count as building; explosions cannot hurt protected entities unless the claim allows explosions.
 * Arrows, tridents, splash and lingering potions, fire aspect and fishing rods are traced to the player
 * who used them.
 */
public final class EntityProtectionListener implements Listener {

    private static final String DENY_PVP = "protection.denied-pvp";
    private static final String DENY_DAMAGE = "protection.denied-damage";

    private final ProtectionService protection;

    /**
     * Creates the listener.
     *
     * @param protection the protection service
     */
    public EntityProtectionListener(@NotNull ProtectionService protection) {
        this.protection = Objects.requireNonNull(protection, "protection");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(@NotNull EntityDamageEvent event) {
        Entity victim = event.getEntity();
        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Player attacker = Culprits.playerBehind(byEntity.getDamager());
            if (attacker != null) {
                if (!mayHarm(attacker, victim, true)) {
                    event.setCancelled(true);
                }
                return;
            }
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if ((cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION)
                && !(victim instanceof Player)
                && InteractionClassifier.forEntityDamage(victim) != null
                && !ProtectionRules.isExplosionAllowed(protection.claimAt(victim.getLocation()),
                protection.settings().protection().forceExplosionProtection())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(@NotNull EntityCombustByEntityEvent event) {
        Player attacker = Culprits.playerBehind(event.getCombuster());
        if (attacker != null && !mayHarm(attacker, event.getEntity(), true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(@NotNull PotionSplashEvent event) {
        Player thrower = Culprits.playerBehind(event.getEntity());
        if (thrower == null || !isHarmful(event.getPotion().getEffects())) {
            return;
        }
        for (LivingEntity affected : event.getAffectedEntities()) {
            if (!mayHarm(thrower, affected, false)) {
                event.setIntensity(affected, 0.0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLingering(@NotNull AreaEffectCloudApplyEvent event) {
        Player thrower = Culprits.playerBehind(event.getEntity());
        if (thrower == null) {
            return;
        }
        var cloud = event.getEntity();
        boolean harmful = isHarmful(cloud.getCustomEffects())
                || (cloud.getBasePotionType() != null && isHarmful(cloud.getBasePotionType().getPotionEffects()));
        if (harmful) {
            event.getAffectedEntities().removeIf(affected -> !mayHarm(thrower, affected, false));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(@NotNull PlayerFishEvent event) {
        Entity caught = event.getCaught();
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && caught != null
                && !mayHarm(event.getPlayer(), caught, true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(@NotNull VehicleDamageEvent event) {
        Player attacker = Culprits.playerBehind(event.getAttacker());
        if (attacker != null && !protection.check(attacker, event.getVehicle().getLocation(), ClaimPermission.BUILD,
                "protection.denied-break")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDestroy(@NotNull VehicleDestroyEvent event) {
        Player attacker = Culprits.playerBehind(event.getAttacker());
        if (attacker != null && !protection.check(attacker, event.getVehicle().getLocation(), ClaimPermission.BUILD,
                "protection.denied-break")) {
            event.setCancelled(true);
        }
    }

    /**
     * Decides whether a player may harm an entity.
     *
     * @param attacker the player responsible
     * @param victim   the entity
     * @param notify   whether to send a denial message
     * @return {@code true} if allowed
     */
    private boolean mayHarm(@NotNull Player attacker, @NotNull Entity victim, boolean notify) {
        if (victim instanceof Player target) {
            if (target.equals(attacker)) {
                return true;
            }
            Claim victimClaim = protection.claimAt(target.getLocation());
            Claim attackerClaim = protection.claimAt(attacker.getLocation());
            if (ProtectionRules.isPvpAllowed(attackerClaim, victimClaim) || protection.canBypass(attacker)) {
                return true;
            }
            if (notify) {
                Claim blocking = victimClaim != null && !victimClaim.flag(dev.ninetwofive.claimme.model.ClaimFlag.PVP)
                        ? victimClaim : attackerClaim;
                if (blocking != null) {
                    protection.deny(attacker, blocking, DENY_PVP);
                }
            }
            return false;
        }
        ClaimPermission needed = InteractionClassifier.forEntityDamage(victim);
        if (needed == null || isOwnPet(attacker, victim)) {
            return true;
        }
        Claim claim = protection.claimAt(victim.getLocation());
        if (claim == null || claim.hasPermission(attacker.getUniqueId(), needed) || protection.canBypass(attacker)) {
            return true;
        }
        if (notify) {
            protection.deny(attacker, claim, needed == ClaimPermission.BUILD ? "protection.denied-break" : DENY_DAMAGE);
        }
        return false;
    }

    private static boolean isOwnPet(@NotNull Player player, @NotNull Entity entity) {
        if (entity instanceof Tameable tameable && tameable.isTamed()) {
            AnimalTamer owner = tameable.getOwner();
            return owner != null && owner.getUniqueId().equals(player.getUniqueId());
        }
        return false;
    }

    private static boolean isHarmful(@Nullable Collection<PotionEffect> effects) {
        if (effects == null) {
            return false;
        }
        for (PotionEffect effect : effects) {
            if (effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                return true;
            }
        }
        return false;
    }
}
