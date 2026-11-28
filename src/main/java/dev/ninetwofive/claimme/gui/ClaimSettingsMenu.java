package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimFlag;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * A claim's settings: one toggle per {@link ClaimFlag}, plus buttons for trust management and deleting the
 * claim. Only the owner (or a bypassing admin) can change anything; others see a read-only view.
 */
public final class ClaimSettingsMenu extends Menu {

    private static final int[] FLAG_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int SLOT_INFO = 4;
    private static final int SLOT_BACK = 36;
    private static final int SLOT_TRUST = 40;
    private static final int SLOT_DELETE = 44;

    private final Claim claim;

    /**
     * Creates the menu.
     *
     * @param context shared services
     * @param viewer  the player
     * @param claim   the claim to show
     */
    public ClaimSettingsMenu(@NotNull MenuContext context, @NotNull Player viewer, @NotNull Claim claim) {
        super(context, viewer, 5, context.messages().component("gui.settings.title",
                Placeholder.unparsed("claim", claim.name())));
        this.claim = Objects.requireNonNull(claim, "claim");
    }

    @Override
    protected void render() {
        MessageService messages = context.messages();
        for (int slot = 0; slot < 45; slot++) {
            button(slot, Items.filler(), null);
        }
        if (!MenuGuards.stillExists(context, viewer, claim)) {
            return;
        }
        boolean canManage = context.claims().canManage(viewer, claim);
        TagResolver info = TagResolver.resolver(
                Placeholder.unparsed("claim", claim.name()),
                Placeholder.unparsed("owner", context.claims().protection().ownerName(claim)),
                Placeholder.unparsed("chunks", Integer.toString(claim.chunkCount())),
                Placeholder.unparsed("members", Integer.toString(claim.members().size())));
        button(SLOT_INFO, Items.item(Material.LODESTONE, messages.component("gui.settings.info.name", info),
                messages.lines("gui.settings.info.lore", info)), null);

        ClaimFlag[] flags = ClaimFlag.values();
        for (int i = 0; i < flags.length && i < FLAG_SLOTS.length; i++) {
            ClaimFlag flag = flags[i];
            boolean on = claim.flag(flag);
            TagResolver placeholders = TagResolver.resolver(
                    Placeholder.component("flag", messages.component(flag.messageKey())),
                    Placeholder.component("state", messages.component(on ? "flags.state-on" : "flags.state-off")),
                    Placeholder.component("description", messages.component("flags.descriptions." + flag.key())));
            List<net.kyori.adventure.text.Component> lore = messages.lines(
                    canManage ? "gui.settings.flag.lore" : "gui.settings.flag.lore-read-only", placeholders);
            button(FLAG_SLOTS[i], Items.item(flag.icon(), messages.component("gui.settings.flag.name", placeholders), lore, on),
                    canManage ? click -> toggle(flag) : null);
        }

        button(SLOT_BACK, Items.item(Material.ARROW, messages.component("gui.common.back"), List.of()), click -> {
            clickSound();
            switchTo(new ChunkMapMenu(context, viewer));
        });
        if (canManage) {
            button(SLOT_TRUST, Items.item(Material.PLAYER_HEAD, messages.component("gui.settings.trust.name"),
                    messages.lines("gui.settings.trust.lore", info)), click -> {
                clickSound();
                switchTo(new TrustManagerMenu(context, viewer, claim, 0));
            });
            button(SLOT_DELETE, Items.item(Material.TNT, messages.component("gui.settings.delete.name"),
                    messages.lines("gui.settings.delete.lore", info)), click -> {
                clickSound();
                switchTo(new ConfirmMenu(context, viewer,
                        messages.component("gui.confirm.delete-title", info),
                        messages.lines("gui.confirm.delete-lore", info),
                        () -> {
                            ActionResult result = context.claims().deleteClaim(viewer, claim);
                            context.claims().report(viewer, result);
                            switchTo(new ChunkMapMenu(context, viewer));
                        },
                        () -> switchTo(new ClaimSettingsMenu(context, viewer, claim))));
            });
        }
    }

    private void toggle(@NotNull ClaimFlag flag) {
        if (!MenuGuards.stillExists(context, viewer, claim)) {
            close();
            return;
        }
        ActionResult result = context.claims().toggleFlag(viewer, claim, flag);
        if (result.success()) {
            clickSound();
        } else {
            failSound();
            context.claims().report(viewer, result);
        }
        refresh();
    }
}
