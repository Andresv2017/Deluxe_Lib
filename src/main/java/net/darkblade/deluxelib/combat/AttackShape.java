package net.darkblade.deluxelib.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * A parametric hit volume, relative to the entity — never reads the model (server-side).
 * {@link Sector} for sweeps, {@link Capsule} for thrusts, {@link Sphere} for slams, {@link Box} for
 * strictly-frontal hits, {@link Beam} for ranged rays. Each provides a cheap {@link #broadRadius()}
 * for the AABB broad-phase and an exact {@link #contains} narrow-phase test. All tests add half the
 * target's width so wide targets are hit by their real size, not their centre point.
 *
 * <p><b>2D vs 3D.</b> {@link Sector}, {@link Capsule} and {@link Box} are deliberately horizontal:
 * {@code facing} is flattened to the XZ plane and the Y axis is ignored entirely (a ground mob's
 * swing reaches whatever is in front of it, at any height its hitbox spans). {@link Sphere},
 * {@link Beam} and {@link Box3D} are the genuinely 3D shapes. {@code Beam} is a thin ray for
 * anything aimed with pitch (a flying mob's ranged attack); {@link Box3D} is the melee counterpart
 * — a real cuboid for a flying mob's own bite/swing, where flattening the facing would let a
 * target directly above or below during a dive fall outside the (near-zero-length) horizontal
 * forward projection.
 */
public sealed interface AttackShape permits AttackShape.Sector, AttackShape.Capsule, AttackShape.Sphere, AttackShape.Box, AttackShape.Box3D, AttackShape.Beam {

    /** Max reach of the shape — sizes the broad-phase AABB. */
    float broadRadius();

    /** Exact test: is {@code target} inside the shape, given the strike's {@code origin} and
     * {@code facing}? Melee shapes use only the horizontal part of {@code facing}; {@link Beam}
     * uses it in full 3D. */
    boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target);

    static @NotNull AttackShape sector(float radius, float arcDegrees) { return new Sector(radius, arcDegrees); }

    static @NotNull AttackShape capsule(float length, float radius) { return new Capsule(length, radius); }

    static @NotNull AttackShape sphere(float radius) { return new Sphere(radius); }

    static @NotNull AttackShape box(float length, float halfWidth) { return new Box(length, halfWidth); }

    /** The 3D counterpart to {@link #box} — pair it with a full 3D {@code facing} (e.g.
     * {@link HitWindow#aimAlongLook()}) and {@link AttackAnchor#look} so a flying mob's bite tests
     * a real cuboid in front of its beak instead of an XZ-flattened one. */
    static @NotNull AttackShape box3d(float length, float halfWidth, float halfHeight) {
        return new Box3D(length, halfWidth, halfHeight);
    }

    static @NotNull AttackShape beam(float length, float radius) { return new Beam(length, radius); }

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

    /**
     * A real cuboid (origin → origin + facing·length, {@code halfWidth} either side, {@code
     * halfHeight} above/below) tested against {@code facing} in full 3D, unflattened — the melee
     * counterpart to {@link Beam}. {@link Box} silently drops the vertical axis, which is fine for a
     * ground swing but wrong for a flying mob's bite: mid-dive, the target sits mostly ABOVE or
     * BELOW the attacker, so the XZ-flattened forward projection {@link Box} computes shrinks toward
     * zero exactly when the strike should land. This tests the target's offset against the strike's
     * own 3D forward/right/up basis instead.
     */
    record Box3D(float length, float halfWidth, float halfHeight) implements AttackShape {
        private static final Vec3 WORLD_UP = new Vec3(0.0, 1.0, 0.0);

        @Override
        public float broadRadius() {
            return (float) Math.sqrt(this.length * this.length + this.halfWidth * this.halfWidth
                    + this.halfHeight * this.halfHeight);
        }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            Vec3 forward = normalizedOrForward(facing);
            Vec3 right = rightOf(forward);
            Vec3 up = forward.cross(right).normalize();
            Vec3 to = target.position().add(0.0, target.getBbHeight() / 2.0, 0.0).subtract(origin);
            double fwd = to.dot(forward);
            double side = to.dot(right);
            double vert = to.dot(up);
            double halfExtra = target.getBbWidth() / 2.0;
            return fwd >= -halfExtra && fwd <= this.length + halfExtra
                    && Math.abs(side) <= this.halfWidth + halfExtra
                    && Math.abs(vert) <= this.halfHeight + halfExtra;
        }

        /** The strike's own right axis, given its 3D forward — used by both {@link #contains} and
         * the debug wireframe so the two never draw a different box than the one actually tested. */
        static @NotNull Vec3 rightOf(@NotNull Vec3 forward) {
            // Near-vertical forward (a mob biting straight up or down) degenerates world-up × forward
            // toward zero; fall back to a fixed horizontal right so the basis never collapses.
            return Math.abs(forward.y) > 0.999 ? new Vec3(1.0, 0.0, 0.0) : WORLD_UP.cross(forward).normalize();
        }

        static @NotNull Vec3 normalizedOrForward(@NotNull Vec3 facing) {
            return facing.lengthSqr() > 1.0E-8 ? facing.normalize() : new Vec3(0.0, 0.0, 1.0);
        }
    }

    /**
     * A true 3D segment (origin → origin + facing·length) with a radius — the ranged counterpart to
     * {@link Capsule}, which is the same maths with the aim flattened to horizontal. Use this for
     * anything fired along a full 3D aim: a sonic ray, a breath attack, a beam from a flying mob.
     *
     * <p>Pair it with {@link AttackAnchor#look} (origin at the eyes, forward along the 3D look) and
     * {@link HitWindow#aimAlongLook()} so the shape, its origin and its aim all agree; and with
     * {@link HitWindow#clipToBlocks()} so the ray stops at terrain instead of reaching through it.
     */
    record Beam(float length, float radius) implements AttackShape {
        @Override
        public float broadRadius() { return this.length + this.radius; }

        @Override
        public boolean contains(@NotNull Vec3 origin, @NotNull Vec3 facing, @NotNull LivingEntity target) {
            // NOT flattened to XZ — that is the whole point of this shape.
            Vec3 seg = facing.normalize().scale(this.length);
            double segLenSq = seg.lengthSqr();
            Vec3 center = target.position().add(0.0, target.getBbHeight() / 2.0, 0.0);
            double eff = this.radius + target.getBbWidth() / 2.0;
            if (segLenSq < 1.0E-8) {
                return center.distanceToSqr(origin) <= eff * eff;
            }
            double t = Mth.clamp(center.subtract(origin).dot(seg) / segLenSq, 0.0, 1.0);
            Vec3 closest = origin.add(seg.scale(t));
            return center.distanceToSqr(closest) <= eff * eff;
        }

        /** The same beam cut short — how {@link HitWindow#clipToBlocks()} stops a ray at terrain. */
        public @NotNull Beam withLength(float newLength) {
            return new Beam(Math.max(0.0F, newLength), this.radius);
        }
    }
}
