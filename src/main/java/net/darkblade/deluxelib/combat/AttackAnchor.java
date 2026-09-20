package net.darkblade.deluxelib.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * A hit's origin as a full offset in the mob's local space (forward / side / height), rotated
 * into world space — so the strike is born where the weapon visually is (a giant's axe hangs off its
 * right hand) without reading any bone. Tune it with the particle debug
 * ({@link AttackHitbox#toggleDebug()}) while watching the animation.
 *
 * <p>Two spaces, picked by which factory you use:
 * <ul>
 *   <li>{@link #of} — {@link Space#BODY_YAW}: offsets from the mob's <em>feet</em>, rotated by the
 *       body yaw only. Pitch is ignored. This is what every melee attack wants.</li>
 *   <li>{@link #look} — {@link Space#LOOK_3D}: offsets from the mob's <em>eyes</em>, with
 *       {@code forward} running along the full 3D look vector. For anything aimed with pitch (a
 *       beam out of a flying mob's beak).</li>
 * </ul>
 */
public record AttackAnchor(float forward, float side, float height, @NotNull Space space) {

    /** Which frame {@code forward}/{@code side}/{@code height} are measured in — see the class doc. */
    public enum Space {
        /** Feet origin, yaw-only rotation (pitch ignored). */
        BODY_YAW,
        /** Eye origin, {@code forward} along the full 3D look vector. */
        LOOK_3D
    }

    /** Back-compat constructor: three floats means {@link Space#BODY_YAW}, as before this space
     * existed. */
    public AttackAnchor(float forward, float side, float height) {
        this(forward, side, height, Space.BODY_YAW);
    }

    /** Body-space anchor: offsets from the feet, rotated by the body yaw. Pitch is ignored. */
    public static @NotNull AttackAnchor of(float forward, float side, float height) {
        return new AttackAnchor(forward, side, height, Space.BODY_YAW);
    }

    /**
     * Look-space anchor: origin at the eyes, {@code forward} along the mob's full 3D look vector.
     * {@code side} still runs along the horizontal left/right axis and {@code height} along world Y
     * — deliberately, not along a rolled camera basis: those two stay intuitive to tune and never
     * degenerate when the mob looks straight up or down.
     */
    public static @NotNull AttackAnchor look(float forward, float side, float height) {
        return new AttackAnchor(forward, side, height, Space.LOOK_3D);
    }

    /**
     * Resolves the world-space origin for whichever {@link Space} this anchor is in.
     * {@code side > 0} = left of the mob, {@code side < 0} = right.
     *
     * <p><b>The lateral sign is still unconfirmed.</b> Phase 2a put both mobs in game and their hits
     * land where the animation points, but that only settles the facing (see {@link #bodyYaw}), not
     * this axis: all four of the minotaur's anchors are centred, and the athenian's single off-axis
     * one sits 0.4 out inside a capsule of radius 0.5, so a flipped sign would still clip a target
     * standing square in front. Confirm it with {@code /deluxelib debug hitboxes} on a mob whose
     * offset exceeds its own hit radius.</p>
     */
    public @NotNull Vec3 resolve(@NotNull LivingEntity entity) {
        return this.space == Space.LOOK_3D ? resolveLook(entity) : resolveBody(entity);
    }

    /**
     * The yaw a body-space strike is built on: {@code yBodyRot}, the same one the renderer orients
     * the model with — never {@code getYRot()}.
     *
     * <p>For a mob these are different fields. {@code getYRot()} is only written by the
     * {@code MoveControl}, so a mob that stops walking and then attacks keeps it frozen at its last
     * walking direction while its model squares up to the target: the animation faces the victim
     * and the damage sweeps elsewhere. Shared with {@link HitWindow} so origin and facing can never
     * disagree.</p>
     *
     * <p>Confirmed in game in phase 2a: the minotaur's anchors reach 1.4–2.5 blocks straight ahead,
     * so a stale {@code getYRot()} would have sent them off at whatever angle it last walked in.
     * They land.</p>
     */
    public static float bodyYaw(@NotNull LivingEntity entity) {
        return entity.yBodyRot;
    }

    private @NotNull Vec3 resolveBody(@NotNull LivingEntity entity) {
        float yaw = bodyYaw(entity);
        Vec3 fwd = Vec3.directionFromRotation(0.0F, yaw);
        Vec3 left = Vec3.directionFromRotation(0.0F, yaw - 90.0F);
        return entity.position()
                .add(fwd.scale(this.forward))
                .add(left.scale(this.side))
                .add(0.0, this.height, 0.0);
    }

    private @NotNull Vec3 resolveLook(@NotNull LivingEntity entity) {
        Vec3 look = entity.getViewVector(1.0F);
        Vec3 left = Vec3.directionFromRotation(0.0F, entity.yHeadRot - 90.0F);
        return entity.getEyePosition()
                .add(look.scale(this.forward))
                .add(left.scale(this.side))
                .add(0.0, this.height, 0.0);
    }

    /** Copy of this anchor with a different {@code forward}, keeping its space — used by
     * {@link HitWindow}'s interpolated sweeps. */
    public @NotNull AttackAnchor withForward(float newForward) {
        return new AttackAnchor(newForward, this.side, this.height, this.space);
    }

    /** Copy of this anchor with a different {@code height}, keeping its space. */
    public @NotNull AttackAnchor withHeight(float newHeight) {
        return new AttackAnchor(this.forward, this.side, newHeight, this.space);
    }
}
