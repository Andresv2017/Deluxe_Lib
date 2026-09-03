package net.darkblade.deluxelib.entity.ai.rotation;

import net.darkblade.deluxelib.debug.MotionProbe;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.player.Player;

/**
 * Smooth, damped body rotation. Prevents instant snapping when mobs change direction.
 * Adapted from Naturalist (starfish-studios).
 *
 * <p>While moving OR steering, the body follows the travel heading (yRot). Translation alone is
 * not the right test: a mob pivoting on the spot — a move control turning it toward a new leg, a
 * combat control facing a target — is changing the heading its body is supposed to express, and
 * treating that as "standing" hands the body over to the head instead, so the mob turns its
 * steering one way while its body drifts after wherever it happens to be looking. Any yaw rate at
 * all counts as steering. While genuinely idle, the body follows the
 * head — but only once the head has HELD STILL for {@link #headSettleTicks} (see
 * {@link #headSettleTolerance}). Chasing a head that is still sweeping is what makes a mob that
 * has just stopped drift its whole body round for a second and a half instead of turning: the
 * look control moves the head faster than the damped follow closes on it, so the body spends the
 * whole sweep trailing a target that keeps running away. Waiting for the head to settle turns the
 * same rotation into one deliberate movement — the animal looks, then turns to face what it is
 * looking at. The gate also makes the follow immune to a brief dip below the movement threshold
 * (an arrival brake creeping the last few centimetres of a leg reads as standing, and used to
 * start the body swinging before the mob had actually stopped).
 */
public class SmoothBodyRotationControl<E extends Mob> extends BodyRotationControl {
    /** 0–1: fraction of remaining angle applied per tick while moving. */
    public float bodyLagMoving = 0.36F;
    /** 0–1: fraction of remaining angle applied per tick while standing. */
    public float bodyLagStill  = 0.08F;
    /** Hard cap in degrees per tick regardless of lag factor. */
    public float bodyMax       = 30.0F;
    /** Ticks the head must hold still before a standing mob starts bringing its body round. */
    public int headSettleTicks = 10;
    /** How far the head may drift, in degrees, and still count as holding still. */
    public float headSettleTolerance = 15.0F;
    /** Yaw rate (deg/tick) above which the mob counts as steering even while stationary. */
    public float steeringEpsilon = 0.05F;

    private final E entity;

    /** Head yaw the settle timer is measured against, and how long it has held within
     *  {@link #headSettleTolerance} of it. Reset whenever the mob moves, so every stop starts a
     *  fresh settle. */
    private float lastStableHeadRot;
    private int headStableTime;

    /** Last values computed inside {@link #follow}; read only when a {@link MotionProbe} sink is
     *  installed, so they cost two field writes per tick and nothing else. */
    private float probeDiff;
    private float probeMaxStep;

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
        float before = entity.yBodyRot;
        if (entity.isVehicle() && entity.getControllingPassenger() instanceof Player) {
            entity.yBodyRot = entity.getYRot();
            entity.yHeadRot = entity.getYRot();
            if (MotionProbe.active()) {
                probeBody("RIDDEN", before, entity.getYRot(), 0.0F, 0.0F, 1.0F, 0.0F);
            }
            return;
        }
        boolean travelling = isMoving();
        float steerRate = Mth.wrapDegrees(entity.getYRot() - entity.yRotO);
        if (travelling || Math.abs(steerRate) > this.steeringEpsilon) {
            entity.yBodyRot = follow(before, entity.getYRot(), steerRate, bodyLagMoving);
            entity.yHeadRot = Mth.rotateIfNecessary(entity.yHeadRot, entity.yBodyRot, entity.getMaxHeadYRot());
            this.lastStableHeadRot = entity.yHeadRot;
            this.headStableTime = 0;
            if (MotionProbe.active()) {
                probeBody(travelling ? "MOVING" : "STEERING", before, entity.getYRot(), steerRate,
                        probeDiff, bodyLagMoving, probeMaxStep);
            }
        } else {
            boolean settled = this.tickHeadSettle();
            float targetVel = Mth.wrapDegrees(entity.yHeadRot - entity.yHeadRotO);
            if (settled) {
                entity.yBodyRot = follow(before, entity.yHeadRot, targetVel, bodyLagStill);
            } else {
                // Holding: record the debt the follow will owe once the head settles, so the probe
                // still shows what is pending rather than a flat zero.
                this.probeDiff = Mth.degreesDifference(before, entity.yHeadRot);
                this.probeMaxStep = 0.0F;
            }
            // Vanilla clamps the head to the body in BOTH branches; dropping it here let a
            // standing mob's head run past its own neck limit (logged at 84° against a 75° cap)
            // and handed the body a debt larger than the model can ever justify.
            entity.yHeadRot = Mth.rotateIfNecessary(entity.yHeadRot, entity.yBodyRot, entity.getMaxHeadYRot());
            if (MotionProbe.active()) {
                probeBody(settled ? "STILL" : "SETTLE", before, entity.yHeadRot, targetVel,
                        probeDiff, settled ? bodyLagStill : 0.0F, probeMaxStep);
            }
        }
    }

    /** Advances the head-settle timer and reports whether the body may follow this tick. A head
     *  that moves more than {@link #headSettleTolerance} from its reference restarts the count
     *  from that new heading, so a continuous sweep never satisfies the gate however long it
     *  lasts — only an actual pause does. */
    private boolean tickHeadSettle() {
        if (Math.abs(Mth.degreesDifference(entity.yHeadRot, this.lastStableHeadRot))
                > this.headSettleTolerance) {
            this.headStableTime = 0;
            this.lastStableHeadRot = entity.yHeadRot;
            return false;
        }
        if (this.headStableTime <= this.headSettleTicks) {
            this.headStableTime++;
        }
        return this.headStableTime > this.headSettleTicks;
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
        this.probeDiff = diff;
        this.probeMaxStep = maxStep;
        return current + Mth.clamp(diff * factor, -maxStep, maxStep);
    }

    private boolean isMoving() {
        return travelSqr() > 1.0E-3;
    }

    /** Squared horizontal displacement over this tick — what {@link #isMoving()} reads. The
     *  threshold is raised well above vanilla's bare "any motion" detector (2.5E-7): that's too
     *  sensitive for picking which rotation source to follow, and sub-pixel physics settling
     *  (ground snapping, collision micro-corrections) was flipping it every other tick, making the
     *  body alternate between chasing yRot and yHeadRot — visible as constant trembling. */
    private double travelSqr() {
        double dx = entity.getX() - entity.xo;
        double dz = entity.getZ() - entity.zo;
        return dx * dx + dz * dz;
    }

    private void probeBody(String branch, float before, float target, float targetVel,
                           float diff, float factor, float maxStep) {
        MotionProbe.body(entity, new MotionProbe.Body(
                branch, entity.getYRot(), entity.yRotO, before, entity.yBodyRot,
                target, targetVel, diff, factor, maxStep,
                entity.yHeadRot, entity.yHeadRotO, travelSqr()));
    }
}
