package dev.ninetwofive.claimme;

import dev.ninetwofive.claimme.command.ClaimAdminCommand;
import dev.ninetwofive.claimme.config.ConfigException;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.util.Objects;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * ClaimMe entry point. Wires services together; contains no gameplay logic itself.
 */
public final class ClaimMePlugin extends JavaPlugin {

    private @Nullable TaskScheduler scheduler;
    private @Nullable ConfigManager configManager;

    @Override
    public void onEnable() {
        long start = System.nanoTime();
        TaskScheduler taskScheduler = TaskScheduler.create(this);
        this.scheduler = taskScheduler;

        ConfigManager config = new ConfigManager(this);
        try {
            config.load();
        } catch (ConfigException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("ClaimMe cannot start without a valid configuration and is disabling itself.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.configManager = config;

        registerCommands(taskScheduler, config);

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        getLogger().info("Enabled on " + taskScheduler.platform().displayName() + " in " + elapsedMs + " ms.");
    }

    @Override
    public void onDisable() {
        TaskScheduler taskScheduler = this.scheduler;
        if (taskScheduler != null) {
            taskScheduler.shutdown();
        }
        this.scheduler = null;
        this.configManager = null;
    }

    /**
     * Returns the platform scheduler.
     *
     * @return the scheduler
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull TaskScheduler scheduler() {
        return requireEnabled(scheduler, "scheduler");
    }

    /**
     * Returns the configuration manager.
     *
     * @return the configuration manager
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ConfigManager configManager() {
        return requireEnabled(configManager, "configManager");
    }

    private void registerCommands(@NotNull TaskScheduler taskScheduler, @NotNull ConfigManager config) {
        PluginCommand admin = Objects.requireNonNull(getCommand("claimadmin"),
                "claimadmin is missing from plugin.yml");
        ClaimAdminCommand executor = new ClaimAdminCommand(this, taskScheduler, config);
        admin.setExecutor(executor);
        admin.setTabCompleter(executor);
    }

    private static <T> @NotNull T requireEnabled(@Nullable T value, @NotNull String name) {
        if (value == null) {
            throw new IllegalStateException("ClaimMe is not enabled; " + name + " is unavailable");
        }
        return value;
    }
}
