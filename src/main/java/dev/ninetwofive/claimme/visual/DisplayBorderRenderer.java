package dev.ninetwofive.claimme.visual;

import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

/**
 * Draws borders as glowing block display walls using Paper's own Display entities, with no extra plugin.
 *
 * <p>Each {@link BorderEdge} becomes one {@link BlockDisplay}, scaled to a thin pane along the edge. The
 * entity is spawned with {@code visibleByDefault = false} and then shown only to the viewer through
 * {@link Player#showEntity(Plugin, org.bukkit.entity.Entity)}, so nobody else sees it. It is not
 * persistent, so it is never written to disk and disappears on its own if the chunk unloads or the server
 * stops. Display entities have no hitbox, gravity or AI, so they cost almost nothing to tick.</p>
 *
 * <p><b>Folia.</b> A wall can sit in a different region from the viewer, so every entity operation runs
 * through the {@link TaskScheduler}: spawning on the region that owns the wall's location, and moving or
 * removing on the entity's own scheduler.</p>
 */
public final class DisplayBorderRenderer implements BorderRenderer {

    private static final float THICKNESS = 0.0625F;
    private static final double INSET = 0.01;
    private static final int MOVE_TICKS = 3;
    private static final Display.Brightness FULL_BRIGHT = new Display.Brightness(15, 15);
    private static final AxisAngle4f NO_ROTATION = new AxisAngle4f();

    private final Plugin plugin;
    private final TaskScheduler scheduler;
    private final Supplier<PluginSettings.Visuals> settings;
    private final Map<UUID, ViewerState> viewers = new ConcurrentHashMap<>();

    /**
     * Creates the renderer.
     *
     * @param plugin    the plugin, which owns the visibility of the walls
     * @param scheduler task scheduler, for region-safe entity work
     * @param settings  supplies the current visual settings
     */
    public DisplayBorderRenderer(@NotNull Plugin plugin, @NotNull TaskScheduler scheduler,
                                 @NotNull Supplier<PluginSettings.Visuals> settings) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public void render(@NotNull Player player, @NotNull List<BorderEdge> edges, int baseY) {
        PluginSettings.Visuals visuals = settings.get();
        ViewerState state = viewers.computeIfAbsent(player.getUniqueId(), ignored -> new ViewerState());
        World world = player.getWorld();
        if (!world.getUID().equals(state.world)) {
            removeAll(state);
            state.world = world.getUID();
        }

        Set<BorderEdge> wanted = new HashSet<>(edges);
        for (Iterator<Map.Entry<BorderEdge, Wall>> it = state.walls.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BorderEdge, Wall> entry = it.next();
            Wall wall = entry.getValue();
            if (!wanted.contains(entry.getKey())) {
                it.remove();
                remove(wall);
            } else if (wall.isLost()) {
                // The chunk unloaded and took the non-persistent entity with it; draw it again below.
                it.remove();
            }
        }

        if (baseY != state.baseY) {
            for (Wall wall : state.walls.values()) {
                move(wall, edgeScale(wall.edge, visuals), baseY);
            }
            state.baseY = baseY;
        }

        for (BorderEdge edge : edges) {
            if (!state.walls.containsKey(edge)) {
                Wall wall = new Wall(edge, baseY);
                state.walls.put(edge, wall);
                spawn(player, world, wall, visuals);
            }
        }
    }

    @Override
    public void clear(@NotNull Player player) {
        ViewerState state = viewers.remove(player.getUniqueId());
        if (state != null) {
            removeAll(state);
        }
    }

    @Override
    public void forget(@NotNull Player player) {
        // The walls are invisible to everyone else, but they are real entities: remove them.
        clear(player);
    }

    @Override
    public @NotNull String name() {
        return "block displays";
    }

    private void spawn(@NotNull Player viewer, @NotNull World world, @NotNull Wall wall,
                       @NotNull PluginSettings.Visuals visuals) {
        BorderEdge edge = wall.edge;
        double across = edge.inward() > 0 ? edge.line() + INSET : edge.line() - INSET - THICKNESS;
        Location at = edge.axis() == BorderEdge.Axis.X
                ? new Location(world, edge.from(), wall.spawnY, across)
                : new Location(world, across, wall.spawnY, edge.from());
        Material material = visuals.material(edge.relation());
        Material block = material.isBlock() ? material : Material.GLASS;
        Color glow = Color.fromRGB(visuals.color(edge.relation()).value());
        Vector3f scale = edgeScale(edge, visuals);
        scheduler.executeAtLocation(at, () -> {
            if (wall.cancelled) {
                return;
            }
            BlockDisplay display = world.spawn(at, BlockDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setVisibleByDefault(false);
                entity.setBlock(block.createBlockData());
                entity.setGlowing(true);
                entity.setGlowColorOverride(glow);
                entity.setBrightness(FULL_BRIGHT);
                entity.setShadowRadius(0F);
                entity.setTransformation(new Transformation(new Vector3f(), NO_ROTATION, scale, NO_ROTATION));
            });
            wall.entity = display;
            if (wall.cancelled) {
                display.remove();
                return;
            }
            scheduler.executeAtEntity(viewer, () -> {
                if (viewer.isOnline() && display.isValid()) {
                    viewer.showEntity(plugin, display);
                }
            });
        });
    }

    private void move(@NotNull Wall wall, @NotNull Vector3f scale, int baseY) {
        BlockDisplay display = wall.entity;
        if (display == null) {
            return;
        }
        float offset = baseY - wall.spawnY;
        scheduler.runAtEntity(display, () -> {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(MOVE_TICKS);
            display.setTransformation(new Transformation(new Vector3f(0F, offset, 0F), NO_ROTATION, scale, NO_ROTATION));
        }, null);
    }

    private void removeAll(@NotNull ViewerState state) {
        for (Wall wall : state.walls.values()) {
            remove(wall);
        }
        state.walls.clear();
    }

    private void remove(@NotNull Wall wall) {
        wall.cancelled = true;
        BlockDisplay display = wall.entity;
        if (display == null) {
            return;
        }
        if (scheduler.isOwnedByCurrentRegion(display)) {
            display.remove();
        } else {
            scheduler.runAtEntity(display, display::remove, null);
        }
    }

    private static @NotNull Vector3f edgeScale(@NotNull BorderEdge edge, @NotNull PluginSettings.Visuals visuals) {
        float height = (float) visuals.wallHeight();
        return edge.axis() == BorderEdge.Axis.X
                ? new Vector3f(edge.length(), height, THICKNESS)
                : new Vector3f(THICKNESS, height, edge.length());
    }

    /** What one player currently sees. The map is only changed from that player's thread. */
    private static final class ViewerState {
        private final Map<BorderEdge, Wall> walls = new ConcurrentHashMap<>();
        private @Nullable UUID world;
        private int baseY = Integer.MIN_VALUE;
    }

    /** One wall. Its entity is set later, on the region thread that spawned it. */
    private static final class Wall {
        private final BorderEdge edge;
        private final int spawnY;
        private volatile @Nullable BlockDisplay entity;
        private volatile boolean cancelled;

        private Wall(@NotNull BorderEdge edge, int spawnY) {
            this.edge = edge;
            this.spawnY = spawnY;
        }

        private boolean isLost() {
            BlockDisplay display = entity;
            return display != null && !display.isValid();
        }
    }
}
