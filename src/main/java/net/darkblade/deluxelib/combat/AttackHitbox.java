package net.darkblade.deluxelib.combat;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Server-side sweep that materialises "where the hit is" this tick and returns the entities inside
 * it — the caller decides damage, knockback, effects (reusable for non-damaging strikes too).
 *
 * <p>Two-stage collision: an AABB sized by the shape's {@link AttackShape#broadRadius()} collects
 * candidates cheaply (Minecraft indexes entities by AABB), then the exact {@link AttackShape#contains}
 * filters them. Works without any bone data because server and client share the animation's tick
 * clock, so the hitbox stays in sync with the visual.
 */
public final class AttackHitbox {

    /** Library-wide toggle. When on, every sweep draws its active shape with particles. */
    private static boolean debugHitboxes = false;

    private AttackHitbox() {}

    public static void toggleDebug() { debugHitboxes = !debugHitboxes; }

    public static void setDebug(boolean on) { debugHitboxes = on; }

    public static boolean isDebugEnabled() { return debugHitboxes; }

    /**
     * @param facing horizontal aim of the shape this tick — passed in (not always the mob's look)
     *               so the interpolated sweep in {@link HitWindow} can rotate it tick by tick.
     */
    public static @NotNull List<LivingEntity> sweep(@NotNull LivingEntity attacker,
                                                    @NotNull AttackShape shape,
                                                    @NotNull AttackAnchor anchor,
                                                    @NotNull Vec3 facing,
                                                    @NotNull Predicate<LivingEntity> targetFilter) {
        Vec3 origin = anchor.resolve(attacker);
        AABB box = new AABB(origin, origin).inflate(shape.broadRadius() + 1.0);
        List<LivingEntity> hits = new ArrayList<>();
        for (LivingEntity target : attacker.level().getEntitiesOfClass(LivingEntity.class, box,
                t -> t != attacker && t.isAlive() && targetFilter.test(t))) {
            if (shape.contains(origin, facing, target)) {
                hits.add(target);
            }
        }
        if (debugHitboxes && attacker.level() instanceof ServerLevel serverLevel) {
            drawDebug(serverLevel, origin, facing, shape, !hits.isEmpty());
        }
        return hits;
    }

    // -----------------------------------------------------------------------
    // Debug drawing — green when this tick connected, flame when it swept empty.
    // -----------------------------------------------------------------------
    private static void drawDebug(@NotNull ServerLevel level, @NotNull Vec3 origin, @NotNull Vec3 facing,
                                  @NotNull AttackShape shape, boolean hit) {
        ParticleOptions p = hit ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.FLAME;
        if (shape instanceof AttackShape.Sphere s) {
            ring(level, p, origin, s.radius());
        } else if (shape instanceof AttackShape.Sector s) {
            // Draw the actual wedge, not the full circle: the two radial edges (END_ROD) PLUS the
            // curved arc that closes them at the radius (hit-colour), so the 120° boundary is
            // unmistakable — anything outside that closed shape is a miss.
            sectorOutline(level, p, origin, facing, s.radius(), s.arcDegrees());
        } else if (shape instanceof AttackShape.Capsule c) {
            Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
            Vec3 end = origin.add(f.scale(c.length()));
            line(level, p, origin, end);
            ring(level, p, origin, c.radius());
            ring(level, p, end, c.radius());
        } else if (shape instanceof AttackShape.Box b) {
            boxOutline(level, p, origin, facing, b.length(), b.halfWidth());
        }
    }

    /** Draws the closed rectangle: near edge, two side edges, far edge — the box's actual
     * boundary, same idea as {@link #sectorOutline}. */
    private static void boxOutline(@NotNull ServerLevel level, @NotNull ParticleOptions p, @NotNull Vec3 origin,
                                   @NotNull Vec3 facing, float length, float halfWidth) {
        Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
        Vec3 right = new Vec3(-f.z, 0.0, f.x);

        Vec3 nearLeft = origin.add(right.scale(-halfWidth));
        Vec3 nearRight = origin.add(right.scale(halfWidth));
        Vec3 farLeft = nearLeft.add(f.scale(length));
        Vec3 farRight = nearRight.add(f.scale(length));

        line(level, p, nearLeft, nearRight);
        line(level, p, nearRight, farRight);
        line(level, p, farRight, farLeft);
        line(level, p, farLeft, nearLeft);
    }

    private static void ring(@NotNull ServerLevel level, @NotNull ParticleOptions p, @NotNull Vec3 center, float radius) {
        int segments = Math.max(12, (int) (radius * 16));
        for (int i = 0; i < segments; i++) {
            double a = (Math.PI * 2 * i) / segments;
            level.sendParticles(p, center.x + Math.cos(a) * radius, center.y, center.z + Math.sin(a) * radius,
                    1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /** Draws the closed wedge: two straight radial edges plus the curved arc joining their tips. */
    private static void sectorOutline(@NotNull ServerLevel level, @NotNull ParticleOptions arcParticle,
                                      @NotNull Vec3 origin, @NotNull Vec3 facing, float radius, float arcDegrees) {
        Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
        float half = arcDegrees / 2.0F;

        // Straight radial edges from the origin out to the arc.
        for (float sign : new float[]{-1.0F, 1.0F}) {
            Vec3 edge = f.yRot((float) Math.toRadians(half * sign));
            for (float d = 0.5F; d <= radius; d += 0.5F) {
                Vec3 pt = origin.add(edge.scale(d));
                level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }

        // Curved arc closing the two edges at the radius, sampled every ~8° so the boundary reads
        // as a continuous edge rather than the full circle.
        int steps = Math.max(2, (int) (arcDegrees / 8.0F));
        for (int i = 0; i <= steps; i++) {
            float deg = -half + (arcDegrees * i) / steps;
            Vec3 pt = origin.add(f.yRot((float) Math.toRadians(deg)).scale(radius));
            level.sendParticles(arcParticle, pt.x, pt.y, pt.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    private static void line(@NotNull ServerLevel level, @NotNull ParticleOptions p, @NotNull Vec3 a, @NotNull Vec3 b) {
        double len = a.distanceTo(b);
        int steps = Math.max(2, (int) (len * 4));
        for (int i = 0; i <= steps; i++) {
            Vec3 pt = a.lerp(b, (double) i / steps);
            level.sendParticles(p, pt.x, pt.y, pt.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }
}
