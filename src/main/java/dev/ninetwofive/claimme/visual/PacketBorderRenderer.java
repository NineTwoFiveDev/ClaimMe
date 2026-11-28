package dev.ninetwofive.claimme.visual;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import dev.ninetwofive.claimme.config.PluginSettings;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Draws borders as glowing block display walls that exist only on the viewer's client.
 *
 * <p>Each {@link BorderEdge} becomes one block display, scaled to a thin pane along the edge, sent with
 * PacketEvents. The server never creates an entity, so there is nothing to tick, save or collide with, and
 * no other player sees it. When the player climbs or descends, the walls glide to the new height with
 * client-side interpolation instead of being respawned.</p>
 *
 * <p>Only load this class when PacketEvents is installed: it links against PacketEvents directly.</p>
 */
public final class PacketBorderRenderer implements BorderRenderer {

    /** Wall thickness in blocks. */
    private static final float THICKNESS = 0.0625F;
    /** Gap between the chunk line and the wall, so neighbouring claims do not overlap. */
    private static final double INSET = 0.01;
    /** Ticks a height change takes to animate. */
    private static final int MOVE_TICKS = 3;
    /** Entity flag bit for the glowing outline. */
    private static final byte GLOWING = 0x40;
    /** Full block and sky light, so walls are bright in caves and at night. */
    private static final int FULL_BRIGHT = (15 << 4) | (15 << 20);

    // Metadata indices for Display / BlockDisplay, stable since 1.20.2.
    private static final int INDEX_FLAGS = 0;
    private static final int INDEX_INTERPOLATION_DELAY = 8;
    private static final int INDEX_INTERPOLATION_DURATION = 9;
    private static final int INDEX_TRANSLATION = 11;
    private static final int INDEX_SCALE = 12;
    private static final int INDEX_BRIGHTNESS = 16;
    private static final int INDEX_GLOW_COLOR = 22;
    private static final int INDEX_BLOCK_STATE = 23;

    private final Supplier<PluginSettings.Visuals> settings;
    private final Map<UUID, ViewerState> viewers = new ConcurrentHashMap<>();
    private final Map<Material, Integer> blockStates = new ConcurrentHashMap<>();

    /**
     * Creates the renderer.
     *
     * @param settings supplies the current visual settings, so a reload takes effect on the next refresh
     */
    public PacketBorderRenderer(@NotNull Supplier<PluginSettings.Visuals> settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns whether PacketEvents is loaded and ready to send packets.
     *
     * @return {@code true} if this renderer can be used
     */
    public static boolean isAvailable() {
        try {
            return PacketEvents.getAPI() != null && PacketEvents.getAPI().isInitialized();
        } catch (NoClassDefFoundError e) {
            return false;
        }
    }

    @Override
    public void render(@NotNull Player player, @NotNull List<BorderEdge> edges, int baseY) {
        PluginSettings.Visuals visuals = settings.get();
        PlayerManager packets = PacketEvents.getAPI().getPlayerManager();
        ViewerState state = viewers.computeIfAbsent(player.getUniqueId(), ignored -> new ViewerState());
        UUID world = player.getWorld().getUID();
        if (!world.equals(state.world)) {
            // The client dropped every entity when it changed world; start fresh.
            state.shown.clear();
            state.world = world;
        }

        Set<BorderEdge> wanted = new HashSet<>(edges);
        List<Integer> gone = new ArrayList<>();
        for (Iterator<Map.Entry<BorderEdge, Shown>> it = state.shown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BorderEdge, Shown> entry = it.next();
            if (!wanted.contains(entry.getKey())) {
                gone.add(entry.getValue().entityId);
                it.remove();
            }
        }
        if (!gone.isEmpty()) {
            packets.sendPacket(player, new WrapperPlayServerDestroyEntities(toArray(gone)));
        }

        if (baseY != state.baseY) {
            for (Shown shown : state.shown.values()) {
                List<EntityData<?>> move = List.of(
                        new EntityData<>(INDEX_INTERPOLATION_DELAY, EntityDataTypes.INT, 0),
                        new EntityData<>(INDEX_INTERPOLATION_DURATION, EntityDataTypes.INT, MOVE_TICKS),
                        new EntityData<>(INDEX_TRANSLATION, EntityDataTypes.VECTOR3F,
                                new Vector3f(0F, baseY - shown.spawnY, 0F)));
                packets.sendPacket(player, new WrapperPlayServerEntityMetadata(shown.entityId, move));
            }
            state.baseY = baseY;
        }

        float height = (float) visuals.wallHeight();
        for (BorderEdge edge : edges) {
            if (state.shown.containsKey(edge)) {
                continue;
            }
            int entityId = SpigotReflectionUtil.generateEntityId();
            packets.sendPacket(player, spawn(entityId, edge, baseY));
            packets.sendPacket(player, new WrapperPlayServerEntityMetadata(entityId, metadata(edge, height, visuals)));
            state.shown.put(edge, new Shown(entityId, baseY));
        }
    }

    @Override
    public void clear(@NotNull Player player) {
        ViewerState state = viewers.remove(player.getUniqueId());
        if (state == null || state.shown.isEmpty() || !player.isOnline()) {
            return;
        }
        List<Integer> ids = new ArrayList<>(state.shown.size());
        for (Shown shown : state.shown.values()) {
            ids.add(shown.entityId);
        }
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerDestroyEntities(toArray(ids)));
    }

