package dev.ninetwofive.claimme.gui;

import dev.ninetwofive.claimme.claim.ActionResult;
import dev.ninetwofive.claimme.claim.ClaimLimits;
import dev.ninetwofive.claimme.claim.ClaimService;
import dev.ninetwofive.claimme.config.MessageService;
import dev.ninetwofive.claimme.gui.ChunkMapLayout.Facing;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.util.List;
import net.kyori.adventure.text.Component;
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
 * The 9x5 map of the chunks around the player, with a control bar underneath.
 *
 * <ul>
 *   <li>Left-click wilderness to claim it (it joins a neighbouring claim of yours, or starts a new one).</li>
 *   <li>Left-click your own chunk to open that claim's settings.</li>
 *   <li>Shift-right-click your own chunk to unclaim it.</li>
 * </ul>
 */
public final class ChunkMapMenu extends Menu {

    private static final int SLOT_INFO = 45;
    private static final int SLOT_SETTINGS = 47;
    private static final int SLOT_BORDERS = 48;
    private static final int SLOT_COMPASS = 49;
    private static final int SLOT_TRUST = 51;
    private static final int SLOT_CLOSE = 53;

    /**
     * Creates the map for a player.
     *
     * @param context shared services
     * @param viewer  the player
     */
    public ChunkMapMenu(@NotNull MenuContext context, @NotNull Player viewer) {
        super(context, viewer, 6, context.messages().component("gui.chunk-map.title"));
    }

    @Override
    protected void render() {
        MessageService messages = context.messages();
        ClaimService claims = context.claims();
        Location here = viewer.getLocation();
        World world = here.getWorld();
        int centerX = here.getBlockX() >> 4;
        int centerZ = here.getBlockZ() >> 4;
        Facing facing = context.config().settings().gui().chunkMapFollowsFacing()
                ? Facing.fromYaw(here.getYaw()) : Facing.NORTH;

        for (int row = 0; row < ChunkMapLayout.ROWS; row++) {
            for (int column = 0; column < ChunkMapLayout.COLUMNS; column++) {
                int chunkX = centerX + ChunkMapLayout.offsetX(row, column, facing);
                int chunkZ = centerZ + ChunkMapLayout.offsetZ(row, column, facing);
                boolean center = row == ChunkMapLayout.CENTER_ROW && column == ChunkMapLayout.CENTER_COLUMN;
                renderChunk(ChunkMapLayout.slot(row, column), world, chunkX, chunkZ, center);
            }
        }

        for (int slot = 45; slot < 54; slot++) {
            button(slot, Items.filler(), null);
        }
        int used = claims.cache().chunkCountOwnedBy(viewer.getUniqueId());
        int claimCount = claims.cache().claimCountOwnedBy(viewer.getUniqueId());
        TagResolver limits = TagResolver.resolver(
                Placeholder.unparsed("used", Integer.toString(used)),
                Placeholder.unparsed("max", ClaimLimits.format(claims.maxChunks(viewer))),
                Placeholder.unparsed("claims", Integer.toString(claimCount)),
                Placeholder.unparsed("max_claims", ClaimLimits.format(claims.maxClaims(viewer))));
        button(SLOT_INFO, Items.item(Material.BOOK, messages.component("gui.chunk-map.info.name", limits),
                messages.lines("gui.chunk-map.info.lore", limits)), null);

        TagResolver direction = Placeholder.component("direction", messages.component("gui.directions." + facing.key()));
        button(SLOT_COMPASS, Items.item(Material.COMPASS, messages.component("gui.chunk-map.compass.name", direction),
                messages.lines("gui.chunk-map.compass.lore", direction)), click -> {
            clickSound();
            refresh();
        });

        boolean bordersOn = context.borders().isToggled(viewer);
        TagResolver borderState = Placeholder.component("state",
                messages.component(bordersOn ? "flags.state-on" : "flags.state-off"));
        button(SLOT_BORDERS, Items.item(Material.ENDER_EYE, messages.component("gui.chunk-map.borders.name", borderState),
                messages.lines("gui.chunk-map.borders.lore", borderState), bordersOn), click -> {
            clickSound();
            boolean on = context.borders().toggle(viewer);
            messages.send(viewer, on ? "visuals.borders-on" : "visuals.borders-off");
            refresh();
        });

        Claim current = claims.cache().getClaimAt(here);
        if (current != null && claims.canManage(viewer, current)) {
            TagResolver claimName = Placeholder.unparsed("claim", current.name());
            button(SLOT_SETTINGS, Items.item(Material.COMPARATOR, messages.component("gui.chunk-map.settings.name", claimName),
                    messages.lines("gui.chunk-map.settings.lore", claimName)), click -> {
                clickSound();
                switchTo(new ClaimSettingsMenu(context, viewer, current));
            });
            button(SLOT_TRUST, Items.item(Material.PLAYER_HEAD, messages.component("gui.chunk-map.trust.name", claimName),
                    messages.lines("gui.chunk-map.trust.lore", claimName)), click -> {
                clickSound();
                switchTo(new TrustManagerMenu(context, viewer, current, 0));
            });
        }
        button(SLOT_CLOSE, Items.item(Material.BARRIER, messages.component("gui.common.close"), List.of()), click -> close());
    }

    private void renderChunk(int slot, @NotNull World world, int chunkX, int chunkZ, boolean center) {
        MessageService messages = context.messages();
        ClaimService claims = context.claims();
        Claim claim = claims.cache().getClaimAt(world, chunkX, chunkZ);
        String state = stateOf(claim);
        TagResolver placeholders = TagResolver.resolver(
                Placeholder.unparsed("x", Integer.toString(chunkX)),
                Placeholder.unparsed("z", Integer.toString(chunkZ)),
                Placeholder.unparsed("claim", claim == null ? "" : claim.name()),
                Placeholder.unparsed("owner", claim == null ? "" : claims.protection().ownerName(claim)));
        List<Component> lore = new java.util.ArrayList<>();
        if (center) {
            lore.add(messages.component("gui.chunk-map.you-are-here"));
        }
        lore.addAll(messages.lines("gui.chunk-map." + state + ".lore", placeholders));
        Component name = messages.component("gui.chunk-map." + state + ".name", placeholders);
        button(slot, Items.item(materialFor(state), name, lore, center), click -> onChunkClick(click, world, chunkX, chunkZ, claim));
    }

    private void onChunkClick(@NotNull ClickType click, @NotNull World world, int chunkX, int chunkZ,
                              @Nullable Claim claim) {
        ClaimService claims = context.claims();
        if (claim == null) {
            if (click.isLeftClick()) {
                apply(claims.claimChunk(viewer, world, chunkX, chunkZ));
            }
            return;
        }
        if (!claims.canManage(viewer, claim)) {
            return;
        }
        if (click == ClickType.SHIFT_RIGHT) {
            apply(claims.unclaimChunk(viewer, world, chunkX, chunkZ));
        } else if (click.isLeftClick()) {
            clickSound();
            switchTo(new ClaimSettingsMenu(context, viewer, claim));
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
        ClaimRole role = claim.roleOf(viewer.getUniqueId());
        return switch (role) {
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
            default -> Material.WHITE_STAINED_GLASS_PANE;
        };
    }
}
