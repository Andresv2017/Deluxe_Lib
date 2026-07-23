package net.darkblade.deluxelib.entity.ai.rotation;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.player.Player;

/**
 * Smooth, damped body rotation. Prevents instant snapping when mobs change direction.
 * Adapted from Naturalist (starfish-studios).
 */
public class SmoothBodyRotationControl<E extends Mob> extends BodyRotationControl {
    /** 0–1: fraction of remaining angle applied per tick while moving. */
    public float bodyLagMoving = 0.36F;
    /** 0–1: fraction of remaining angle applied per tick while standing. */
    public float bodyLagStill  = 0.08F;
    /** Hard cap in degrees per tick regardless of lag factor. */
    public float bodyMax       = 30.0F;

    private final E entity;

    public SmoothBodyRotationControl(E entity) {
        super(entity);
        this.entity = entity;
    }

    @Override
    public void clientTick() {
        // Steered ride: while a player controls this mount its yRot is driven straight from the
        // rider's view every tick, so the rendered body must track that with NO damping. Any lag
        // here opens a growing head-to-body gap, and vanilla clamps a rider's head to ±85° of the
        // mount's yBodyRot (LivingEntityRenderer) — so the lagged body makes the RIDER's head
        // saturate at the clamp and snap back as the body catches up (the "head blip"). Lock body
        // and head straight to yRot and skip the smoothing. (A riderless mount, or an untamed one
        // being ridden without control, has no controlling passenger and keeps the smooth follow.)
        if (entity.isVehicle() && entity.getControllingPassenger() instanceof Player) {
            entity.yBodyRot = entity.getYRot();
            entity.yHeadRot = entity.getYRot();
            return;
        }
        if (isMoving()) {
            entity.yBodyRot = follow(entity.yBodyRot, entity.getYRot(),
                    Mth.wrapDegrees(entity.getYRot() - entity.yRotO), bodyLagMoving);
            entity.yHeadRot = Mth.rotateIfNecessary(entity.yHeadRot, entity.yBodyRot, entity.getMaxHeadYRot());
        } else {
            entity.yBodyRot = follow(entity.yBodyRot, entity.yHeadRot,
                    Mth.wrapDegrees(entity.yHeadRot - entity.yHeadRotO), bodyLagStill);
        }
    }

    /** Damped follow with two guards a plain shortest-path lerp lacks:
     *
     *  <p><b>Direction continuity.</b> When the target angle sweeps fast (combat steering outruns
     *  the damped follow), the gap can pass 120–180°, where "shortest path" is nearly arbitrary
     *  and frequently OPPOSITE to the way the target is actually rotating — the body then spins
     *  the wrong way round through a fast 180. Past 120° of gap, follow the target's own
     *  direction of rotation instead of the nominal short side.
     *
     *  <p><b>Catch-up cap.</b> The per-tick step cap must exceed the target's own angular speed,
     *  or during a sustained fast turn the gap only ever grows. Raising the cap (instead of
     *  hard-clamping the gap) keeps every frame rate-limited — no snap, ever. */
    private float follow(float current, float target, float targetVel, float factor) {
        float diff = Mth.degreesDifference(current, target);
        if (Math.abs(diff) > 120.0F && Math.abs(targetVel) > 0.25F
                && Math.signum(diff) != Math.signum(targetVel)) {
            diff -= Math.copySign(360.0F, diff);
        }
        float maxStep = Math.max(bodyMax, Math.abs(targetVel) + 5.0F);
        return current + Mth.clamp(diff * factor, -maxStep, maxStep);
    }

    private boolean isMoving() {
        double dx = entity.getX() - entity.xo;
        double dz = entity.getZ() - entity.zo;
        // Threshold raised well above vanilla's bare "any motion" detector (2.5E-7) — that's too
        // sensitive for picking which rotation source to follow, and sub-pixel physics settling
        // (ground snapping, collision micro-corrections) was flipping it every other tick, making
        // the body alternate between chasing yRot and yHeadRot — visible as constant trembling.
        return dx * dx + dz * dz > 1.0E-3;
    }
}
