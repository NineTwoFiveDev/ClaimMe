package dev.ninetwofive.claimme.visual;

import java.util.List;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Draws claim borders for one player at a time. Every method is called on the player's own thread (the
 * entity scheduler on Folia), never concurrently for the same player.
 */
public interface BorderRenderer {

    /**
     * Brings what the player sees in line with the given edges: draws new ones, removes ones no longer in
     * the list, and follows the player's height.
     *
     * @param player the viewer
     * @param edges  every edge that should be visible now
     * @param baseY  the block Y the walls should start at
     */
    void render(@NotNull Player player, @NotNull List<BorderEdge> edges, int baseY);

    /**
     * Removes everything drawn for a player.
     *
     * @param player the viewer
     */
    void clear(@NotNull Player player);

    /**
     * Forgets a player who left, without sending anything to them.
     *
     * @param player the player
     */
    void forget(@NotNull Player player);

    /**
     * Returns a short name for logs.
     *
     * @return the name
     */
    @NotNull String name();
}
