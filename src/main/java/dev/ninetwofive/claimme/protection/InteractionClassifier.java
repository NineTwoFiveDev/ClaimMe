package dev.ninetwofive.claimme.protection;

import dev.ninetwofive.claimme.model.ClaimPermission;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Golem;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.WaterMob;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Maps what a player clicks or hits to the {@link ClaimPermission} it needs.
 */
public final class InteractionClassifier {

    /** Blocks that open a menu holding items but do not implement {@link InventoryHolder} as a block state. */
    private static final byte UNKNOWN = 0;
    private static final byte NONE = 1;
    private static final ClaimPermission[] PERMISSIONS = ClaimPermission.values();
    /** Per-material cache of {@link #forBlockUse}: 0 unknown, 1 none, otherwise permission ordinal + 2. */
    private static final byte[] BLOCK_USE = new byte[Material.values().length];
    /** Per-material cache of {@link #isBuildItem}: 0 unknown, 1 no, 2 yes. */
    private static final byte[] BUILD_ITEM = new byte[Material.values().length];

    private static final Set<Material> EXTRA_CONTAINERS = EnumSet.of(Material.BEACON, Material.JUKEBOX,
            Material.LECTERN, Material.CHISELED_BOOKSHELF, Material.DECORATED_POT, Material.CRAFTER);

    /** Blocks whose right-click changes the world, which only builders may do. */
    private static final Set<Material> BUILD_ON_USE = EnumSet.of(Material.CAKE, Material.COMPOSTER,
            Material.RESPAWN_ANCHOR, Material.DRAGON_EGG, Material.REDSTONE_WIRE, Material.SWEET_BERRY_BUSH,
            Material.CAVE_VINES, Material.CAVE_VINES_PLANT, Material.BEEHIVE, Material.BEE_NEST,
            Material.PUMPKIN, Material.END_PORTAL_FRAME, Material.VAULT, Material.TRIAL_SPAWNER, Material.SPAWNER,
            Material.COMMAND_BLOCK, Material.STRUCTURE_BLOCK);

    /** Switch-like blocks: visitors may use them when the visitor-interact flag is on. */
    private static final Set<Material> SWITCHES = EnumSet.of(Material.LEVER, Material.REPEATER,
            Material.COMPARATOR, Material.DAYLIGHT_DETECTOR, Material.NOTE_BLOCK, Material.BELL,
            Material.TRIPWIRE, Material.TARGET);

    /** Held items that change the clicked block. */
    private static final Set<Material> BUILD_ITEMS = EnumSet.of(Material.BONE_MEAL, Material.HONEYCOMB,
            Material.SHEARS, Material.BRUSH, Material.ENDER_EYE, Material.INK_SAC, Material.GLOW_INK_SAC,
            Material.GLASS_BOTTLE, Material.ARMOR_STAND, Material.END_CRYSTAL, Material.WATER_BUCKET,
            Material.LAVA_BUCKET, Material.POWDER_SNOW_BUCKET, Material.BUCKET, Material.FLINT_AND_STEEL,
            Material.FIRE_CHARGE, Material.ITEM_FRAME, Material.GLOW_ITEM_FRAME, Material.PAINTING,
            Material.LEAD, Material.MINECART, Material.CHEST_MINECART, Material.HOPPER_MINECART,
            Material.TNT_MINECART, Material.FURNACE_MINECART);

    private InteractionClassifier() {
    }

    /**
     * Returns the permission needed to right-click a block, or {@code null} if anyone may.
     *
     * @param block the clicked block
     * @return the needed permission, or {@code null}
     */
    public static @Nullable ClaimPermission forBlockUse(@NotNull Block block) {
        Material type = block.getType();
        int index = type.ordinal();
        byte cached = BLOCK_USE[index];
        if (cached == UNKNOWN) {
            cached = encode(classifyBlockUse(block, type));
            // Benign race: every thread computes the same value for a material.
            BLOCK_USE[index] = cached;
        }
        return decode(cached);
    }

