package dev.ninetwofive.claimme.command;

import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.migration.GriefPreventionImporter;
import dev.ninetwofive.claimme.migration.GriefPreventionReader;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@code /claimadmin import griefprevention}: copies GriefPrevention's flat-file claims into ClaimMe.
 * Premium only.
 */
public final class ImportSubcommand implements AdminSubcommand {

    private static final String PERMISSION_IMPORT = "claimme.admin.import";
    private static final List<String> IMPORT_SOURCES = List.of("griefprevention");

    private final Plugin plugin;
    private final TaskScheduler scheduler;
    private final ConfigManager config;
    private final GriefPreventionImporter importer;
    private final AtomicBoolean importing = new AtomicBoolean();

    /**
     * Creates the subcommand.
     *
     * @param plugin    the owning plugin
     * @param scheduler the platform scheduler
     * @param config    the configuration manager
     * @param importer  the GriefPrevention importer
     */
    public ImportSubcommand(@NotNull Plugin plugin, @NotNull TaskScheduler scheduler, @NotNull ConfigManager config,
                            @NotNull GriefPreventionImporter importer) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.config = Objects.requireNonNull(config, "config");
        this.importer = Objects.requireNonNull(importer, "importer");
    }

    @Override
    public @NotNull String name() {
        return "import";
    }

    @Override
    public @NotNull String usage() {
        return "import griefprevention";
    }

    @Override
    public void execute(@NotNull CommandSender sender, @NotNull String[] args) {
        importClaims(sender, args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "");
    }

    @Override
    public @NotNull List<String> complete(@NotNull CommandSender sender, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return IMPORT_SOURCES.stream().filter(s -> s.startsWith(prefix)).toList();
    }

    /**
     * Imports GriefPrevention claims: reads the files on an async thread, creates the claims on the global
     * thread, then replies on the sender's own thread. Only one import runs at a time.
     */
    private void importClaims(@NotNull CommandSender sender, @NotNull String source) {
        MessageService messages = config.messages();
        if (!sender.hasPermission(PERMISSION_IMPORT)) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!IMPORT_SOURCES.contains(source)) {
            messages.send(sender, "general.unknown-subcommand",
                    Placeholder.unparsed("usage", "/claimadmin import griefprevention"));
            return;
        }
        Path folder = plugin.getDataFolder().toPath().getParent().resolve(GriefPreventionReader.CLAIM_DATA);
        if (!Files.isDirectory(folder)) {
            messages.send(sender, "admin.import-failed", Placeholder.unparsed("error",
                    "no claim files at plugins/" + GriefPreventionReader.CLAIM_DATA
                            + " (only GriefPrevention's file storage can be imported)"));
            return;
        }
        if (!importing.compareAndSet(false, true)) {
            messages.send(sender, "admin.import-running");
            return;
        }
        messages.send(sender, "admin.import-started", Placeholder.unparsed("source", "GriefPrevention"));
        long start = System.nanoTime();
        UUID adminOwner = sender instanceof Player player ? player.getUniqueId() : GriefPreventionImporter.CONSOLE_OWNER;
        Executor replyExecutor = sender instanceof Player player
                ? scheduler.entityExecutor(player)
                : scheduler.globalExecutor();
        GriefPreventionReader reader = new GriefPreventionReader(plugin.getLogger());
        scheduler.supplyAsync(() -> {
                    try {
                        return reader.readFolder(folder);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .thenApplyAsync(read -> new ImportOutcome(read,
                        importer.apply(read, Bukkit::getWorld, adminOwner)), scheduler.globalExecutor())
                .whenComplete((outcome, error) -> {
                    importing.set(false);
                    long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
                    replyExecutor.execute(() -> reportImport(sender, outcome, error, elapsedMs));
                });
    }

    private void reportImport(@NotNull CommandSender sender, @Nullable ImportOutcome outcome, @Nullable Throwable error,
                              long elapsedMs) {
        MessageService messages = config.messages();
        if (outcome == null) {
            Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            String text = cause == null ? "unknown error" : String.valueOf(cause.getMessage());
            plugin.getLogger().log(Level.SEVERE, "GriefPrevention import failed", cause);
            messages.send(sender, "admin.import-failed", Placeholder.unparsed("error", text));
            return;
        }
        GriefPreventionImporter.Summary summary = outcome.summary();
        messages.send(sender, "admin.import-finished",
                Placeholder.unparsed("count", Integer.toString(summary.imported())),
                Placeholder.unparsed("time", String.format(Locale.ROOT, "%.1f", elapsedMs / 1000.0)));
        messages.send(sender, "admin.import-details",
                Placeholder.unparsed("chunks", Integer.toString(summary.chunks())),
                Placeholder.unparsed("overlapping", Integer.toString(summary.overlapping())),
                Placeholder.unparsed("fully_claimed", Integer.toString(summary.fullyClaimed())),
                Placeholder.unparsed("missing_world", Integer.toString(summary.missingWorld())),
                Placeholder.unparsed("too_large", Integer.toString(summary.tooLarge())),
                Placeholder.unparsed("limit", Integer.toString(GriefPreventionImporter.MAX_CHUNKS_PER_CLAIM)),
                Placeholder.unparsed("subclaims", Integer.toString(outcome.read().subclaims())),
                Placeholder.unparsed("unreadable", Integer.toString(outcome.read().unreadable())));
        plugin.getLogger().info("GriefPrevention import: " + summary + ", " + outcome.read().subclaims()
                + " subdivisions merged into their parents, " + outcome.read().unreadable() + " unreadable files.");
    }

    private record ImportOutcome(@NotNull GriefPreventionReader.ReadResult read,
                                 @NotNull GriefPreventionImporter.Summary summary) {
    }
}
