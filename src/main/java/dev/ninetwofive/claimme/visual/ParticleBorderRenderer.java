package dev.ninetwofive.claimme.visual;

import dev.ninetwofive.claimme.config.PluginSettings;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Draws borders as coloured dust particles sent only to the viewer. Used when
 * {@code visuals.border-mode} is {@code particle}. Needs no other plugin and creates no
 * entities; the particles are redrawn on every refresh.
 */
public final class ParticleBorderRenderer implements BorderRenderer {

    /** Upper bound on particles per refresh per player, so a huge claim cannot flood a client. */
    private static final int MAX_PARTICLES = 900;
    private static final double INSET = 0.1;
    private static final float SIZE = 1.2F;

    private final Supplier<PluginSettings.Visuals> settings;

    /**
     * Creates the renderer.
     *
     * @param settings supplies the current visual settings
     */
    public ParticleBorderRenderer(@NotNull Supplier<PluginSettings.Visuals> settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public void render(@NotNull Player player, @NotNull List<BorderEdge> edges, int baseY) {
        PluginSettings.Visuals visuals = settings.get();
        Location eye = player.getLocation();
        double px = eye.getX();
        double pz = eye.getZ();
        int range = visuals.renderDistance();
        int layers = Math.max(1, (int) Math.ceil(visuals.wallHeight()));
        int budget = MAX_PARTICLES;
        for (BorderEdge edge : edges) {
            if (edge.distanceTo(px, pz) > range) {
                continue;
            }
            Particle.DustOptions dust = new Particle.DustOptions(
                    Color.fromRGB(visuals.color(edge.relation()).value()), SIZE);
            double across = edge.line() + edge.inward() * INSET;
            for (int step = edge.from(); step < edge.to(); step++) {
                double along = step + 0.5;
                double x = edge.axis() == BorderEdge.Axis.X ? along : across;
                double z = edge.axis() == BorderEdge.Axis.X ? across : along;
                double dx = x - px;
                double dz = z - pz;
                if (dx * dx + dz * dz > (double) range * range) {
                    continue;
                }
                for (int layer = 0; layer < layers; layer++) {
                    if (budget-- <= 0) {
                        return;
                    }
                    player.spawnParticle(Particle.DUST, x, baseY + 0.5 + layer, z, 1, 0, 0, 0, 0, dust);
                }
            }
        }
    }

    @Override
    public void clear(@NotNull Player player) {
        // Particles fade on their own.
    }

    @Override
    public void forget(@NotNull Player player) {
        // No per-player state.
    }

    @Override
    public boolean needsRedraw() {
        return true;
    }

    @Override
    public @NotNull String name() {
        return "particles";
    }
}
