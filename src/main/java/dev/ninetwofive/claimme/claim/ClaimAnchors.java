package dev.ninetwofive.claimme.claim;

import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.config.PluginSettings;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The Claim Anchor: a placeable item that claims the chunk it is placed in and, once placed, opens that
 * claim's menu when right-clicked.
 *
 * <p>The item is recognised by a tag in its persistent data, so renaming it in an anvil or changing the
 * configured name does not break existing anchors. A placed anchor is remembered in its chunk's persistent
 * data (one anchor per chunk), which survives restarts with no database row.</p>
 */
public final class ClaimAnchors {

    private final NamespacedKey itemKey;
    private final NamespacedKey blockKey;

    /**
     * Creates the anchor helper.
     *
     * @param plugin the owning plugin, for namespaced keys
     */
    public ClaimAnchors(@NotNull Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        this.itemKey = new NamespacedKey(plugin, "claim_anchor");
        this.blockKey = new NamespacedKey(plugin, "claim_anchor_block");
    }

    /**
     * Creates anchor items.
     *
     * @param settings the anchor settings
     * @param messages the message service, for MiniMessage parsing
     * @param amount   the stack size
     * @return the item
     */
    public @NotNull ItemStack createItem(@NotNull PluginSettings.Anchor settings, @NotNull MessageService messages,
                                         int amount) {
        ItemStack item = new ItemStack(settings.material(), Math.max(1, amount));
        item.editMeta(meta -> {
            meta.displayName(noItalics(messages.miniMessage().deserialize(settings.name())));
            meta.lore(settings.lore().stream().map(line -> noItalics(messages.miniMessage().deserialize(line))).toList());
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BOOLEAN, true);
        });
        return item;
    }

    /**
     * Returns whether an item is a Claim Anchor.
     *
     * @param item the item, possibly {@code null} or air
     * @return {@code true} if it carries the anchor tag
     */
    public boolean isAnchorItem(@Nullable ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Records a placed anchor in its chunk. Call on the block's region thread.
     *
     * @param block the anchor block
     */
    public void markPlaced(@NotNull Block block) {
        block.getChunk().getPersistentDataContainer().set(blockKey, PersistentDataType.INTEGER_ARRAY,
                new int[] {block.getX(), block.getY(), block.getZ()});
    }

    /**
     * Returns whether a block is a placed anchor. Call on the block's region thread.
     *
     * @param block the block
     * @return {@code true} if it is the anchor recorded for its chunk
     */
    public boolean isPlacedAnchor(@NotNull Block block) {
        int[] position = block.getChunk().getPersistentDataContainer().get(blockKey, PersistentDataType.INTEGER_ARRAY);
        return position != null && position.length == 3 && position[0] == block.getX() && position[1] == block.getY()
                && position[2] == block.getZ();
    }

    /**
     * Returns whether the chunk of {@code placed} already has a different, still-present anchor. A stale
     * record whose block was removed some other way does not count.
     *
     * @param placed   the block being placed
     * @param material the anchor material
     * @return {@code true} if another anchor exists in the chunk
     */
    public boolean hasOtherAnchorInChunk(@NotNull Block placed, @NotNull org.bukkit.Material material) {
        int[] position = placed.getChunk().getPersistentDataContainer().get(blockKey, PersistentDataType.INTEGER_ARRAY);
        if (position == null || position.length != 3) {
            return false;
        }
        Block existing = placed.getWorld().getBlockAt(position[0], position[1], position[2]);
        return !existing.equals(placed) && existing.getType() == material;
    }

    /**
     * Forgets the anchor recorded in a block's chunk, if it is this block.
     *
     * @param block the block
     */
    public void clear(@NotNull Block block) {
        if (isPlacedAnchor(block)) {
            Chunk chunk = block.getChunk();
            PersistentDataContainer data = chunk.getPersistentDataContainer();
            data.remove(blockKey);
        }
    }

    private static @NotNull Component noItalics(@NotNull Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
