package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Picks an online player to trust, so trusting someone never needs a typed name. Players the viewer cannot
 * see (vanished staff) and players already trusted are left out.
 */
public final class PlayerPickerMenu extends Menu {

    private static final int SLOT_BACK = 45;
    private static final int SLOT_PREVIOUS = 48;
    private static final int SLOT_NEXT = 50;

    private final Claim claim;
    private int page;

    /**
     * Creates the menu.
     *
     * @param context shared services
     * @param viewer  the player
     * @param claim   the claim to trust players in
     * @param page    the page to show, from 0
     */
    public PlayerPickerMenu(@NotNull MenuContext context, @NotNull Player viewer, @NotNull Claim claim, int page) {
        super(context, viewer, 6, context.messages().component("gui.picker.title"));
        this.claim = Objects.requireNonNull(claim, "claim");
        this.page = Math.max(0, page);
    }

    @Override
    protected void render() {
        MessageService messages = context.messages();
        for (int slot = 45; slot < 54; slot++) {
            button(slot, Items.filler(), null);
        }
        if (!MenuGuards.stillExists(context, viewer, claim)) {
            return;
        }
        List<Player> candidates = Bukkit.getOnlinePlayers().stream()
                .filter(player -> !player.getUniqueId().equals(claim.ownerId()))
                .filter(player -> claim.roleOf(player.getUniqueId()) == ClaimRole.VISITOR)
                .filter(viewer::canSee)
                .map(player -> (Player) player)
                .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        int pages = Math.max(1, (candidates.size() + TrustManagerMenu.PAGE_SIZE - 1) / TrustManagerMenu.PAGE_SIZE);
        page = Math.min(page, pages - 1);
        int start = page * TrustManagerMenu.PAGE_SIZE;
        for (int i = 0; i < TrustManagerMenu.PAGE_SIZE && start + i < candidates.size(); i++) {
            Player candidate = candidates.get(start + i);
            String name = candidate.getName();
            TagResolver placeholders = Placeholder.unparsed("player", name);
            button(i, Items.head(candidate.getUniqueId(), name, messages.component("gui.picker.player.name", placeholders),
                    messages.lines("gui.picker.player.lore", placeholders)), click -> {
                ActionResult result = context.claims().trust(viewer, claim, candidate.getUniqueId(), name);
                context.claims().report(viewer, result);
                if (result.success()) {
                    clickSound();
                    switchTo(new TrustManagerMenu(context, viewer, claim, 0));
                } else {
                    failSound();
                    refresh();
                }
            });
        }
        if (candidates.isEmpty()) {
            button(22, Items.item(Material.PAPER, messages.component("gui.picker.empty.name"),
                    messages.lines("gui.picker.empty.lore")), null);
        }
        TagResolver pageInfo = TagResolver.resolver(Placeholder.unparsed("page", Integer.toString(page + 1)),
                Placeholder.unparsed("pages", Integer.toString(pages)));
        button(SLOT_BACK, Items.item(Material.ARROW, messages.component("gui.common.back"), List.of()), click -> {
            clickSound();
            switchTo(new TrustManagerMenu(context, viewer, claim, 0));
        });
        if (page > 0) {
            button(SLOT_PREVIOUS, Items.item(Material.SPECTRAL_ARROW, messages.component("gui.common.previous", pageInfo),
                    List.of()), click -> {
                page--;
                refresh();
            });
        }
        if (page < pages - 1) {
            button(SLOT_NEXT, Items.item(Material.SPECTRAL_ARROW, messages.component("gui.common.next", pageInfo),
                    List.of()), click -> {
                page++;
                refresh();
            });
        }
    }
}
