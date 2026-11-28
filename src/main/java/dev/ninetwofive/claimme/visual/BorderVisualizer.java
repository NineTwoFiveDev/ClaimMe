package dev.ninetwofive.claimme.visual;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.config.ConfigManager;
import dev.ninetwofive.claimme.config.PluginSettings;
import dev.ninetwofive.claimme.scheduler.TaskHandle;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Shows claim borders to players who ask for them.
 *
 * <p>Borders appear in three ways:</p>
 * <ul>
 *   <li><b>Toggle</b> ({@code /claim borders} or the map button): stays on until toggled off.</li>
 *   <li><b>Claim tool</b>: while a player holds it in either hand, and for
 *       {@code visuals.duration-seconds} after they put it away.</li>
 *   <li><b>Flash</b>: for {@code visuals.duration-seconds} after claiming or unclaiming, so the player
 *       sees what changed.</li>
 * </ul>
 *
 * <p>Each viewer gets one repeating task on their own entity scheduler (their region thread on Folia). It
 * reads claims from the lock-free {@link ClaimCache}, works out the edges with {@link BorderGeometry} and
 * hands them to the {@link BorderRenderer}; it never reads or changes the world. The task stops itself as
 * soon as borders are no longer wanted, so idle players cost nothing.</p>
 */
public final class BorderVisualizer {

    /** Upper bound on edges drawn per player, nearest first. */
    private static final int MAX_EDGES = 160;

