package dev.ninetwofive.claimme.command;

import java.util.List;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

/**
 * A {@code /claimadmin} subcommand that an edition adds, such as {@code import} in Premium.
 */
public interface AdminSubcommand {

    /**
     * Returns the word that runs it, in lower case.
     *
     * @return the name
     */
    @NotNull String name();

    /**
     * Returns how it is used, shown in the {@code /claimadmin} usage line, such as {@code import griefprevention}.
     *
     * @return the usage
     */
    @NotNull String usage();

    /**
     * Runs it.
     *
     * @param sender who ran it
     * @param args   the arguments after the subcommand's name
     */
    void execute(@NotNull CommandSender sender, @NotNull String[] args);

    /**
     * Suggests the next argument.
     *
     * @param sender who is typing
     * @param args   the arguments after the subcommand's name, the last one being typed
     * @return suggestions
     */
    default @NotNull List<String> complete(@NotNull CommandSender sender, @NotNull String[] args) {
        return List.of();
    }
}
