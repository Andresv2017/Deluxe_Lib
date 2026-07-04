package net.darkblade.deluxelib.entity.ai.pathing;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.control.MoveControl;

/**
 * {@link FlyingMoveControl} with a configurable body-yaw turn rate. Vanilla hard-codes
 * 90°/tick, which whips the whole body around within 1-2 ticks whenever the path target
 * changes — acceptable for bees, jarring for large winged creatures. Capping the per-tick
 * turn makes the mob carve smooth arcs toward new targets, and a banking-roll system (e.g.
 * {@code AbstractFlyingEntity#tickRotation}) reads the slower sustained yaw delta as a
 * natural lean into the turn instead of a blip.
 */
public class SmoothFlyingMoveControl extends FlyingMoveControl {
    // Parent keeps maxTurn/hoversInPlace private, so the overridden tick needs local copies.
    private final int maxPitchTurn;
    private final boolean hoversInPlace;
    private final float maxYawTurnPerTick;

    public SmoothFlyingMoveControl(Mob mob, int maxPitchTurn, boolean hoversInPlace, float maxYawTurnPerTick) {
        super(mob, maxPitchTurn, hoversInPlace);
        this.maxPitchTurn = maxPitchTurn;
        this.hoversInPlace = hoversInPlace;
        this.maxYawTurnPerTick = maxYawTurnPerTick;
    }

    /** Mirror of {@link FlyingMoveControl#tick()} with the yaw rotlerp cap made configurable. */
    @Override
    public void tick() {
        if (this.operation == MoveControl.Operation.MOVE_TO) {
            this.operation = MoveControl.Operation.WAIT;
            this.mob.setNoGravity(true);
            double dx = this.wantedX - this.mob.getX();
            double dy = this.wantedY - this.mob.getY();
            double dz = this.wantedZ - this.mob.getZ();
            double distSqr = dx * dx + dy * dy + dz * dz;
            if (distSqr < 2.5000003E-7F) {
                this.mob.setYya(0.0F);
                this.mob.setZza(0.0F);
                return;
            }
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180F / (float) Math.PI)) - 90.0F;
            this.mob.setYRot(this.rotlerp(this.mob.getYRot(), targetYaw, this.maxYawTurnPerTick));
            float speed = this.mob.onGround()
                    ? (float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED))
                    : (float) (this.speedModifier * this.mob.getAttributeValue(Attributes.FLYING_SPEED));
            this.mob.setSpeed(speed);
            double horiz = Math.sqrt(dx * dx + dz * dz);
            if (Math.abs(dy) > 1.0E-5F || Math.abs(horiz) > 1.0E-5F) {
                float targetPitch = (float) (-(Mth.atan2(dy, horiz) * (180F / (float) Math.PI)));
                this.mob.setXRot(this.rotlerp(this.mob.getXRot(), targetPitch, (float) this.maxPitchTurn));
                this.mob.setYya(dy > 0.0D ? speed : -speed);
            }
        } else {
            if (!this.hoversInPlace) {
                this.mob.setNoGravity(false);
            }
            this.mob.setYya(0.0F);
            this.mob.setZza(0.0F);
        }
    }
}
