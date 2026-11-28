package dev.ninetwofive.claimme.command;

import dev.ninetwofive.claimme.config.ConfigException;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /claimadmin}: administration commands. Players never need a command for normal use.
 *
 * <ul>
 *   <li>{@code reload} reloads {@code config.yml} and {@code messages.yml} off the server thread.</li>
 *   <li>{@code version} shows the plugin version, edition and detected platform.</li>
 * </ul>
 *
 * <p>Editions can add more subcommands through {@link AdminSubcommand}.</p>
 */
public final class ClaimAdminCommand implements TabExecutor {

    private static final String PERMISSION_RELOAD = "claimme.admin.reload";

    private final Plugin plugin;
    private final TaskScheduler scheduler;
    private final ConfigManager config;
    private final String edition;
    private final Map<String, AdminSubcommand> extra = new LinkedHashMap<>();
    private final List<String> subcommands = new ArrayList<>(List.of("reload", "version"));
    private final String usage;

    /**
     * Creates the command.
     *
     * @param plugin    the owning plugin
     * @param scheduler the platform scheduler
     * @param config    the configuration manager
     * @param edition   the edition name, for {@code version}
     * @param extra     subcommands the edition adds
     */
    public ClaimAdminCommand(@NotNull Plugin plugin, @NotNull TaskScheduler scheduler, @NotNull ConfigManager config,
                             @NotNull String edition, @NotNull List<AdminSubcommand> extra) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.config = Objects.requireNonNull(config, "config");
        this.edition = Objects.requireNonNull(edition, "edition");
        StringBuilder usage = new StringBuilder("/claimadmin <reload|version");
        for (AdminSubcommand subcommand : extra) {
            this.extra.put(subcommand.name(), subcommand);
            this.subcommands.add(subcommand.name());
            usage.append('|').append(subcommand.usage());
        }
        this.usage = usage.append('>').toString();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        MessageService messages = config.messages();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        AdminSubcommand added = extra.get(sub);
        if (added != null) {
            added.execute(sender, java.util.Arrays.copyOfRange(args, 1, args.length));
            return true;
        }
        switch (sub) {
            case "reload" -> reload(sender);
            case "version" -> messages.send(sender, "general.version",
                    Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()),
                    Placeholder.unparsed("edition", edition),
                    Placeholder.unparsed("platform", scheduler.platform().displayName()));
            default -> messages.send(sender, "general.unknown-subcommand", Placeholder.unparsed("usage", usage));
        }
        return true;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            return List.of();
        }
        if (args.length > 1) {
            AdminSubcommand added = extra.get(args[0].toLowerCase(Locale.ROOT));
            return added == null ? List.of()
                    : added.complete(sender, java.util.Arrays.copyOfRange(args, 1, args.length));
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return subcommands.stream().filter(s -> s.startsWith(prefix)).toList();
    }

    /**
     * Reloads both files asynchronously, then replies on the sender's own thread.
     */
    private void reload(@NotNull CommandSender sender) {
        if (!sender.hasPermission(PERMISSION_RELOAD)) {
            config.messages().send(sender, "general.no-permission");
            return;
        }
        long start = System.nanoTime();
        Executor replyExecutor = sender instanceof Player player
                ? scheduler.entityExecutor(player)
                : scheduler.globalExecutor();
        scheduler.runAsync(() -> {
            String error;
            try {
                config.load();
                error = null;
            } catch (ConfigException e) {
                plugin.getLogger().severe(e.getMessage());
                error = e.getCause() != null && e.getCause().getMessage() != null
                        ? e.getCause().getMessage()
                        : e.getMessage();
            }
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            String failure = error;
            replyExecutor.execute(() -> {
                MessageService messages = config.messages();
                if (failure == null) {
                    messages.send(sender, "general.reload-success", Placeholder.unparsed("time", Long.toString(elapsedMs)));
                } else {
                    messages.send(sender, "general.reload-failed", Placeholder.unparsed("error", failure));
                }
            });
        });
    }
}
