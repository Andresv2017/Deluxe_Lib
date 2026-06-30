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
    private float turnSpeed       = 7.0F;
    private float combatTurnSpeed = 0.0F; // 0 = same as turnSpeed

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
        this.mob.setYRot(stepToward(this.mob.getYRot(), targetYaw, activeTurn));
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
                float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), this.wantedX, this.wantedZ);
                float activeTurn = this.mob.isAggressive() && this.combatTurnSpeed > 0
                        ? this.combatTurnSpeed : this.turnSpeed;
                this.mob.setYRot(stepToward(this.mob.getYRot(), targetYaw, activeTurn));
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
        this.mob.setYRot(stepToward(this.mob.getYRot(), facingYaw, activeTurn));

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

    private static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        return (float) (Mth.atan2(toZ - fromZ, toX - fromX) * (180.0 / Math.PI)) - 90.0F;
    }

    private static float stepToward(float current, float target, float maxStep) {
        return current + Mth.clamp(Mth.wrapDegrees(target - current), -maxStep, maxStep);
    }
}
