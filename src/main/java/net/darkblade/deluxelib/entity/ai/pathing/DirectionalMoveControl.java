package net.darkblade.deluxelib.entity.ai.pathing;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class DirectionalMoveControl<T extends Mob> extends MoveControl {
    /** Proportional-turn gain: each tick the yaw closes this fraction of the remaining error
     *  (capped by the active turn speed). Fast when far off target, easing out as it aligns —
     *  never a constant-rate grind, never a snap. */
    private static final float TURN_GAIN = 0.35F;

    private float turnSpeed       = 7.0F;
    private float combatTurnSpeed = 0.0F; // 0 = same as turnSpeed
    /** Within this distance of a live attack target (with line of sight), the body faces the
     *  TARGET instead of the current path waypoint. Path nodes are rounded to block centres and
     *  almost never line up exactly with the target, so without this a melee mob arrives at
     *  strike range facing a few degrees off — enough for narrow thrust hitboxes to whiff on a
     *  stationary player. 0 disables. */
    private double faceLockRadius = 4.0;

    /** When set, body yaw faces this entity directly instead of the move waypoint, while still
     *  travelling toward the waypoint sideways. Used for combat strafing/orbiting. */
    private LivingEntity strafeFacing = null;

    public DirectionalMoveControl(@NotNull T mob) {
        super(mob);
    }

    public @NotNull DirectionalMoveControl<T> setTurnSpeed(float degreesPerTick) {
        this.turnSpeed = degreesPerTick;
        return this;
    }

    /** Faster turn speed used when mob.isAggressive() is true. 0 = same as turnSpeed. */
    public @NotNull DirectionalMoveControl<T> setCombatTurnSpeed(float degreesPerTick) {
        this.combatTurnSpeed = degreesPerTick;
        return this;
    }

    /** @see #faceLockRadius */
    public @NotNull DirectionalMoveControl<T> setFaceLockRadius(double blocks) {
        this.faceLockRadius = blocks;
        return this;
    }

    /** True when the body yaw is within {@code toleranceDegrees} of pointing at {@code target}.
     *  Attack goals gate narrow strikes on this so a thrust never fires misaligned. */
    public boolean isFacing(@NotNull LivingEntity target, float toleranceDegrees) {
        float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), target.getX(), target.getZ());
        return Math.abs(Mth.wrapDegrees(targetYaw - this.mob.getYRot())) <= toleranceDegrees;
    }

    /** Non-null = strafe mode: body keeps facing {@code target} while the mob travels sideways
     *  toward whatever waypoint navigation set. Null = normal forward-facing movement. */
    public void setStrafeFacing(@Nullable LivingEntity target) {
        this.strafeFacing = target;
    }

    /** Turns the body toward {@code target} at the controller's turn speed, independent of any
     *  pending move waypoint. Safe to call every tick even while stationary — keeps yRot in sync
     *  with where the mob is actually looking, so body-rotation logic that follows yRot while
     *  moving and yHeadRot while still doesn't fight itself between the two. */
    public void faceTarget(@NotNull LivingEntity target) {
        float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), target.getX(), target.getZ());
        float activeTurn = this.mob.isAggressive() && this.combatTurnSpeed > 0 ? this.combatTurnSpeed : this.turnSpeed;
        this.mob.setYRot(turnToward(this.mob.getYRot(), targetYaw, activeTurn));
    }

    @Override
    public void tick() {
        if (this.strafeFacing != null && this.operation == Operation.MOVE_TO) {
            this.tickStrafe();
            return;
        }
        if (this.operation == Operation.MOVE_TO) {
            double dx = this.wantedX - this.mob.getX();
            double dz = this.wantedZ - this.mob.getZ();
            double dy = this.wantedY - this.mob.getY();
            double distSqr   = dx * dx + dz * dz;           // horizontal only — used for turning
            double dist3DSqr = distSqr + dy * dy;            // 3D — used for "arrived" check

            if (dist3DSqr < 2.5E-7) {                        // vanilla arrived threshold
                this.mob.setSpeed(0.0F);
                this.operation = Operation.WAIT;
                return;
            }

            if (distSqr > 1e-7) {
                // Face the waypoint and hold constant speed — matching vanilla MoveControl rather
                // than scaling speed by alignment. Path nodes always have small kinks tick to tick;
                // penalizing speed while turning toward them is what produced the stutter-step
                // zigzag (turn, slow down, turn, slow down). A fast enough turn rate absorbs those
                // kinks before they're visible, so the speed penalty was never actually needed.
                // Combat face-lock: close to a visible target, steer at the TARGET, not the
                // waypoint — locomotion follows the body yaw, so this doubles as the final
                // approach correction that lines narrow melee hitboxes up with the victim.
                LivingEntity lock = combatFaceLock();
                float targetYaw = lock != null
                        ? yawTo(this.mob.getX(), this.mob.getZ(), lock.getX(), lock.getZ())
                        : yawTo(this.mob.getX(), this.mob.getZ(), this.wantedX, this.wantedZ);
                float activeTurn = this.mob.isAggressive() && this.combatTurnSpeed > 0
                        ? this.combatTurnSpeed : this.turnSpeed;
                this.mob.setYRot(turnToward(this.mob.getYRot(), targetYaw, activeTurn));
                double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                this.mob.setSpeed((float) (this.speedModifier * baseSpeed));
            } else {
                // Horizontally aligned with waypoint but Y still pending (e.g. climbing a step) —
                // keep full speed so the vanilla step-up physics can push the entity up.
                double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                this.mob.setSpeed((float) (this.speedModifier * baseSpeed));
            }

            if (this.mob.getNavigation().isDone()) {
                this.mob.setSpeed(0.0F);
                this.operation = Operation.WAIT;
            }
        } else {
            this.mob.setSpeed(0.0F);
        }
    }

    /** Body faces {@link #strafeFacing} directly; horizontal velocity is driven straight at the
     *  waypoint regardless of facing, so the mob can sidestep without turning away from its target. */
    private void tickStrafe() {
        double dx = this.wantedX - this.mob.getX();
        double dz = this.wantedZ - this.mob.getZ();
        double dy = this.wantedY - this.mob.getY();
        double distSqr   = dx * dx + dz * dz;
        double dist3DSqr = distSqr + dy * dy;

        Vec3 motion = this.mob.getDeltaMovement();

        if (dist3DSqr < 2.5E-7) {
            this.mob.setDeltaMovement(0.0, motion.y, 0.0);
            this.operation = Operation.WAIT;
            return;
        }

        float facingYaw = yawTo(this.mob.getX(), this.mob.getZ(), this.strafeFacing.getX(), this.strafeFacing.getZ());
        float activeTurn = this.mob.isAggressive() && this.combatTurnSpeed > 0 ? this.combatTurnSpeed : this.turnSpeed;
        this.mob.setYRot(turnToward(this.mob.getYRot(), facingYaw, activeTurn));

        double dist = Math.sqrt(distSqr);
        if (dist > 1.0E-4) {
            double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED) * this.speedModifier;
            double vx = dx / dist * baseSpeed;
            double vz = dz / dist * baseSpeed;
            this.mob.setDeltaMovement(vx, motion.y, vz);
        }

        if (this.mob.getNavigation().isDone()) {
            this.mob.setDeltaMovement(0.0, motion.y, 0.0);
            this.operation = Operation.WAIT;
        }
    }

    /** The entity the body should steer at instead of the waypoint, or null when face-lock
     *  doesn't apply (disabled, no live target, out of range, or no line of sight — the LoS
     *  gate keeps the mob following its path around obstacles instead of hugging a wall). */
    private @Nullable LivingEntity combatFaceLock() {
        if (this.faceLockRadius <= 0) return null;
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive()) return null;
        if (this.mob.distanceToSqr(target) > this.faceLockRadius * this.faceLockRadius) return null;
        if (!this.mob.getSensing().hasLineOfSight(target)) return null;
        return target;
    }

    private static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        return (float) (Mth.atan2(toZ - fromZ, toX - fromX) * (180.0 / Math.PI)) - 90.0F;
    }

    /** P-controller turn: closes {@link #TURN_GAIN} of the remaining error per tick, hard-capped
     *  at {@code maxStep}. Converges exponentially — quick from far off, settling gently near
     *  zero — which reads natural in animation and can never overshoot or snap. */
    private static float turnToward(float current, float target, float maxStep) {
        float error = Mth.wrapDegrees(target - current);
        return current + Mth.clamp(error * TURN_GAIN, -maxStep, maxStep);
    }
}
