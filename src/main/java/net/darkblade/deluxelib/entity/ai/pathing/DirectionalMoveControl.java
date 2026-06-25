package net.darkblade.deluxelib.entity.ai.pathing;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import org.jetbrains.annotations.NotNull;

public class DirectionalMoveControl<T extends Mob> extends MoveControl {
    private float turnSpeed       = 7.0F;
    private float combatTurnSpeed = 0.0F; // 0 = same as turnSpeed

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

    @Override
    public void tick() {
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
                // Normal movement: face waypoint, scale speed by alignment angle
                float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), this.wantedX, this.wantedZ);
                float activeTurn = this.mob.isAggressive() && this.combatTurnSpeed > 0
                        ? this.combatTurnSpeed : this.turnSpeed;
                float newYaw = stepToward(this.mob.getYRot(), targetYaw, activeTurn);
                this.mob.setYRot(newYaw);
                float angleDiff = Math.abs(Mth.wrapDegrees(targetYaw - newYaw));
                float speedFactor = Mth.clamp(1.0F - angleDiff / 90.0F, 0.0F, 1.0F);
                double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                this.mob.setSpeed((float) (this.speedModifier * baseSpeed * speedFactor));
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

    private static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        return (float) (Mth.atan2(toZ - fromZ, toX - fromX) * (180.0 / Math.PI)) - 90.0F;
    }

    private static float stepToward(float current, float target, float maxStep) {
        return current + Mth.clamp(Mth.wrapDegrees(target - current), -maxStep, maxStep);
    }
}
