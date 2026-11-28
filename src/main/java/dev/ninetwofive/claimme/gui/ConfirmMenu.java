package dev.ninetwofive.claimme.gui;

import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * A yes/no prompt for actions that cannot be undone, such as deleting a claim.
 */
public final class ConfirmMenu extends Menu {

    private static final int SLOT_CONFIRM = 11;
    private static final int SLOT_INFO = 13;
    private static final int SLOT_CANCEL = 15;

    private final List<Component> details;
    private final Component question;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    /**
     * Creates the prompt.
     *
     * @param context   shared services
     * @param viewer    the player
     * @param question  the title, which states the question
     * @param details   lore explaining the consequences
     * @param onConfirm run when the player confirms
     * @param onCancel  run when the player cancels
     */
    public ConfirmMenu(@NotNull MenuContext context, @NotNull Player viewer, @NotNull Component question,
                       @NotNull List<Component> details, @NotNull Runnable onConfirm, @NotNull Runnable onCancel) {
        super(context, viewer, 3, question);
        this.question = question;
        this.details = List.copyOf(details);
        this.onConfirm = Objects.requireNonNull(onConfirm, "onConfirm");
        this.onCancel = Objects.requireNonNull(onCancel, "onCancel");
    }

    @Override
    protected void render() {
        for (int slot = 0; slot < 27; slot++) {
            button(slot, Items.filler(), null);
        }
        button(SLOT_INFO, Items.item(Material.PAPER, question, details), null);
        button(SLOT_CONFIRM, Items.item(Material.LIME_CONCRETE, context.messages().component("gui.confirm.yes"), details),
                click -> {
                    clickSound();
                    onConfirm.run();
                });
        button(SLOT_CANCEL, Items.item(Material.RED_CONCRETE, context.messages().component("gui.confirm.no"), List.of()),
                click -> {
                    clickSound();
                    onCancel.run();
                });
    }
}
