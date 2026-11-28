package dev.ninetwofive.claimme.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds menu items. Names and lore have italics turned off, because Minecraft italicises custom item
 * text by default, and vanilla tooltips (attributes, enchantments) are hidden.
 */
public final class Items {

    private Items() {
    }

    /**
     * Creates a menu item.
     *
     * @param material the item type
     * @param name     the display name
     * @param lore     the lore lines
     * @return the item
     */
    public static @NotNull ItemStack item(@NotNull Material material, @NotNull Component name,
                                          @NotNull List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> decorate(meta, name, lore, false));
        return item;
    }

    /**
     * Creates a menu item with the enchantment glint, used to highlight a selection.
     *
     * @param material the item type
     * @param name     the display name
     * @param lore     the lore lines
     * @param glowing  whether to add the glint
     * @return the item
     */
    public static @NotNull ItemStack item(@NotNull Material material, @NotNull Component name,
                                          @NotNull List<Component> lore, boolean glowing) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> decorate(meta, name, lore, glowing));
        return item;
    }

    /**
     * Creates a player head. Online players show their skin immediately; offline players use whatever
     * the server already knows, and never trigger a blocking skin lookup.
     *
     * @param playerId the player
     * @param name     their name
     * @param title    the display name
     * @param lore     the lore lines
     * @return the head
     */
    public static @NotNull ItemStack head(@NotNull UUID playerId, @NotNull String name, @NotNull Component title,
                                          @NotNull List<Component> lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        Player online = Bukkit.getPlayer(playerId);
        PlayerProfile profile = online != null ? online.getPlayerProfile() : Bukkit.createProfile(playerId, name);
        item.editMeta(SkullMeta.class, meta -> {
            meta.setPlayerProfile(profile);
            decorate(meta, title, lore, false);
        });
        return item;
    }

    /**
     * Creates a blank pane used to fill empty slots.
     *
     * @return the filler item
     */
    public static @NotNull ItemStack filler() {
        return item(Material.BLACK_STAINED_GLASS_PANE, Component.space(), List.of());
    }

    private static void decorate(@NotNull ItemMeta meta, @NotNull Component name, @NotNull List<Component> lore,
                                 boolean glowing) {
        meta.displayName(plain(name));
        meta.lore(lore.stream().map(Items::plain).toList());
        meta.addItemFlags(ItemFlag.values());
        if (glowing) {
            meta.setEnchantmentGlintOverride(true);
        }
    }

    private static @NotNull Component plain(@Nullable Component component) {
        return component == null ? Component.empty()
                : component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
