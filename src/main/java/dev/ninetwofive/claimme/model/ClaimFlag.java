package dev.ninetwofive.claimme.model;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * A per-claim toggle that the owner flips in the claim settings menu.
 *
 * <p>Each flag has a stable {@link #key()} used in {@code config.yml} and storage. Flags are stored on a
 * claim as a bit mask indexed by {@link #bit()}, so the declaration order of existing constants must never
 * change: add new flags at the end.</p>
 */
public enum ClaimFlag {

    /** Players may damage each other inside the claim. */
    PVP("pvp", false, Material.IRON_SWORD),

    /** Hostile and passive mobs may spawn naturally. */
    MOB_SPAWNING("mob-spawning", true, Material.ZOMBIE_HEAD),

    /** Mobs may change blocks: endermen, ravagers, and creeper or wither blasts (which also need {@link #EXPLOSIONS}). */
    MOB_GRIEFING("mob-griefing", false, Material.ENDER_PEARL),

    /** TNT, creepers, withers and other explosions may destroy blocks. */
    EXPLOSIONS("explosions", false, Material.TNT),

    /** Fire may spread and burn blocks. */
    FIRE_SPREAD("fire-spread", false, Material.FLINT_AND_STEEL),

    /** Water and lava may flow into the claim from outside it. */
    LIQUID_FLOW_IN("liquid-flow-in", false, Material.WATER_BUCKET),

    /** Pistons outside the claim may push or pull blocks across its border. */
    PISTON_PUSH_IN("piston-push-in", false, Material.PISTON),

    /** Visitors may open chests, barrels, furnaces and other containers. */
    VISITOR_CONTAINERS("visitor-containers", false, Material.CHEST),

    /** Visitors may use doors, buttons, levers, pressure plates, item frames and armour stands. */
    VISITOR_INTERACT("visitor-interact", false, Material.OAK_DOOR),

    /** Visitors may hurt tamed animals, villagers and other non-hostile mobs. */
    VISITOR_PET_DAMAGE("visitor-pet-damage", false, Material.BONE),

    /** Visitors may trade with villagers. */
    VILLAGER_TRADING("villager-trading", true, Material.EMERALD);

    private static final ClaimFlag[] VALUES = values();

    static {
        if (VALUES.length > Integer.SIZE) {
            throw new ExceptionInInitializerError("ClaimFlag bit mask holds at most 32 flags");
        }
    }

    private final String key;
    private final boolean fallbackDefault;
    private final Material icon;

    ClaimFlag(@NotNull String key, boolean fallbackDefault, @NotNull Material icon) {
        this.key = key;
        this.fallbackDefault = fallbackDefault;
        this.icon = icon;
    }

    /**
     * Returns the stable key used in configuration and storage, for example {@code mob-spawning}.
     *
     * @return the key
     */
    public @NotNull String key() {
        return key;
    }

    /**
     * Returns the value used when {@code config.yml} does not set a default for this flag.
     *
     * @return the built-in default
     */
    public boolean fallbackDefault() {
        return fallbackDefault;
    }

    /**
     * Returns the item shown for this flag in the settings menu.
     *
     * @return the icon material
     */
    public @NotNull Material icon() {
        return icon;
    }

    /**
     * Returns this flag's bit in a flag mask.
     *
     * @return a mask with only this flag's bit set
     */
    public int bit() {
        return 1 << ordinal();
    }

    /**
     * Returns whether this flag is set in a mask.
     *
     * @param mask a flag mask
     * @return {@code true} if the flag is on
     */
    public boolean isSetIn(int mask) {
        return (mask & bit()) != 0;
    }

    /**
     * Returns the message key for this flag's display name, for example {@code flags.names.pvp}.
     *
     * @return the message key
     */
    public @NotNull String messageKey() {
        return "flags.names." + key;
    }

    /**
     * Parses a flag from its key, accepting either {@code mob-spawning} or {@code MOB_SPAWNING}.
     *
     * @param key the key
     * @return the flag, or empty if unknown
     */
    public static @NotNull Optional<ClaimFlag> fromKey(@NotNull String key) {
        String normalised = key.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (ClaimFlag flag : VALUES) {
            if (flag.key.equals(normalised)) {
                return Optional.of(flag);
            }
        }
        return Optional.empty();
    }

    /**
     * Builds the default flag mask for new claims from {@code protection.default-flags} in config.yml.
     * Flags missing from the map use {@link #fallbackDefault()}; unknown keys are logged and ignored.
     *
     * @param configured flag key to value, as read from config
     * @param logger     logger for unknown keys
     * @return the default mask
     */
    public static int defaultMask(@NotNull Map<String, Boolean> configured, @NotNull Logger logger) {
        int mask = 0;
        for (ClaimFlag flag : VALUES) {
            if (flag.fallbackDefault) {
                mask |= flag.bit();
            }
        }
        for (Map.Entry<String, Boolean> entry : configured.entrySet()) {
            Optional<ClaimFlag> flag = fromKey(entry.getKey());
            if (flag.isEmpty()) {
                logger.warning("config.yml -> protection.default-flags." + entry.getKey() + ": unknown flag, ignoring it");
                continue;
            }
            mask = Boolean.TRUE.equals(entry.getValue()) ? mask | flag.get().bit() : mask & ~flag.get().bit();
        }
        return mask;
    }
}
