package dev.ninetwofive.claimme.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.dvs.versioning.BasicVersioning;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Loads a comment-preserving YAML file from the plugin folder with BoostedYAML.
 *
 * <p>The bundled copy inside the JAR is the source of defaults. When the bundled file has a higher
 * {@code config-version} than the one on disk, new keys and comments are merged in while the server
 * owner's values are kept, and the file is saved. Missing keys always fall back to the bundled value at
 * read time, so a partially deleted file never breaks the plugin.</p>
 */
public final class YamlConfigFile {

    /** The key in every ClaimMe YAML file that tracks its schema version for the auto-updater. */
    public static final String VERSION_KEY = "config-version";

    /**
     * Keys renamed between versions, per file: target version, then old route to new route. The updater
     * moves the server owner's value to the new key when it upgrades a file past that version, so a rename
     * never resets a setting.
     */
    static final Map<String, Map<String, Map<String, String>>> RELOCATIONS = Map.of(
            "config.yml", Map.of(
                    "4", Map.of("claims.chunks-per-hour-played", "claims.chunks-per-interval")));

    private YamlConfigFile() {
    }

    /**
     * Returns the updater settings for a file, with its key relocations.
     *
     * @param fileName the file name
     * @return the settings
     */
    static @NotNull UpdaterSettings updaterSettings(@NotNull String fileName) {
        return UpdaterSettings.builder()
                .setVersioning(new BasicVersioning(VERSION_KEY))
                .setKeepAll(true)
                .addRelocations(RELOCATIONS.getOrDefault(fileName, Map.of()), '.')
                .build();
    }

    /**
     * Loads (creating if absent) and updates a YAML file from the plugin's data folder.
     *
     * <p>This performs blocking file I/O. Call it on enable or from an async task.</p>
     *
     * @param plugin   the owning plugin, whose JAR contains the default file
     * @param fileName the resource and file name, for example {@code config.yml}
     * @return the loaded document
     * @throws ConfigException if the bundled resource is missing or the file cannot be read or written
     */
    public static @NotNull YamlDocument load(@NotNull Plugin plugin, @NotNull String fileName) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(fileName, "fileName");
        File file = new File(plugin.getDataFolder(), fileName);
        try (InputStream defaults = plugin.getResource(fileName)) {
            if (defaults == null) {
                throw new IOException("Bundled resource " + fileName + " is missing from the plugin JAR");
            }
            return YamlDocument.create(
                    file,
                    defaults,
                    GeneralSettings.builder().setUseDefaults(true).build(),
                    LoaderSettings.builder().setAutoUpdate(true).build(),
                    DumperSettings.DEFAULT,
                    updaterSettings(fileName));
        } catch (IOException | RuntimeException e) {
            throw new ConfigException("Could not load " + fileName + ": " + e.getMessage(), e);
        }
    }
}
