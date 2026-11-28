package dev.ninetwofive.claimme.command;

import dev.ninetwofive.claimme.gui.ChunkMapMenu;
import dev.ninetwofive.claimme.gui.MenuContext;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /claim}: opens the chunk map. Everything else happens in the menus, so this is the only player
 * command, for people who prefer typing to holding the claim tool.
 */
public final class ClaimCommand implements TabExecutor {

    /** Subcommand spellings that toggle claim borders. */
    private static final Set<String> BORDER_WORDS = Set.of("borders", "border", "show");

    private final MenuContext menus;

    /**
     * Creates the command.
     *
     * @param menus menu services
     */
    public ClaimCommand(@NotNull MenuContext menus) {
        this.menus = Objects.requireNonNull(menus, "menus");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            menus.messages().send(sender, "general.players-only");
            return true;
        }
        if (args.length == 0) {
            new ChunkMapMenu(menus, player).open();
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (BORDER_WORDS.contains(sub)) {
            boolean on = menus.borders().toggle(player);
            menus.messages().send(player, on ? "visuals.borders-on" : "visuals.borders-off");
            return true;
        }
        menus.messages().send(player, "general.claim-usage");
        return true;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String label, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String typed = args[0].toLowerCase(Locale.ROOT);
        return "borders".startsWith(typed) ? List.of("borders") : List.of();
    }
}
