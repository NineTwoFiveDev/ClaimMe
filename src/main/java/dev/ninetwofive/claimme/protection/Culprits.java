package dev.ninetwofive.claimme.protection;

import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.projectiles.ProjectileSource;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the player responsible for an entity: the shooter of an arrow, trident, snowball or wind charge,
 * the igniter of primed TNT, or the thrower of a lingering potion.
 */
public final class Culprits {

    private Culprits() {
    }

    /**
     * Returns the player behind an entity.
     *
     * @param entity the damager, remover or exploding entity
     * @return the responsible player, or {@code null} if no player is responsible
     */
    public static @Nullable Player playerBehind(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        if (entity instanceof Player player) {
            return player;
        }
        if (entity instanceof Projectile projectile) {
            return asPlayer(projectile.getShooter());
        }
        if (entity instanceof TNTPrimed tnt) {
            return tnt.getSource() == entity ? null : playerBehind(tnt.getSource());
        }
        if (entity instanceof AreaEffectCloud cloud) {
            return asPlayer(cloud.getSource());
        }
        return null;
    }

    /**
     * Returns whether a mob is behind an entity: the entity is a mob itself, such as a creeper or wither, or
     * a projectile a mob fired, such as a ghast fireball or wither skull.
     *
     * @param entity the exploding or damaging entity
     * @return {@code true} if a mob is responsible
     */
    public static boolean isMobBehind(@Nullable Entity entity) {
        if (entity instanceof Mob) {
            return true;
        }
        return entity instanceof Projectile projectile && projectile.getShooter() instanceof Mob;
    }

    private static @Nullable Player asPlayer(@Nullable ProjectileSource source) {
        return source instanceof Player player ? player : null;
    }
}
