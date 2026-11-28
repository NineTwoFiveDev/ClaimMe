package dev.ninetwofive.claimme.migration;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads GriefPrevention's flat-file claim data ({@code plugins/GriefPreventionData/ClaimData/<id>.yml}).
 *
 * <p>Only top-level claims are read: subdivisions sit inside their parent, which is imported whole. Trust
 * entries that are not player UUIDs, such as {@code public} or {@code [permission]} entries, are skipped.
 * Pure file I/O with no Bukkit server access, so it runs on an async thread.</p>
 */
public final class GriefPreventionReader {

    /** Folder holding the claim files, relative to the server's plugins folder. */
    public static final String CLAIM_DATA = "GriefPreventionData/ClaimData";

    private static final String LESSER = "Lesser Boundary Corner";
    private static final String GREATER = "Greater Boundary Corner";
    private static final String OWNER = "Owner";
    private static final String PARENT = "Parent Claim ID";
    private static final List<String> TRUST_LISTS = List.of("Builders", "Containers", "Accessors", "Managers");

    private final Logger logger;

    /**
     * Creates a reader.
     *
     * @param logger logger for files that cannot be read
     */
    public GriefPreventionReader(@NotNull Logger logger) {
        this.logger = logger;
    }

    /**
     * Result of reading a folder.
     *
     * @param claims      top-level claims read
     * @param unreadable  files that could not be parsed
     * @param subclaims   subdivisions skipped
     */
    public record ReadResult(@NotNull List<GriefPreventionClaim> claims, int unreadable, int subclaims) {
    }

    /**
     * Reads every claim file in a folder.
     *
     * @param folder the ClaimData folder
     * @return what was read
     * @throws IOException if the folder cannot be listed
     */
    public @NotNull ReadResult readFolder(@NotNull Path folder) throws IOException {
        List<GriefPreventionClaim> claims = new ArrayList<>();
        int unreadable = 0;
        int subclaims = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.yml")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (name.startsWith("_")) {
                    continue;
                }
                long id;
                try {
                    id = Long.parseLong(name.substring(0, name.length() - ".yml".length()));
                } catch (NumberFormatException e) {
                    continue;
                }
                YamlConfiguration yaml = new YamlConfiguration();
                try {
                    yaml.loadFromString(Files.readString(file));
                } catch (IOException | InvalidConfigurationException e) {
                    logger.warning("Skipping GriefPrevention claim file " + name + ": " + e.getMessage());
                    unreadable++;
                    continue;
                }
                if (isSubclaim(yaml)) {
                    subclaims++;
                    continue;
                }
                Optional<GriefPreventionClaim> claim = parse(id, yaml);
                if (claim.isPresent()) {
                    claims.add(claim.get());
                } else {
                    logger.warning("Skipping GriefPrevention claim file " + name + ": missing or invalid corners.");
                    unreadable++;
                }
            }
        }
        return new ReadResult(claims, unreadable, subclaims);
    }

    /**
     * Returns whether a claim file describes a subdivision.
     *
     * @param yaml the file
     * @return {@code true} if it has a parent claim
     */
    public static boolean isSubclaim(@NotNull YamlConfiguration yaml) {
        return yaml.getLong(PARENT, -1L) >= 0L;
    }

    /**
     * Parses one claim file.
     *
     * @param id   the claim id, from the file name
     * @param yaml the file contents
     * @return the claim, or empty if its corners are missing or malformed
     */
    public static @NotNull Optional<GriefPreventionClaim> parse(long id, @NotNull YamlConfiguration yaml) {
        Corner lesser = Corner.parse(yaml.getString(LESSER));
        Corner greater = Corner.parse(yaml.getString(GREATER));
        if (lesser == null || greater == null || !lesser.world.equals(greater.world)) {
            return Optional.empty();
        }
        UUID owner = uuid(yaml.getString(OWNER));
        Set<UUID> trusted = new HashSet<>();
        for (String list : TRUST_LISTS) {
            for (String entry : yaml.getStringList(list)) {
                UUID player = uuid(entry);
                if (player != null && !player.equals(owner)) {
                    trusted.add(player);
                }
            }
        }
        return Optional.of(new GriefPreventionClaim(id, lesser.world, lesser.x, lesser.z, greater.x, greater.z,
                owner, trusted));
    }

    private static @Nullable UUID uuid(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A corner written as {@code world;x;y;z}. */
    private record Corner(@NotNull String world, int x, int z) {
        static @Nullable Corner parse(@Nullable String raw) {
            if (raw == null) {
                return null;
            }
            String[] parts = raw.split(";");
            if (parts.length != 4 || parts[0].isBlank()) {
                return null;
            }
            try {
                return new Corner(parts[0], (int) Math.floor(Double.parseDouble(parts[1])),
                        (int) Math.floor(Double.parseDouble(parts[3])));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