    private final ClaimCache cache;
    private final ConfigManager config;
    private final TaskScheduler scheduler;
    private final BorderRenderer renderer;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    /**
     * Creates the visualizer and picks a renderer from {@code visuals.border-mode}: built-in display
     * entities (the default) or particles.
     *
     * @param plugin              the plugin
     * @param cache               claim cache
     * @param config              configuration
     * @param scheduler           task scheduler
     * @param logger              logger for the renderer choice
     */
    public BorderVisualizer(@NotNull Plugin plugin, @NotNull ClaimCache cache, @NotNull ConfigManager config, @NotNull TaskScheduler scheduler,
                            @NotNull Logger logger) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.config = Objects.requireNonNull(config, "config");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.renderer = chooseRenderer(Objects.requireNonNull(plugin, "plugin"));
        logger.info("Claim borders are drawn with " + renderer.name() + ".");
    }

    private @NotNull BorderRenderer chooseRenderer(@NotNull Plugin plugin) {
        return switch (config.settings().visuals().borderMode()) {
            case DISPLAY -> new DisplayBorderRenderer(plugin, scheduler, this::visuals);
            case PARTICLE -> new ParticleBorderRenderer(this::visuals);
        };
    }

    private @NotNull PluginSettings.Visuals visuals() {
        return config.settings().visuals();
    }

    /**
     * Returns the renderer in use.
     *
     * @return the renderer
     */
    public @NotNull BorderRenderer renderer() {
        return renderer;
    }

    /**
     * Turns a player's border toggle on or off.
     *
     * @param player the player
     * @return {@code true} if borders are now on
     */
    public boolean toggle(@NotNull Player player) {
        Session session = session(player);
        boolean on = !session.toggled;
        session.toggled = on;
        if (on) {
            ensureRunning(player, session);
        } else {
            session.visibleUntil = 0L;
        }
        return on;
    }

    /**
     * Returns whether a player has borders toggled on.
     *
     * @param player the player
     * @return {@code true} if toggled on
     */
    public boolean isToggled(@NotNull Player player) {
        Session session = sessions.get(player.getUniqueId());
        return session != null && session.toggled;
    }

    /**
     * Shows borders for {@code visuals.duration-seconds}, for example right after claiming a chunk.
     *
     * @param player the player
     */
    public void flash(@NotNull Player player) {
        Session session = session(player);
        session.extend(System.currentTimeMillis() + durationMillis());
        ensureRunning(player, session);
    }

    /**
     * Starts showing borders if the player is holding the claim tool. Call after anything that may have
     * put the tool in their hand.
     *
     * @param player the player
     */
    public void checkTool(@NotNull Player player) {
        if (isHoldingTool(player)) {
            flash(player);
        }
    }

    /**
     * Stops showing borders to a player who is leaving. Sends nothing.
     *
     * @param player the player
     */
    public void forget(@NotNull Player player) {
        Session session = sessions.remove(player.getUniqueId());
        if (session != null) {
            session.cancel();
        }
        renderer.forget(player);
    }

    /**
     * Stops every session and removes drawn borders from online players. Called on plugin disable.
     *
     * @param online the players still online
     */
    public void shutdown(@NotNull Iterable<? extends Player> online) {
        for (Session session : sessions.values()) {
            session.cancel();
        }
        sessions.clear();
        for (Player player : online) {
            try {
                renderer.clear(player);
            } catch (RuntimeException ignored) {
                // The player's connection may already be closing; their client drops the entities anyway.
            }
        }
    }

    private @NotNull Session session(@NotNull Player player) {
        return sessions.computeIfAbsent(player.getUniqueId(), ignored -> new Session());
    }

    private void ensureRunning(@NotNull Player player, @NotNull Session session) {
        synchronized (session) {
            if (session.task != null && !session.task.isDone()) {
                return;
            }
            UUID id = player.getUniqueId();
            long period = visuals().refreshTicks();
            session.task = scheduler.runAtEntityTimer(player, () -> tick(player, session),
                    () -> forgetIfCurrent(id, session), 1L, period);
        }
    }

    private void forgetIfCurrent(@NotNull UUID id, @NotNull Session session) {
        sessions.remove(id, session);
    }

    private void tick(@NotNull Player player, @NotNull Session session) {
        if (!player.isOnline()) {
            session.cancel();
            sessions.remove(player.getUniqueId(), session);
            renderer.forget(player);
            return;
        }
        long now = System.currentTimeMillis();
        if (isHoldingTool(player)) {
            session.extend(now + durationMillis());
        }
        if (!session.toggled && now > session.visibleUntil) {
            session.cancel();
            renderer.clear(player);
            session.resetView();
            if (!session.toggled) {
                sessions.remove(player.getUniqueId(), session);
            } else {
                ensureRunning(player, session);
            }
            return;
        }
        draw(player, session);
    }

    private void draw(@NotNull Player player, @NotNull Session session) {
        PluginSettings.Visuals visuals = visuals();
        Location at = player.getLocation();
        UUID worldId = player.getWorld().getUID();
        int baseY = session.followHeight(at.getBlockY() - 1, ((Entity) player).isOnGround());
        long version = cache.version();
        // Walls are persistent: if the player is in the same 4x4 column, at the same wall height, and no
        // claim changed, what they see is already right. Particles fade, so they are always redrawn.
        if (!renderer.needsRedraw()
                && session.sameView(worldId, at.getBlockX() >> 2, at.getBlockZ() >> 2, baseY, version)) {
            return;
        }
        int range = visuals.renderDistance();
        int radius = (range + 15) >> 4;
        double px = at.getX();
        double pz = at.getZ();
        List<BorderEdge> all = BorderGeometry.edges((cx, cz) -> cache.getClaimAt(worldId, cx, cz),
                player.getUniqueId(), at.getBlockX() >> 4, at.getBlockZ() >> 4, radius);
        List<BorderEdge> edges = nearest(all, px, pz, range);
        renderer.render(player, edges, baseY);
        session.rememberView(worldId, at.getBlockX() >> 2, at.getBlockZ() >> 2, baseY, version);
    }

    /**
     * Keeps the edges within range, nearest first, at most {@link #MAX_EDGES}. Each distance is computed
     * once rather than in every comparison.
     */
    private static @NotNull List<BorderEdge> nearest(@NotNull List<BorderEdge> edges, double px, double pz,
                                                     int range) {
        int count = edges.size();
        double[] distances = new double[count];
        Integer[] order = new Integer[count];
        int kept = 0;
        for (int i = 0; i < count; i++) {
            double distance = edges.get(i).distanceTo(px, pz);
            if (distance <= range) {
                distances[i] = distance;
                order[kept++] = i;
            }
        }
        Arrays.sort(order, 0, kept, Comparator.comparingDouble(i -> distances[i]));
        int limit = Math.min(kept, MAX_EDGES);
        List<BorderEdge> result = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            result.add(edges.get(order[i]));
        }
        return result;
    }

    private boolean isHoldingTool(@NotNull Player player) {
        Material tool = config.settings().claimTool().material();
        PlayerInventory inventory = player.getInventory();
        return inventory.getItemInMainHand().getType() == tool || inventory.getItemInOffHand().getType() == tool;
    }

    private long durationMillis() {
        return visuals().durationSeconds() * 1000L;
    }

    /** One viewer's border state. */
    private static final class Session {
        private volatile boolean toggled;
        private volatile long visibleUntil;
        private @Nullable TaskHandle task;

        // Touched only from the viewer's own thread.
        private int wallY = Integer.MIN_VALUE;
        private @Nullable UUID viewWorld;
        private int viewX;
        private int viewZ;
        private int viewY;
        private long viewVersion = -1;

        /**
         * Returns the wall height to use. Walls follow the player once they land, or straight away for
         * a climb or drop of two blocks or more, so they do not bob up and down with every jump.
         */
        private int followHeight(int target, boolean onGround) {
            if (wallY == Integer.MIN_VALUE || Math.abs(target - wallY) >= 2 || (onGround && target != wallY)) {
                wallY = target;
            }
            return wallY;
        }

        private boolean sameView(@NotNull UUID world, int x, int z, int y, long version) {
            return world.equals(viewWorld) && x == viewX && z == viewZ && y == viewY && version == viewVersion;
        }

        private void rememberView(@NotNull UUID world, int x, int z, int y, long version) {
            viewWorld = world;
            viewX = x;
            viewZ = z;
            viewY = y;
            viewVersion = version;
        }

        private void resetView() {
            viewWorld = null;
            viewVersion = -1;
            wallY = Integer.MIN_VALUE;
        }

        private synchronized void extend(long until) {
            if (until > visibleUntil) {
                visibleUntil = until;
            }
        }

        private synchronized void cancel() {
            if (task != null) {
                task.cancel();
                task = null;
            }
        }
    }
}
