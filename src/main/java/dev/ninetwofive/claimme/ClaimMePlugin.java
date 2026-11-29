package dev.ninetwofive.claimme;

import dev.ninetwofive.claimme.api.ClaimMeApi;
import dev.ninetwofive.claimme.apiimpl.CacheBackedClaimMeApi;
import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.claim.ClaimAnchors;
import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.command.AdminSubcommand;
import dev.ninetwofive.claimme.command.ClaimAdminCommand;
import dev.ninetwofive.claimme.command.ClaimCommand;
import dev.ninetwofive.claimme.config.ConfigException;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.edition.Edition;
import dev.ninetwofive.claimme.edition.EditionContext;
import dev.ninetwofive.claimme.gui.MenuContext;
import dev.ninetwofive.claimme.gui.MenuListener;
import dev.ninetwofive.claimme.listener.BorderListener;
import dev.ninetwofive.claimme.listener.ClaimItemListener;
import dev.ninetwofive.claimme.listener.ProtectionListeners;
import dev.ninetwofive.claimme.protection.ProtectionService;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.ClaimRepositories;
import dev.ninetwofive.claimme.storage.ClaimRepository;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import dev.ninetwofive.claimme.storage.StorageException;
import dev.ninetwofive.claimme.visual.BorderVisualizer;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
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

    /** Lite, or Premium when the Premium classes are in the jar. */
    private final Edition edition = Edition.load(ClaimMePlugin.class.getClassLoader());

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
        Edition edition = this.edition;
        EditionContext context = new EditionContext(this, taskScheduler, config, cache, storageService);
        BorderVisualizer visualizer = new BorderVisualizer(cache, config, taskScheduler,
                edition.createBorderRenderer(context), getLogger());
        this.borders = visualizer;
        ClaimService claimService = new ClaimService(cache, storageService, config, protection,
                edition.createPricing(context));
        MenuContext menus = new MenuContext(claimService, config, taskScheduler, visualizer, edition);
        getServer().getPluginManager().registerEvents(
                new BorderListener(visualizer, () -> config.settings().claimTool().material()), this);
        getServer().getPluginManager().registerEvents(new MenuListener(), this);
        getServer().getPluginManager().registerEvents(new ClaimItemListener(menus, new ClaimAnchors(this)), this);
        registerCommands(taskScheduler, config, menus, edition.adminSubcommands(context));
        edition.enable(context, menus);
        // Last, so other plugins only see the API once every claim is loaded and protection is live.
        getServer().getServicesManager().register(ClaimMeApi.class, new CacheBackedClaimMeApi(cache), this,
                ServicePriority.Normal);

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        getLogger().info("ClaimMe " + edition.name() + " enabled on " + taskScheduler.platform().displayName() + " in "
                + elapsedMs + " ms.");
    }

    @Override
    public void onDisable() {
        getServer().getServicesManager().unregisterAll(this);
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
     * Returns which edition this jar is.
     *
     * @return Lite or Premium
     */
    public @NotNull Edition edition() {
        return edition;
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

    private void registerCommands(@NotNull TaskScheduler taskScheduler, @NotNull ConfigManager config,
                                  @NotNull MenuContext menus, @NotNull List<AdminSubcommand> extra) {
        PluginCommand admin = Objects.requireNonNull(getCommand("claimadmin"),
                "claimadmin is missing from plugin.yml");
        ClaimAdminCommand executor = new ClaimAdminCommand(this, taskScheduler, config, edition.name(), extra);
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
