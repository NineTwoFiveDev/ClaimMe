package dev.ninetwofive.claimme;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.claim.ClaimAnchors;
import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.command.ClaimAdminCommand;
import dev.ninetwofive.claimme.command.ClaimCommand;
import dev.ninetwofive.claimme.config.ConfigException;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.economy.EconomyHook;
import dev.ninetwofive.claimme.economy.EconomyService;
import dev.ninetwofive.claimme.economy.ExpirationTask;
import dev.ninetwofive.claimme.economy.UpkeepTask;
import dev.ninetwofive.claimme.economy.VaultEconomyHook;
import dev.ninetwofive.claimme.gui.MenuContext;
import dev.ninetwofive.claimme.gui.MenuListener;
import dev.ninetwofive.claimme.listener.BorderListener;
import dev.ninetwofive.claimme.listener.ClaimItemListener;
import dev.ninetwofive.claimme.listener.ProtectionListeners;
import dev.ninetwofive.claimme.migration.GriefPreventionImporter;
import dev.ninetwofive.claimme.protection.ProtectionService;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.ClaimRepositories;
import dev.ninetwofive.claimme.storage.ClaimRepository;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import dev.ninetwofive.claimme.storage.StorageException;
import dev.ninetwofive.claimme.visual.BorderVisualizer;
import java.time.Duration;
import java.util.Objects;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * ClaimMe entry point. Wires services together; contains no gameplay logic itself.
 */
public final class ClaimMePlugin extends JavaPlugin {

    /** How long startup waits for the database before giving up. */
    private static final Duration STARTUP_DB_TIMEOUT = Duration.ofSeconds(60);

    /** How long shutdown waits for the final save. */
    private static final Duration SHUTDOWN_DB_TIMEOUT = Duration.ofSeconds(30);

    private @Nullable TaskScheduler scheduler;
    private @Nullable ConfigManager configManager;
    private @Nullable ClaimCache claimCache;
    private @Nullable ClaimStorageService storage;
    private @Nullable BorderVisualizer borders;

    @Override
    public void onEnable() {
        long start = System.nanoTime();
        TaskScheduler taskScheduler = TaskScheduler.create(this);
        this.scheduler = taskScheduler;

        ConfigManager config = new ConfigManager(this);
        try {
            config.load();
        } catch (ConfigException e) {
            fail("a valid configuration", e);
            return;
        }
        this.configManager = config;

        ClaimCache cache = new ClaimCache();
        this.claimCache = cache;
        PluginSettings.Storage storageSettings = config.settings().storage();
        try {
            ClaimRepository repository = ClaimRepositories.create(storageSettings, getDataFolder().toPath(), getLogger());
            ClaimStorageService service = new ClaimStorageService(repository, cache, taskScheduler, getLogger());
            this.storage = service;
            int loaded = service.loadIntoCache(STARTUP_DB_TIMEOUT);
            getLogger().info("Loaded " + loaded + " claims (" + cache.claimedChunkCount() + " chunks) from "
                    + service.describe() + ".");
            service.startAutosave(storageSettings.autosaveIntervalSeconds());
        } catch (StorageException e) {
            fail("its database", e);
            return;
        }

        ProtectionService protection = new ProtectionService(cache, config);
        ProtectionListeners.registerAll(this, protection, config);
        ClaimStorageService storageService = Objects.requireNonNull(this.storage, "storage");
        BorderVisualizer visualizer = new BorderVisualizer(this, cache, config, taskScheduler, getLogger());
        this.borders = visualizer;
        EconomyService economy = new EconomyService(config, createEconomyHook());
        MenuContext menus = new MenuContext(new ClaimService(cache, storageService, config, protection, economy), config,
                taskScheduler, visualizer);
        new UpkeepTask(cache, storageService, config, economy, taskScheduler, getLogger()).start();
        new ExpirationTask(cache, storageService, config, taskScheduler, getLogger()).start();
        getServer().getPluginManager().registerEvents(
                new BorderListener(visualizer, () -> config.settings().claimTool().material()), this);
        getServer().getPluginManager().registerEvents(new MenuListener(), this);
        getServer().getPluginManager().registerEvents(new ClaimItemListener(menus, new ClaimAnchors(this)), this);
        registerCommands(taskScheduler, config, menus, new GriefPreventionImporter(cache, storageService,
                () -> config.settings().protection().defaultFlagMask()));

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        getLogger().info("Enabled on " + taskScheduler.platform().displayName() + " in " + elapsedMs + " ms.");
    }

    @Override
    public void onDisable() {
        BorderVisualizer visualizer = this.borders;
        if (visualizer != null) {
            visualizer.shutdown(getServer().getOnlinePlayers());
        }
        this.borders = null;
        ClaimStorageService service = this.storage;
        if (service != null) {
            service.shutdown(SHUTDOWN_DB_TIMEOUT);
        }
        TaskScheduler taskScheduler = this.scheduler;
        if (taskScheduler != null) {
            taskScheduler.shutdown();
        }
        ClaimCache cache = this.claimCache;
        if (cache != null) {
            cache.clear();
        }
        this.storage = null;
        this.scheduler = null;
        this.configManager = null;
        this.claimCache = null;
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

    /**
     * Returns the in-memory claim index.
     *
     * @return the claim cache
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ClaimCache claimCache() {
        return requireEnabled(claimCache, "claimCache");
    }

    /**
     * Returns the storage service that saves and deletes claims.
     *
     * @return the storage service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ClaimStorageService storage() {
        return requireEnabled(storage, "storage");
    }

    private void fail(@NotNull String missing, @NotNull RuntimeException error) {
        getLogger().log(Level.SEVERE, error.getMessage(), error.getCause());
        getLogger().severe("ClaimMe cannot start without " + missing + " and is disabling itself. "
                + "Claims are NOT protected until this is fixed.");
        getServer().getPluginManager().disablePlugin(this);
    }

    /**
     * Returns the Vault economy if Vault is installed. The economy plugin behind it is looked up lazily,
     * so one that enables after ClaimMe is still found.
     */
    private @NotNull EconomyHook createEconomyHook() {
        if (!getServer().getPluginManager().isPluginEnabled("Vault")) {
            return EconomyHook.NONE;
        }
        return new VaultEconomyHook(getServer().getServicesManager(), getLogger());
    }

    private void registerCommands(@NotNull TaskScheduler taskScheduler, @NotNull ConfigManager config,
                                  @NotNull MenuContext menus, @NotNull GriefPreventionImporter importer) {
        PluginCommand admin = Objects.requireNonNull(getCommand("claimadmin"),
                "claimadmin is missing from plugin.yml");
        ClaimAdminCommand executor = new ClaimAdminCommand(this, taskScheduler, config, importer);
        admin.setExecutor(executor);
        admin.setTabCompleter(executor);

        PluginCommand claim = Objects.requireNonNull(getCommand("claim"), "claim is missing from plugin.yml");
        ClaimCommand claimCommand = new ClaimCommand(menus);
        claim.setExecutor(claimCommand);
        claim.setTabCompleter(claimCommand);
    }

    private static <T> @NotNull T requireEnabled(@Nullable T value, @NotNull String name) {
        if (value == null) {
            throw new IllegalStateException("ClaimMe is not enabled; " + name + " is unavailable");
        }
        return value;
    }
}