    @Override
    public void forget(@NotNull Player player) {
        viewers.remove(player.getUniqueId());
    }

    @Override
    public @NotNull String name() {
        return "PacketEvents block displays";
    }

    private static @NotNull WrapperPlayServerSpawnEntity spawn(int entityId, @NotNull BorderEdge edge, int baseY) {
        double across = edge.inward() > 0 ? edge.line() + INSET : edge.line() - INSET - THICKNESS;
        Vector3d position = edge.axis() == BorderEdge.Axis.X
                ? new Vector3d(edge.from(), baseY, across)
                : new Vector3d(across, baseY, edge.from());
        return new WrapperPlayServerSpawnEntity(entityId, Optional.of(UUID.randomUUID()), EntityTypes.BLOCK_DISPLAY,
                position, 0F, 0F, 0F, 0, Optional.empty());
    }

    private @NotNull List<EntityData<?>> metadata(@NotNull BorderEdge edge, float height,
                                                  @NotNull PluginSettings.Visuals visuals) {
        Vector3f scale = edge.axis() == BorderEdge.Axis.X
                ? new Vector3f(edge.length(), height, THICKNESS)
                : new Vector3f(THICKNESS, height, edge.length());
        List<EntityData<?>> data = new ArrayList<>(6);
        data.add(new EntityData<>(INDEX_FLAGS, EntityDataTypes.BYTE, GLOWING));
        data.add(new EntityData<>(INDEX_SCALE, EntityDataTypes.VECTOR3F, scale));
        data.add(new EntityData<>(INDEX_BRIGHTNESS, EntityDataTypes.INT, FULL_BRIGHT));
        data.add(new EntityData<>(INDEX_GLOW_COLOR, EntityDataTypes.INT, visuals.color(edge.relation()).value()));
        data.add(new EntityData<>(INDEX_BLOCK_STATE, EntityDataTypes.BLOCK_STATE, blockState(visuals.material(edge.relation()))));
        return data;
    }

    private int blockState(@NotNull Material material) {
        return blockStates.computeIfAbsent(material,
                m -> SpigotConversionUtil.fromBukkitBlockData((m.isBlock() ? m : Material.GLASS).createBlockData())
                        .getGlobalId());
    }

    private static int @NotNull [] toArray(@NotNull List<Integer> ids) {
        int[] array = new int[ids.size()];
        for (int i = 0; i < array.length; i++) {
            array[i] = ids.get(i);
        }
        return array;
    }

    /** What one player currently sees. Only touched from that player's thread. */
    private static final class ViewerState {
        private final Map<BorderEdge, Shown> shown = new HashMap<>();
        private UUID world;
        private int baseY = Integer.MIN_VALUE;
    }

    private record Shown(int entityId, int spawnY) {
    }
}
