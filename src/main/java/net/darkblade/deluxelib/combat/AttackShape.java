package net.darkblade.deluxelib.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * A parametric melee hit volume, relative to the entity — never reads the model (server-side).
 * Three shapes cover souls-like melee: {@link Sector} for sweeps, {@link Capsule} for thrusts,
 * {@link Sphere} for slams. Each provides a cheap {@link #broadRadius()} for the AABB broad-phase
 * and an exact {@link #contains} narrow-phase test. All tests add half the target's width so wide
 * targets are hit by their real size, not their centre point.
 */
public sealed interface AttackShape permits AttackShape.Sector, AttackShape.Capsule, AttackShape.Sphere, AttackShape.Box {

    /** Max reach of the shape — sizes the broad-phase AABB. */
    float broadRadius();

    /** Exact test: is {@code target} inside the shape, given the strike's {@code origin} and
     * horizontal {@code facing}? */
    boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target);

    static @NotNull AttackShape sector(float radius, float arcDegrees) { return new Sector(radius, arcDegrees); }

    static @NotNull AttackShape capsule(float length, float radius) { return new Capsule(length, radius); }

    static @NotNull AttackShape sphere(float radius) { return new Sphere(radius); }

    static @NotNull AttackShape box(float length, float halfWidth) { return new Box(length, halfWidth); }

    /** Wedge (radius + horizontal arc). For horizontal slashes — a hachazo hits equally wide near
     * and far, which a real cone doesn't. */
    record Sector(float radius, float arcDegrees) implements AttackShape {
        @Override
        public float broadRadius() { return this.radius; }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            Vec3 to = target.position().subtract(origin);
            double horizSq = to.x * to.x + to.z * to.z;
            double reach = this.radius + target.getBbWidth() / 2.0;
            if (horizSq > reach * reach) return false;
            if (horizSq < 1.0E-4) return true; // on top of the origin
            Vec3 dir = new Vec3(to.x, 0.0, to.z).normalize();
            Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(f.dot(dir), -1.0, 1.0)));
            return angle <= this.arcDegrees / 2.0;
        }
    }

    /** Segment (origin → origin + facing·length) with a radius. For thrusts — the shape most real
     * souls bosses use for weapon hits. */
    record Capsule(float length, float radius) implements AttackShape {
        @Override
        public float broadRadius() { return this.length + this.radius; }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
            Vec3 seg = f.scale(this.length);
            Vec3 center = target.position().add(0.0, target.getBbHeight() / 2.0, 0.0);
            double t = Mth.clamp(center.subtract(origin).dot(seg) / seg.lengthSqr(), 0.0, 1.0);
            Vec3 closest = origin.add(seg.scale(t));
            double eff = this.radius + target.getBbWidth() / 2.0;
            return center.distanceToSqr(closest) <= eff * eff;
        }
    }

    /** Radius only, no arc. For slams and ground impacts. */
    record Sphere(float radius) implements AttackShape {
        @Override
        public float broadRadius() { return this.radius; }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            Vec3 center = target.position().add(0.0, target.getBbHeight() / 2.0, 0.0);
            double eff = this.radius + target.getBbWidth() / 2.0;
            return center.distanceToSqr(origin) <= eff * eff;
        }
    }

    /** Rectangular box (origin → origin + facing·length, {@code halfWidth} either side) — a flat
     * front-facing hitbox instead of a cone. Unlike {@link Sector}, side/behind targets are never
     * caught no matter how close, which is the point: a wide {@code arcDegrees} sector lets a
     * target standing beside or slightly behind the attacker still get hit (souls-like "sweep"
     * feel), whereas this only ever catches what's actually in front. */
    record Box(float length, float halfWidth) implements AttackShape {
        @Override
        public float broadRadius() { return (float) Math.sqrt(this.length * this.length + this.halfWidth * this.halfWidth); }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            Vec3 f = new Vec3(facing.x, 0.0, facing.z).normalize();
            Vec3 right = new Vec3(-f.z, 0.0, f.x);
            Vec3 to = target.position().subtract(origin);
            double forward = to.x * f.x + to.z * f.z;
            double side = to.x * right.x + to.z * right.z;
            double halfExtra = target.getBbWidth() / 2.0;
            return forward >= -halfExtra && forward <= this.length + halfExtra
                    && Math.abs(side) <= this.halfWidth + halfExtra;
        }
    }
}
