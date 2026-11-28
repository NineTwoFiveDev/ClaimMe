package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.model.Claim;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Lists the players trusted in a claim, 45 per page. Click a head to remove that player; the emerald adds
 * an online player through {@link PlayerPickerMenu}.
 */
public final class TrustManagerMenu extends Menu {

    static final int PAGE_SIZE = 45;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_PREVIOUS = 48;
    private static final int SLOT_ADD = 49;
    private static final int SLOT_NEXT = 50;

    private final Claim claim;
    private int page;

    /**
     * Creates the menu.
     *
     * @param context shared services
     * @param viewer  the player
     * @param claim   the claim
     * @param page    the page to show, from 0
     */
    public TrustManagerMenu(@NotNull MenuContext context, @NotNull Player viewer, @NotNull Claim claim, int page) {
        super(context, viewer, 6, context.messages().component("gui.trust.title", Placeholder.unparsed("claim", claim.name())));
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
        List<Member> members = claim.members().entrySet().stream()
                .map(entry -> new Member(entry.getKey(), context.claims().protection().playerName(entry.getKey()),
                        entry.getValue().key()))
                .sorted(Comparator.comparing(Member::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        int pages = Math.max(1, (members.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(page, pages - 1);
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < members.size(); i++) {
            Member member = members.get(start + i);
            TagResolver placeholders = TagResolver.resolver(Placeholder.unparsed("player", member.name()),
                    Placeholder.component("role", messages.component("trust.roles." + member.role())));
            button(i, Items.head(member.id(), member.name(), messages.component("gui.trust.member.name", placeholders),
                    messages.lines("gui.trust.member.lore", placeholders)), click -> {
                ActionResult result = context.claims().untrust(viewer, claim, member.id(), member.name());
                context.claims().report(viewer, result);
                if (result.success()) {
                    clickSound();
                } else {
                    failSound();
                }
                refresh();
            });
        }
        if (members.isEmpty()) {
            button(22, Items.item(Material.PAPER, messages.component("gui.trust.empty.name"),
                    messages.lines("gui.trust.empty.lore")), null);
        }

        TagResolver pageInfo = TagResolver.resolver(Placeholder.unparsed("page", Integer.toString(page + 1)),
                Placeholder.unparsed("pages", Integer.toString(pages)));
        button(SLOT_BACK, Items.item(Material.ARROW, messages.component("gui.common.back"), List.of()), click -> {
            clickSound();
            switchTo(new ClaimSettingsMenu(context, viewer, claim));
        });
        if (page > 0) {
            button(SLOT_PREVIOUS, Items.item(Material.SPECTRAL_ARROW, messages.component("gui.common.previous", pageInfo),
                    List.of()), click -> {
                page--;
                clickSound();
                refresh();
            });
        }
        if (page < pages - 1) {
            button(SLOT_NEXT, Items.item(Material.SPECTRAL_ARROW, messages.component("gui.common.next", pageInfo),
                    List.of()), click -> {
                page++;
                clickSound();
                refresh();
            });
        }
        button(SLOT_ADD, Items.item(Material.EMERALD, messages.component("gui.trust.add.name"),
                messages.lines("gui.trust.add.lore")), click -> {
            clickSound();
            switchTo(new PlayerPickerMenu(context, viewer, claim, 0));
        });
    }

    /** A row in the member list. */
    private record Member(@NotNull UUID id, @NotNull String name, @NotNull String role) {
    }
}
