package dev.ninetwofive.claimme.command;

import dev.ninetwofive.claimme.gui.ChunkMapMenu;
import dev.ninetwofive.claimme.gui.MenuContext;
import java.util.List;
import java.util.Objects;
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
        new ChunkMapMenu(menus, player).open();
        return true;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String label, @NotNull String[] args) {
        return List.of();
    }
}
