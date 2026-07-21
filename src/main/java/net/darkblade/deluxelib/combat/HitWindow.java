package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.anim.BaseAnimation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * A damage window bound to a tick range of an animation. Applied to a {@link BaseAnimation} via
 * {@link #applyTo}, it registers a frame event per tick in [start, end] that sweeps an
 * {@link AttackShape} and damages whoever it catches — once per victim per swing.
 *
 * <p>Optionally the shape's aim/anchor travels across the window (interpolated sweep): the angle
 * sweeps for a slash, the forward anchor extends for a thrust, the height drops for a downward
 * slam. A fast-travelling sweep also evaluates the swept range between ticks so it never skips
 * over a target standing between two tick positions.
 *
 * <p>All state ({@code hitThisSwing}, {@code lastSweepAngle}) is per-{@code HitWindow} instance,
 * and a {@code HitWindow} is built in the entity's {@code registerAnimations()}, so it is per-entity —
 * and its frame events only ever run server-side (guaranteed by {@link BaseAnimation#tick}).
 */
public final class HitWindow {

    private final int startTick;
    private final int endTick;

    private AttackShape shape = AttackShape.sector(1.5F, 120.0F);
    private AttackAnchor anchor = AttackAnchor.of(1.5F, 0.0F, 1.0F);

    // Interpolated sweep (optional). -1 sentinels leave that axis pinned to the base anchor.
    private float sweepAngleFrom = 0.0F, sweepAngleTo = 0.0F;       // degrees, relative to body yaw
    private float sweepForwardFrom = -1.0F, sweepForwardTo = -1.0F;
    private float sweepHeightFrom = -1.0F, sweepHeightTo = -1.0F;

    private float damage = 4.0F;
    private float knockback = 0.4F;
    /** Explicit poise damage dealt to {@link Staggerable} targets. -1 = unset → the hit falls back
     * to the {@link net.darkblade.deluxelib.combat.WeaponPoise} weapon-based value. */
    private float poiseDamage = -1.0F;
    private Predicate<LivingEntity> targetFilter = t -> true;
    private BiConsumer<LivingEntity, LivingEntity> onHit = (attacker, target) -> {};

    private final Set<Integer> hitThisSwing = new HashSet<>();
    private float lastSweepAngle;

    private HitWindow(int startTick, int endTick) {
        this.startTick = startTick;
        this.endTick = endTick;
    }

    public static @NotNull HitWindow of(int startTick, int endTick) {
        return new HitWindow(startTick, endTick);
    }

    public @NotNull HitWindow shape(@NotNull AttackShape s) { this.shape = s; return this; }

    public @NotNull HitWindow anchor(float forward, float side, float height) {
        this.anchor = AttackAnchor.of(forward, side, height);
        return this;
    }

    /** Facing travels from {@code fromDegrees} to {@code toDegrees} (relative to body yaw) across
     * the window. Positive = left of the mob. */
    public @NotNull HitWindow sweepAngle(float fromDegrees, float toDegrees) {
        this.sweepAngleFrom = fromDegrees;
        this.sweepAngleTo = toDegrees;
        return this;
    }

    /** Anchor extends forward from → to (a lunging thrust). */
    public @NotNull HitWindow sweepForward(float from, float to) {
        this.sweepForwardFrom = from;
        this.sweepForwardTo = to;
        return this;
    }

    /** Anchor height travels from → to (a descending / rising strike). */
    public @NotNull HitWindow sweepHeight(float from, float to) {
        this.sweepHeightFrom = from;
        this.sweepHeightTo = to;
        return this;
    }

    public @NotNull HitWindow damage(float amount) { this.damage = amount; return this; }

    public @NotNull HitWindow knockback(float strength) { this.knockback = strength; return this; }

    /** Explicit poise damage this hit deals to {@link Staggerable} targets (mob-vs-mob stance
     * pressure), overriding the target's proportional fallback for this hit. */
    public @NotNull HitWindow poiseDamage(float amount) { this.poiseDamage = amount; return this; }

    public @NotNull HitWindow filter(@NotNull Predicate<LivingEntity> f) { this.targetFilter = f; return this; }

    public @NotNull HitWindow onHit(@NotNull BiConsumer<LivingEntity, LivingEntity> action) {
        this.onHit = action;
        return this;
    }

    /** Wires this window's reset + per-tick sweeps into {@code anim}. Returns {@code anim} for chaining. */
    public @NotNull BaseAnimation applyTo(@NotNull BaseAnimation anim) {
        anim.onStart(e -> {
            this.hitThisSwing.clear();
            this.lastSweepAngle = this.sweepAngleFrom;
        });
        for (int t = this.startTick; t <= this.endTick; t++) {
            final int tick = t;
            anim.onFrame(tick, attacker -> this.tickSweep(attacker, tick));
        }
        return anim;
    }

    private void tickSweep(@NotNull LivingEntity attacker, int tick) {
        float t = this.endTick == this.startTick ? 1.0F
                : (float) (tick - this.startTick) / (this.endTick - this.startTick);

        float angleNow = Mth.lerp(t, this.sweepAngleFrom, this.sweepAngleTo);
        AttackAnchor anchorNow = resolveAnchor(t);

        // Cover the range swept since the previous tick, in steps no wider than the shape's useful
        // width, so a fast sweep can't jump over a target standing between two tick positions.
        float traveled = Math.abs(angleNow - this.lastSweepAngle);
        int steps = Math.max(1, (int) Math.ceil(traveled / stepDegrees()));

        List<LivingEntity> hits = new ArrayList<>();
        for (int s = 1; s <= steps; s++) {
            float stepAngle = Mth.lerp((float) s / steps, this.lastSweepAngle, angleNow);
            Vec3 facing = Vec3.directionFromRotation(0.0F, attacker.getYRot() - stepAngle);
            hits.addAll(AttackHitbox.sweep(attacker, this.shape, anchorNow, facing, this.targetFilter));
        }
        this.lastSweepAngle = angleNow;

        for (LivingEntity target : hits) {
            if (!this.hitThisSwing.add(target.getId())) continue; // already hit by this swing
            // Hybrid poise: stage the explicit value so the target's damage handler uses it instead
            // of the proportional fallback, then clear it in case the hit was blocked/cancelled
            // (no damage event) so it can't leak onto a later hit.
            Staggerable staggerable = (this.poiseDamage >= 0.0F && target instanceof Staggerable s) ? s : null;
            if (staggerable != null) {
                staggerable.poise().stagePoise(this.poiseDamage);
            }
            target.hurt(attacker.damageSources().mobAttack(attacker), this.damage);
            if (staggerable != null) {
                staggerable.poise().clearStagedPoise();
            }
            applyDirectionalKnockback(attacker, target);
            this.onHit.accept(attacker, target);
        }
    }

    private @NotNull AttackAnchor resolveAnchor(float t) {
        float fwd = this.sweepForwardFrom >= 0
                ? Mth.lerp(t, this.sweepForwardFrom, this.sweepForwardTo) : this.anchor.forward();
        float h = this.sweepHeightFrom >= 0
                ? Mth.lerp(t, this.sweepHeightFrom, this.sweepHeightTo) : this.anchor.height();
        return AttackAnchor.of(fwd, this.anchor.side(), h);
    }

    /** Max angular step between evaluations — half a sector's arc is gap-free; a fixed 20° for
     * shapes without an arc. */
    private float stepDegrees() {
        return this.shape instanceof AttackShape.Sector s ? Math.max(10.0F, s.arcDegrees() / 2.0F) : 20.0F;
    }

    private void applyDirectionalKnockback(@NotNull LivingEntity attacker, @NotNull LivingEntity target) {
        if (this.knockback <= 0.0F) return;
        Vec3 dir = target.position().subtract(attacker.position());
        target.knockback(this.knockback, -dir.x, -dir.z);
    }
}
