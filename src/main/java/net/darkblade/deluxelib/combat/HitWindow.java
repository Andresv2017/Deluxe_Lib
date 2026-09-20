package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.anim.BaseAnimation;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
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
 * <p>Ranged variants share the same machinery: {@link #aimAlongLook()} replaces the flattened
 * body-yaw aim with the attacker's real 3D look, {@link AttackShape.Beam} gives it a ray to test,
 * {@link #clipToBlocks()} stops that ray at terrain, {@link #damageSource} picks what it hurts with,
 * and {@link #onSweep} hands the resolved geometry to whatever draws it.
 *
 * <p>All state ({@code hitThisSwing}, {@code lastSweepAngle}) is per-{@code HitWindow} instance,
 * and a {@code HitWindow} is built in the entity's {@code registerAnimations()}, so it is per-entity —
 * and its frame events only ever run server-side (guaranteed by {@link BaseAnimation#tick}).
 */
public final class HitWindow {

    /**
     * Notified once per window tick with the geometry that was actually tested, whether or not it
     * caught anything — so effects can draw exactly the hitbox that was evaluated instead of
     * recomputing (and drifting from) it. {@code shape} is the shape as tested this tick, which for a
     * {@link AttackShape.Beam} under {@link #clipToBlocks()} is already shortened to the wall.
     */
    @FunctionalInterface
    public interface SweepAction {
        void accept(@NotNull LivingEntity attacker, @NotNull Vec3 origin, @NotNull Vec3 facing,
                    @NotNull AttackShape shape, @NotNull List<LivingEntity> hits);
    }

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
    private SweepAction onSweep = (attacker, origin, facing, shape, hits) -> {};
    /** What the hit actually hurts with. Defaults to a plain mob attack by the attacker. */
    private Function<LivingEntity, DamageSource> damageSource = e -> e.damageSources().mobAttack(e);
    /** Overrides the body-yaw aim when set — see {@link #facing} / {@link #aimAlongLook()}. */
    private @Nullable Function<LivingEntity, Vec3> facingProvider;
    /** See {@link #clipToBlocks()}. */
    private boolean clipToBlocks;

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

    /** Anchor in an explicit space — pass {@link AttackAnchor#look} for a 3D, eye-origin strike. */
    public @NotNull HitWindow anchor(@NotNull AttackAnchor a) { this.anchor = a; return this; }

    /**
     * Supplies the aim directly instead of deriving it from the body yaw. Set this and the angular
     * {@link #sweepAngle} stepping is skipped — the provider IS the aim, evaluated once per window
     * tick — so a shape aimed by a moving camera still tracks it tick by tick.
     */
    public @NotNull HitWindow facing(@NotNull Function<LivingEntity, Vec3> provider) {
        this.facingProvider = provider;
        return this;
    }

    /**
     * Aim along the attacker's full 3D look vector (pitch included) rather than its flattened body
     * yaw — what a ranged {@link AttackShape.Beam} out of a flying mob needs.
     *
     * <p><b>Gotcha, confirmed the hard way:</b> this trusts {@code entity.getXRot()}/{@code getYRot()}
     * (what {@code getViewVector} reads), and vanilla's DEFAULT {@code LookControl.tick()} — run every
     * tick from {@code Mob.aiStep()}, right after the goal selector — resets {@code xRot} back toward
     * 0 whenever nothing has actively called {@code lookAt(...)} that tick. A goal that writes
     * {@code setXRot(pitch)} directly (the natural way to drive a piloted/possessed mob's aim) gets
     * fought and undone by that reset before the next frame reads it, so the beam ends up firing level
     * regardless of the real pitch — exactly what happened on the owl's sonic screech. If the entity's
     * look control isn't demonstrably left alone (a flying-mob subclass that disables the reset, or one
     * with no goal ever setting {@code xRot}), prefer {@link #facing} with the raw pitch/yaw the mob's
     * own AI or pilot input already tracks — the same values driving its movement — so aim and attack
     * can never disagree.
     */
    public @NotNull HitWindow aimAlongLook() {
        return this.facing(e -> e.getViewVector(1.0F));
    }

    /**
     * Stops a {@link AttackShape.Beam} at the first block face the ray crosses, so the hit can't
     * reach through terrain. The shortened beam is what gets tested AND what {@link #onSweep} is
     * handed, so the effect drawing it ends at the wall too. No effect on other shapes (a melee
     * sweep of 2 blocks doesn't need it, and paying for a raycast per tick would be waste).
     */
    public @NotNull HitWindow clipToBlocks() {
        this.clipToBlocks = true;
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

    /** Per-window-tick hook carrying the resolved geometry — see {@link SweepAction}. Unlike
     * {@link #onHit} it fires even when the sweep caught nothing, which is what an attack whose
     * visual IS the attack (a beam) needs. */
    public @NotNull HitWindow onSweep(@NotNull SweepAction action) {
        this.onSweep = action;
        return this;
    }

    /** What this hit hurts with — e.g. {@code e -> e.damageSources().sonicBoom(e)}. Defaults to
     * {@code mobAttack(attacker)}. The function receives the attacker, so it can also credit someone
     * else (an owner, a summoner) by building the source around them instead. */
    public @NotNull HitWindow damageSource(@NotNull Function<LivingEntity, DamageSource> source) {
        this.damageSource = source;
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

        AttackAnchor anchorNow = resolveAnchor(t);
        Vec3 origin = anchorNow.resolve(attacker);

        // One entry when the aim is supplied (no angular sweep to interpolate); otherwise the yaw-based
        // steps covering the range travelled since the previous tick.
        List<Vec3> facings = resolveFacings(attacker, t);
        AttackShape shapeNow = this.shape;
        Vec3 lastFacing = facings.get(facings.size() - 1);

        List<LivingEntity> hits = new ArrayList<>();
        for (Vec3 facing : facings) {
            shapeNow = clippedShape(attacker, origin, facing);
            hits.addAll(AttackHitbox.sweep(attacker, shapeNow, anchorNow, facing, this.targetFilter));
        }

        // Before damage, and regardless of whether anything was caught: the sweep's own feedback
        // (particles, sound) describes the strike, not its victims. Reports the last step's geometry —
        // for a supplied aim there is exactly one.
        this.onSweep.accept(attacker, origin, lastFacing, shapeNow, Collections.unmodifiableList(hits));

        for (LivingEntity target : hits) {
            if (!this.hitThisSwing.add(target.getId())) continue; // already hit by this swing
            // Hybrid poise: stage the explicit value so the target's damage handler uses it instead
            // of the proportional fallback, then clear it in case the hit was blocked/cancelled
            // (no damage event) so it can't leak onto a later hit.
            Staggerable staggerable = (this.poiseDamage >= 0.0F && target instanceof Staggerable s) ? s : null;
            if (staggerable != null) {
                staggerable.poise().stagePoise(this.poiseDamage);
            }
            target.hurt(this.damageSource.apply(attacker), this.damage);
            if (staggerable != null) {
                staggerable.poise().clearStagedPoise();
            }
            applyDirectionalKnockback(attacker, target);
            this.onHit.accept(attacker, target);
        }
    }

    /** The aim(s) to test this tick. A supplied {@link #facingProvider} is authoritative and used
     * as-is; otherwise the sweep is subdivided so a fast rotation can't jump over a target standing
     * between two tick positions (steps no wider than the shape's useful width). Built on
     * {@link AttackAnchor#bodyYaw} so the damaging arc and the drawn arc are the same one. */
    private @NotNull List<Vec3> resolveFacings(@NotNull LivingEntity attacker, float t) {
        if (this.facingProvider != null) {
            return List.of(this.facingProvider.apply(attacker));
        }
        float angleNow = Mth.lerp(t, this.sweepAngleFrom, this.sweepAngleTo);
        float traveled = Math.abs(angleNow - this.lastSweepAngle);
        int steps = Math.max(1, (int) Math.ceil(traveled / stepDegrees()));
        List<Vec3> facings = new ArrayList<>(steps);
        for (int s = 1; s <= steps; s++) {
            float stepAngle = Mth.lerp((float) s / steps, this.lastSweepAngle, angleNow);
            facings.add(Vec3.directionFromRotation(0.0F, AttackAnchor.bodyYaw(attacker) - stepAngle));
        }
        this.lastSweepAngle = angleNow;
        return facings;
    }

    /** Shortens a {@link AttackShape.Beam} at the first block the ray crosses when
     * {@link #clipToBlocks()} is on. Everything else passes through untouched. */
    private @NotNull AttackShape clippedShape(@NotNull LivingEntity attacker, @NotNull Vec3 origin, @NotNull Vec3 facing) {
        if (!this.clipToBlocks || !(this.shape instanceof AttackShape.Beam beam)) {
            return this.shape;
        }
        Vec3 dir = facing.normalize();
        if (dir.lengthSqr() < 1.0E-8) {
            return beam;
        }
        Vec3 end = origin.add(dir.scale(beam.length()));
        HitResult hit = attacker.level().clip(new ClipContext(
                origin, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, attacker));
        if (hit.getType() == HitResult.Type.MISS) {
            return beam;
        }
        return beam.withLength((float) origin.distanceTo(hit.getLocation()));
    }

    private @NotNull AttackAnchor resolveAnchor(float t) {
        float fwd = this.sweepForwardFrom >= 0
                ? Mth.lerp(t, this.sweepForwardFrom, this.sweepForwardTo) : this.anchor.forward();
        float h = this.sweepHeightFrom >= 0
                ? Mth.lerp(t, this.sweepHeightFrom, this.sweepHeightTo) : this.anchor.height();
        return this.anchor.withForward(fwd).withHeight(h);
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
