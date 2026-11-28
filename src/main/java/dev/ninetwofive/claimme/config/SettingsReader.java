package dev.ninetwofive.claimme.config;

import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.logging.Logger;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * Typed, validating reads from a BoostedYAML section. Invalid values never throw: they are replaced with
 * the default or clamped into range, and a warning naming the key is logged so server owners can fix it.
 */
final class SettingsReader {

    private final Section root;
    private final Logger logger;
    private final String fileName;

    SettingsReader(@NotNull Section root, @NotNull Logger logger, @NotNull String fileName) {
        this.root = Objects.requireNonNull(root, "root");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.fileName = Objects.requireNonNull(fileName, "fileName");
    }

    boolean bool(@NotNull String route, boolean def) {
        return root.getBoolean(route, def);
    }

    @NotNull String string(@NotNull String route, @NotNull String def) {
        String value = root.getString(route, def);
        return value == null ? def : value;
    }

    int intAtLeast(@NotNull String route, int def, int min) {
        int value = root.getInt(route, def);
        if (value < min) {
            warn(route, value + " is below the minimum of " + min + ", using " + min);
            return min;
        }
        return value;
    }

    int intBetween(@NotNull String route, int def, int min, int max) {
        int value = root.getInt(route, def);
        if (value < min || value > max) {
            int clamped = Math.clamp(value, min, max);
            warn(route, value + " is outside " + min + "-" + max + ", using " + clamped);
            return clamped;
        }
        return value;
    }

    long longAtLeast(@NotNull String route, long def, long min) {
        long value = root.getLong(route, def);
        if (value < min) {
            warn(route, value + " is below the minimum of " + min + ", using " + min);
            return min;
        }
        return value;
    }

    double doubleAtLeast(@NotNull String route, double def, double min) {
        double value = root.getDouble(route, def);
        if (Double.isNaN(value) || value < min) {
            warn(route, value + " is below the minimum of " + min + ", using " + min);
            return min;
        }
        return value;
    }

    double doubleBetween(@NotNull String route, double def, double min, double max) {
        double value = root.getDouble(route, def);
        if (Double.isNaN(value) || value < min || value > max) {
            double clamped = Double.isNaN(value) ? def : Math.clamp(value, min, max);
            warn(route, value + " is outside " + min + "-" + max + ", using " + clamped);
            return clamped;
        }
        return value;
    }

    @NotNull List<String> stringList(@NotNull String route, @NotNull List<String> def) {
        List<String> value = root.getStringList(route, def);
        return value == null ? List.copyOf(def) : List.copyOf(value);
    }

    /**
     * Reads every direct child of a section as a string, preserving file order.
     */
    @NotNull Map<String, String> stringMap(@NotNull String route) {
        Optional<Section> section = root.getOptionalSection(route);
        if (section.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : section.get().getRoutesAsStrings(false)) {
            Object raw = section.get().get(key);
            if (raw != null && !(raw instanceof Section)) {
                result.put(key, String.valueOf(raw));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Reads every direct child of a section as a boolean, preserving file order.
     */
    @NotNull Map<String, Boolean> booleanMap(@NotNull String route) {
        Optional<Section> section = root.getOptionalSection(route);
        if (section.isEmpty()) {
            return Map.of();
        }
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (String key : section.get().getRoutesAsStrings(false)) {
            if (section.get().isBoolean(key)) {
                result.put(key, section.get().getBoolean(key));
            } else {
                warn(route + "." + key, "is not true or false, ignoring it");
            }
        }
        return Collections.unmodifiableMap(result);
    }

    @NotNull Material material(@NotNull String route, @NotNull Material def) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        Material material = Material.matchMaterial(raw.trim());
        if (material == null || !material.isItem() || material.isAir()) {
            warn(route, "'" + raw + "' is not a valid item material, using " + def.name());
            return def;
        }
        return material;
    }

    @NotNull TextColor color(@NotNull String route, @NotNull TextColor def) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        TextColor color = TextColor.fromHexString(raw.trim());
        if (color == null) {
            warn(route, "'" + raw + "' is not a #RRGGBB colour, using " + def.asHexString());
            return def;
        }
        return color;
    }

    @NotNull Locale locale(@NotNull String route, @NotNull Locale def) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        Locale locale = Locale.forLanguageTag(raw.trim());
        if (locale.getLanguage().isEmpty()) {
            warn(route, "'" + raw + "' is not a language tag such as en-US, using " + def.toLanguageTag());
            return def;
        }
        return locale;
    }

    /**
     * Reads an enum by its config spelling (case-insensitive, dashes or underscores).
     */
    <E extends Enum<E>> @NotNull E enumValue(@NotNull String route, @NotNull E def,
                                             @NotNull Function<String, E> parser) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        try {
            return parser.apply(raw.trim().replace('-', '_').toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            List<String> allowed = new ArrayList<>();
            for (E constant : def.getDeclaringClass().getEnumConstants()) {
                allowed.add(constant.name().toLowerCase(Locale.ROOT));
            }
            warn(route, "'" + raw + "' is not one of " + allowed + ", using " + def.name().toLowerCase(Locale.ROOT));
            return def;
        }
    }

    private void warn(@NotNull String route, @NotNull String problem) {
        logger.warning(() -> fileName + " -> " + route + ": " + problem);
    }
}
