package dev.ninetwofive.claimme.gui;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A chest menu shown to one player. Items cannot be taken out or put in: {@link MenuListener} cancels every
 * click and drag, then calls the button's action.
 *
 * <p>Subclasses fill the inventory in {@link #render()} with {@link #button}. Menus only run on the viewer's
 * thread: they are opened through {@link #open()}, which schedules onto it, and clicks arrive there.</p>
 */
public abstract class Menu implements InventoryHolder {

    protected final MenuContext context;
    protected final Player viewer;
    private final int size;
    private final Component title;
    private @Nullable Inventory inventory;
    private final Map<Integer, ClickAction> actions = new HashMap<>();

    /**
     * Creates a menu.
     *
     * @param context shared services
     * @param viewer  the player who will see it
     * @param rows    rows of nine slots, 1 to 6
     * @param title   the window title
     */
    protected Menu(@NotNull MenuContext context, @NotNull Player viewer, int rows, @NotNull Component title) {
        this.context = Objects.requireNonNull(context, "context");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
        if (rows < 1 || rows > 6) {
            throw new IllegalArgumentException("A chest menu has 1 to 6 rows, not " + rows);
        }
        this.size = rows * 9;
        this.title = Objects.requireNonNull(title, "title");
    }

    /**
     * Fills the inventory. Called on open and on every {@link #refresh()}.
     */
    protected abstract void render();

    /**
     * Returns the menu's inventory, creating it on first use (on the viewer's thread).
     *
     * @return the inventory
     */
    @Override
    public @NotNull Inventory getInventory() {
        Inventory current = inventory;
        if (current == null) {
            current = Bukkit.createInventory(this, size, title);
            inventory = current;
        }
        return current;
    }

    /**
     * Renders and shows the menu on the viewer's thread.
     */
    public void open() {
        context.scheduler().executeAtEntity(viewer, () -> {
            refresh();
            viewer.openInventory(getInventory());
        });
    }

    /**
     * Opens another menu on the next tick. Opening a window from inside a click handler directly can
     * confuse the client, so menus always switch this way.
     *
     * @param next the menu to show
     */
    protected void switchTo(@NotNull Menu next) {
        context.scheduler().runAtEntity(viewer, next::open, null);
    }

    /**
     * Closes the menu on the next tick.
     */
    protected void close() {
        context.scheduler().runAtEntity(viewer, viewer::closeInventory, null);
    }

    /**
     * Clears and re-renders the menu in place, keeping it open.
     */
    protected void refresh() {
        getInventory().clear();
        actions.clear();
        render();
    }

    /**
     * Places an item that does something when clicked.
     *
     * @param slot   the slot
     * @param item   the item
     * @param action the click action, or {@code null} for decoration
     */
    protected void button(int slot, @NotNull ItemStack item, @Nullable ClickAction action) {
        getInventory().setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    /**
     * Plays the menu click sound, if enabled in config.
     */
    protected void clickSound() {
        if (context.config().settings().gui().sounds()) {
            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.0f);
        }
    }

    /**
     * Plays a failure sound, if enabled in config.
     */
    protected void failSound() {
        if (context.config().settings().gui().sounds()) {
            viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
        }
    }

    /**
     * Called by {@link MenuListener} for a click on one of this menu's slots.
     *
     * @param slot  the raw slot in this menu
     * @param click the click type
     */
    final void handleClick(int slot, @NotNull ClickType click) {
        ClickAction action = actions.get(slot);
        if (action != null) {
            action.onClick(click);
        }
    }

    /**
     * Called when the viewer closes the window. Does nothing by default.
     */
    protected void onClose() {
    }

    /** What a button does when clicked. */
    @FunctionalInterface
    public interface ClickAction {
        /**
         * Handles a click.
         *
         * @param click the click type, for example to tell left from right clicks
         */
        void onClick(@NotNull ClickType click);
    }
}