    /**
     * Classifies a block type. The answer depends only on the material (whether its block entity holds an
     * inventory is a property of the type), so {@link #forBlockUse} caches it per material.
     */
    private static @Nullable ClaimPermission classifyBlockUse(@NotNull Block block, @NotNull Material type) {
        if (type == Material.ENDER_CHEST) {
            // Personal storage: everyone may open their own.
            return null;
        }
        if (EXTRA_CONTAINERS.contains(type) || Tag.SHULKER_BOXES.isTagged(type)) {
            return ClaimPermission.CONTAINERS;
        }
        if (Tag.DOORS.isTagged(type) || Tag.TRAPDOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type)
                || Tag.BUTTONS.isTagged(type) || Tag.PRESSURE_PLATES.isTagged(type) || Tag.BEDS.isTagged(type)
                || Tag.ANVIL.isTagged(type) || SWITCHES.contains(type)) {
            return ClaimPermission.INTERACT;
        }
        if (BUILD_ON_USE.contains(type) || Tag.ALL_SIGNS.isTagged(type) || Tag.FLOWER_POTS.isTagged(type)
                || Tag.CANDLE_CAKES.isTagged(type) || Tag.CANDLES.isTagged(type) || Tag.CAULDRONS.isTagged(type)
                || Tag.CAMPFIRES.isTagged(type)) {
            return ClaimPermission.BUILD;
        }
        if (isTileContainer(block)) {
            return ClaimPermission.CONTAINERS;
        }
        return null;
    }

    /**
     * Returns the permission needed to step on a block (pressure plates, tripwire, farmland, turtle eggs).
     *
     * @param block the block stepped on
     * @return the needed permission, or {@code null}
     */
    public static @Nullable ClaimPermission forPhysical(@NotNull Block block) {
        Material type = block.getType();
        if (type == Material.FARMLAND || type == Material.TURTLE_EGG || type == Material.SNIFFER_EGG
                || type == Material.BIG_DRIPLEAF) {
            return ClaimPermission.BUILD;
        }
        if (Tag.PRESSURE_PLATES.isTagged(type) || type == Material.TRIPWIRE || type == Material.SCULK_SENSOR
                || type == Material.CALIBRATED_SCULK_SENSOR) {
            return ClaimPermission.INTERACT;
        }
        return null;
    }

    /**
     * Returns whether right-clicking a block with this item changes the block (tilling, stripping, bone meal,
     * spawn eggs, waxing and so on).
     *
     * @param item the held item type
     * @return {@code true} if the use needs {@link ClaimPermission#BUILD}
     */
    public static boolean isBuildItem(@NotNull Material item) {
        int index = item.ordinal();
        byte cached = BUILD_ITEM[index];
        if (cached == UNKNOWN) {
            cached = classifyBuildItem(item) ? (byte) 2 : (byte) 1;
            BUILD_ITEM[index] = cached;
        }
        return cached == 2;
    }

    private static boolean classifyBuildItem(@NotNull Material item) {
        return BUILD_ITEMS.contains(item) || Tag.ITEMS_HOES.isTagged(item) || Tag.ITEMS_SHOVELS.isTagged(item)
                || Tag.ITEMS_AXES.isTagged(item) || Tag.ITEMS_BOATS.isTagged(item) || Tag.ITEMS_CHEST_BOATS.isTagged(item)
                || item.name().endsWith("_SPAWN_EGG") || item.name().endsWith("_DYE");
    }

    /**
     * Returns the permission needed to right-click an entity, or {@code null} if anyone may.
     *
     * @param entity the clicked entity
     * @return the needed permission, or {@code null}
     */
    public static @Nullable ClaimPermission forEntityUse(@NotNull Entity entity) {
        if (entity instanceof Player || entity instanceof Enemy) {
            return null;
        }
        if (entity instanceof AbstractVillager) {
            return ClaimPermission.TRADE;
        }
        if (entity instanceof AbstractHorse) {
            // Mounting or opening a horse, donkey or llama: stealing someone's ride.
            return ClaimPermission.INTERACT;
        }
        if (entity instanceof Vehicle && entity instanceof InventoryHolder) {
            // Chest and hopper minecarts, chest boats.
            return ClaimPermission.CONTAINERS;
        }
        if (entity instanceof Hanging || entity instanceof ArmorStand || isProtectedCreature(entity)) {
            return ClaimPermission.INTERACT;
        }
        return null;
    }

    /**
     * Returns the permission needed to damage an entity, or {@code null} if anyone may. Players are handled
     * by the PvP flag instead.
     *
     * @param entity the victim
     * @return the needed permission, or {@code null}
     */
    public static @Nullable ClaimPermission forEntityDamage(@NotNull Entity entity) {
        if (entity instanceof Player || entity instanceof Enemy) {
            return null;
        }
        if (entity instanceof Hanging || entity instanceof ArmorStand || entity instanceof Vehicle
                || entity instanceof EnderCrystal) {
            return ClaimPermission.BUILD;
        }
        if (isProtectedCreature(entity)) {
            return ClaimPermission.DAMAGE_ENTITIES;
        }
        return null;
    }

    /**
     * Returns whether an entity is a creature worth protecting from visitors and explosions: animals, pets,
     * villagers, golems, allays and water mobs.
     *
     * @param entity the entity
     * @return {@code true} if protected
     */
    public static boolean isProtectedCreature(@NotNull Entity entity) {
        if (entity instanceof Enemy && !(entity instanceof Tameable tameable && tameable.isTamed())) {
            return false;
        }
        return entity instanceof Animals || entity instanceof AbstractVillager || entity instanceof Golem
                || entity instanceof Allay || entity instanceof WaterMob || entity instanceof Tameable;
    }

    private static byte encode(@Nullable ClaimPermission permission) {
        return permission == null ? NONE : (byte) (permission.ordinal() + 2);
    }

    private static @Nullable ClaimPermission decode(byte value) {
        return value == NONE ? null : PERMISSIONS[value - 2];
    }

    private static boolean isTileContainer(@NotNull Block block) {
        BlockState state = block.getState(false);
        return state instanceof InventoryHolder;
    }
}
