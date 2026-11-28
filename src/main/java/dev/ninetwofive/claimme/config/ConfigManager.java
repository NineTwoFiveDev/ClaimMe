package dev.ninetwofive.claimme.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Owns {@code config.yml} and {@code messages.yml}.
 *
 * <p>Both files are parsed into immutable objects ({@link PluginSettings} and {@link MessageService}) that
 * are published together through one atomic reference. Readers on any thread always see a matching pair,
 * and a failed reload leaves the previous configuration in place.</p>
 */
public final class ConfigManager {

    /** File name of the main configuration. */
    public static final String CONFIG_FILE = "config.yml";

    /** File name of the message catalogue. */
    public static final String MESSAGES_FILE = "messages.yml";

    private final Plugin plugin;
    private final AtomicReference<Snapshot> current = new AtomicReference<>();

    /**
     * Creates a manager. Call {@link #load()} before reading settings.
     *
     * @param plugin the owning plugin
     */
    public ConfigManager(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    /**
     * Loads, updates and parses both files, then publishes them.
     *
     * <p>This performs blocking file I/O: call it during {@code onEnable} or from an async task. It is safe
     * to call concurrently with readers.</p>
     *
     * @throws ConfigException if either file cannot be loaded; the previous configuration stays active
     */
    public void load() {
        YamlDocument config = YamlConfigFile.load(plugin, CONFIG_FILE);
        YamlDocument messages = YamlConfigFile.load(plugin, MESSAGES_FILE);
        PluginSettings settings = PluginSettings.from(config, plugin.getLogger());
        MessageService messageService = new MessageService(messages, plugin.getLogger());
        current.set(new Snapshot(settings, messageService));
    }

    /**
     * Returns the active settings.
     *
     * @return the settings snapshot
     * @throws IllegalStateException if {@link #load()} has never succeeded
     */
    public @NotNull PluginSettings settings() {
        return snapshot().settings();
    }

    /**
     * Returns the active message service.
     *
     * @return the message service
     * @throws IllegalStateException if {@link #load()} has never succeeded
     */
    public @NotNull MessageService messages() {
        return snapshot().messages();
    }

    private @NotNull Snapshot snapshot() {
        Snapshot snapshot = current.get();
        if (snapshot == null) {
            throw new IllegalStateException("Configuration has not been loaded yet");
        }
        return snapshot;
    }

    /** A matching pair of settings and messages, published atomically. */
    private record Snapshot(@NotNull PluginSettings settings, @NotNull MessageService messages) {
    }
}
