package dev.ninetwofive.claimme.listener;

import dev.ninetwofive.claimme.visual.BorderVisualizer;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * Starts border rendering when a player takes the claim tool in hand, and cleans up when they leave.
 * Each handler runs on the player's own thread, which is where the visualizer schedules its task.
 */
public final class BorderListener implements Listener {

    private final BorderVisualizer borders;
    private final Supplier<Material> tool;

    /**
     * Creates the listener.
     *
     * @param borders the visualizer
     * @param tool    supplies the current claim tool material
     */
    public BorderListener(@NotNull BorderVisualizer borders, @NotNull Supplier<Material> tool) {
        this.borders = Objects.requireNonNull(borders, "borders");
        this.tool = Objects.requireNonNull(tool, "tool");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(@NotNull PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        ItemStack next = player.getInventory().getItem(event.getNewSlot());
        if (next != null && next.getType() == tool.get()) {
            borders.flash(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwap(@NotNull PlayerSwapHandItemsEvent event) {
        ItemStack main = event.getMainHandItem();
        ItemStack off = event.getOffHandItem();
        if (main.getType() == tool.get() || off.getType() == tool.get()) {
            borders.flash(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(@NotNull PlayerJoinEvent event) {
        borders.checkTool(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        borders.forget(event.getPlayer());
    }
}
