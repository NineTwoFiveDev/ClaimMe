package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.claim.ClaimLimits;
import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.model.Claim;
import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The main menu in ClaimMe Lite, about the chunk the player is standing in: claim or unclaim it, open the
 * claim's settings, and toggle borders. (Premium opens the chunk map instead.)
 *
 * <ul>
 *   <li>Click the chunk button in wilderness to claim it (it joins a neighbouring claim of yours, or starts
 *       a new one).</li>
 *   <li>Shift-right-click it in your own claim to unclaim the chunk.</li>
 * </ul>
 */
public final class ClaimHomeMenu extends Menu {

    /** The states a chunk can be in, each with its own {@code gui.home.<state>} message section. */
    public static final List<String> CHUNK_STATES = List.of("wilderness", "own", "trusted", "other", "admin");

    private static final int SIZE = 27;
    private static final int SLOT_INFO = 10;
    private static final int SLOT_CHUNK = 12;
    private static final int SLOT_SETTINGS = 14;
    private static final int SLOT_BORDERS = 16;
    private static final int SLOT_CLOSE = 22;

    /**
     * Creates the menu for a player.
     *
     * @param context shared services
     * @param viewer  the player
     */
    public ClaimHomeMenu(@NotNull MenuContext context, @NotNull Player viewer) {
        super(context, viewer, 3, context.messages().component("gui.home.title"));
    }

    @Override
    protected void render() {
        MessageService messages = context.messages();
        ClaimService claims = context.claims();
        for (int slot = 0; slot < SIZE; slot++) {
            button(slot, Items.filler(), null);
        }

        int used = claims.cache().chunkCountOwnedBy(viewer.getUniqueId());
        int claimCount = claims.cache().claimCountOwnedBy(viewer.getUniqueId());
        TagResolver limits = TagResolver.resolver(
                Placeholder.unparsed("used", Integer.toString(used)),
                Placeholder.unparsed("max", ClaimLimits.format(claims.maxChunks(viewer))),
                Placeholder.unparsed("claims", Integer.toString(claimCount)),
                Placeholder.unparsed("max_claims", ClaimLimits.format(claims.maxClaims(viewer))));
        button(SLOT_INFO, Items.item(Material.BOOK, messages.component("gui.home.info.name", limits),
                messages.lines("gui.home.info.lore", limits)), null);

        Location here = viewer.getLocation();
        World world = here.getWorld();
        int chunkX = here.getBlockX() >> 4;
        int chunkZ = here.getBlockZ() >> 4;
        Claim current = claims.cache().getClaimAt(here);
        String state = stateOf(current);
        TagResolver chunk = TagResolver.resolver(
                Placeholder.unparsed("x", Integer.toString(chunkX)),
                Placeholder.unparsed("z", Integer.toString(chunkZ)),
                Placeholder.unparsed("claim", current == null ? "" : current.name()),
                Placeholder.unparsed("owner", current == null ? "" : claims.protection().ownerName(current)));
        button(SLOT_CHUNK, Items.item(materialFor(state), messages.component("gui.home." + state + ".name", chunk),
                messages.lines("gui.home." + state + ".lore", chunk), current == null),
                click -> onChunkClick(click, world, chunkX, chunkZ, current));

        if (current != null && claims.canManage(viewer, current)) {
            TagResolver claimName = Placeholder.unparsed("claim", current.name());
            button(SLOT_SETTINGS, Items.item(Material.COMPARATOR, messages.component("gui.home.settings.name", claimName),
                    messages.lines("gui.home.settings.lore", claimName)), click -> {
                clickSound();
                switchTo(new ClaimSettingsMenu(context, viewer, current));
            });
        } else {
            button(SLOT_SETTINGS, Items.item(Material.GRAY_DYE, messages.component("gui.home.no-settings.name"),
                    messages.lines("gui.home.no-settings.lore")), null);
        }

        boolean bordersOn = context.borders().isToggled(viewer);
        TagResolver borderState = Placeholder.component("state",
                messages.component(bordersOn ? "flags.state-on" : "flags.state-off"));
        button(SLOT_BORDERS, Items.item(Material.ENDER_EYE, messages.component("gui.home.borders.name", borderState),
                messages.lines("gui.home.borders.lore", borderState), bordersOn), click -> {
            clickSound();
            boolean on = context.borders().toggle(viewer);
            messages.send(viewer, on ? "visuals.borders-on" : "visuals.borders-off");
            refresh();
        });

        button(SLOT_CLOSE, Items.item(Material.BARRIER, messages.component("gui.common.close"), List.of()), click -> close());
    }

    private void onChunkClick(@NotNull ClickType click, @NotNull World world, int chunkX, int chunkZ,
                              @Nullable Claim claim) {
        ClaimService claims = context.claims();
        if (claim == null) {
            apply(claims.claimChunk(viewer, world, chunkX, chunkZ));
        } else if (click == ClickType.SHIFT_RIGHT && claims.canManage(viewer, claim)) {
            apply(claims.unclaimChunk(viewer, world, chunkX, chunkZ));
        }
    }

    private void apply(@NotNull ActionResult result) {
        if (result.success()) {
            clickSound();
            context.borders().flash(viewer);
        } else {
            failSound();
        }
        context.claims().report(viewer, result);
        refresh();
    }

    private @NotNull String stateOf(@Nullable Claim claim) {
        if (claim == null) {
            return "wilderness";
        }
        if (claim.isAdminClaim()) {
            return "admin";
        }
        return switch (claim.roleOf(viewer.getUniqueId())) {
            case OWNER -> "own";
            case TRUSTED -> "trusted";
            case VISITOR -> "other";
        };
    }

    private static @NotNull Material materialFor(@NotNull String state) {
        return switch (state) {
            case "own" -> Material.LIME_STAINED_GLASS_PANE;
            case "trusted" -> Material.LIGHT_BLUE_STAINED_GLASS_PANE;
            case "other" -> Material.RED_STAINED_GLASS_PANE;
            case "admin" -> Material.ORANGE_STAINED_GLASS_PANE;
            default -> Material.GRASS_BLOCK;
        };
    }
}
