package net.darkblade.deluxelib.vfx;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * Server-side particle primitives — the shapes that keep coming up when you draw an attack: a line,
 * a ring, a burst. Emitted through {@link ServerLevel#sendParticles} so every tracking client sees
 * them without any packet of our own.
 *
 * <p>Spacing is given in blocks rather than in a particle count, so a shape keeps the same visual
 * density whatever its size — a 4-block beam and a 20-block beam look like the same effect, just
 * longer. Counts are derived from it.
 *
 * <p>Used both for real effects (a sonic ray) and for {@link net.darkblade.deluxelib.combat.AttackHitbox}'s
 * hitbox debug drawing, which is why these live in the library rather than next to any one mob.
 *
 * <p><b>The 32-block wall.</b> {@link ServerLevel#sendParticles} only delivers to players within 32
 * blocks unless its {@code overrideLimiter} flag is set, which raises the cut-off to 512. The plain
 * methods here leave it off, matching vanilla's default; {@link #beam} and {@link #at} take a
 * {@code longDistance} flag for effects that are meant to be watched from far away — a beam fired by
 * a companion you sent across a valley being the case that forced it. {@link #ring} and {@link #burst}
 * have no such overload only because nothing has needed one yet; adding it is one delegating line.
 */
public final class ParticleFx {

    /** Floor on the spacing argument — 0 or a negative would divide by zero / loop forever. */
    private static final double MIN_SPACING = 0.05;

    private ParticleFx() {}

    /**
     * A straight line of particles from {@code from} to {@code to}, one every {@code spacing} blocks
     * (both endpoints included).
     */
    public static void beam(@NotNull ServerLevel level, @NotNull ParticleOptions particle,
                            @NotNull Vec3 from, @NotNull Vec3 to, double spacing) {
        beam(level, particle, from, to, spacing, 0);
    }

    /**
     * {@link #beam} with the first {@code skipSteps} samples left out — keeps a large sprite (e.g.
     * {@code SONIC_BOOM}) from being drawn inside the caster's own head, where it would fill the
     * screen of anyone in first person.
     */
    public static void beam(@NotNull ServerLevel level, @NotNull ParticleOptions particle,
                            @NotNull Vec3 from, @NotNull Vec3 to, double spacing, int skipSteps) {
        beam(level, particle, from, to, spacing, skipSteps, false);
    }

    /**
     * {@link #beam} that can be seen from far away: with {@code longDistance}, the particles reach
     * players up to 512 blocks off instead of the default 32 — see the class javadoc.
     */
    public static void beam(@NotNull ServerLevel level, @NotNull ParticleOptions particle,
                            @NotNull Vec3 from, @NotNull Vec3 to, double spacing, int skipSteps,
                            boolean longDistance) {
        int steps = steps(from.distanceTo(to), spacing);
        for (int i = Math.max(0, skipSteps); i <= steps; i++) {
            Vec3 p = from.lerp(to, (double) i / steps);
            at(level, particle, p, longDistance);
        }
    }

    /** A horizontal ring of radius {@code radius} centred on {@code center}. */
    public static void ring(@NotNull ServerLevel level, @NotNull ParticleOptions particle,
                            @NotNull Vec3 center, double radius) {
        int segments = Math.max(12, (int) (radius * 16));
        for (int i = 0; i < segments; i++) {
            double a = (Math.PI * 2 * i) / segments;
            level.sendParticles(particle, center.x + Math.cos(a) * radius, center.y,
                    center.z + Math.sin(a) * radius, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /** A cloud of {@code count} particles scattered within {@code spread} of {@code center}, each
     * with an outward {@code speed} — the generic "impact happened here" puff. */
    public static void burst(@NotNull ServerLevel level, @NotNull ParticleOptions particle,
                             @NotNull Vec3 center, int count, double spread, double speed) {
        level.sendParticles(particle, center.x, center.y, center.z, count, spread, spread, spread, speed);
    }

    /** A single particle at {@code pos}, with no velocity. */
    public static void at(@NotNull ServerLevel level, @NotNull ParticleOptions particle, @NotNull Vec3 pos) {
        at(level, particle, pos, false);
    }

    /**
     * {@link #at} with the distance cut-off raised from 32 to 512 blocks when {@code longDistance} is
     * set — see the class javadoc.
     *
     * <p>Only the distance limiter is overridden, never {@code alwaysShow}: whether particles are
     * drawn at all on "Minimal" is the player's own graphics setting, and a mod effect has no business
     * overruling it.
     */
    public static void at(@NotNull ServerLevel level, @NotNull ParticleOptions particle, @NotNull Vec3 pos,
                          boolean longDistance) {
        if (!longDistance) {
            level.sendParticles(particle, pos.x, pos.y, pos.z, 1, 0.0, 0.0, 0.0, 0.0);
            return;
        }
        // 1.20.1 has no broadcast overload that takes longDistance: the broadcasting one hardcodes
        // it to false, and the one that honours it targets a single player. So the broadcast is done
        // by hand here, which is what vanilla's own broadcast overload does internally anyway. Each
        // per-player call still runs its own range check, so the 32-vs-512 cut-off is unchanged.
        for (ServerPlayer player : level.players()) {
            level.sendParticles(player, particle, true, pos.x, pos.y, pos.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /** Samples needed to cover {@code length} at {@code spacing}, at least one. */
    private static int steps(double length, double spacing) {
        return Math.max(1, (int) Math.round(length / Math.max(MIN_SPACING, spacing)));
    }
}
