package net.darkblade.deluxelib.entity.ai.rotation;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.BodyRotationControl;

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
        if (isMoving()) {
            entity.yBodyRot = approach(entity.yBodyRot, entity.getYRot(), bodyLagMoving, bodyMax);
            entity.yHeadRot = Mth.rotateIfNecessary(entity.yHeadRot, entity.yBodyRot, entity.getMaxHeadYRot());
        } else {
            entity.yBodyRot = approach(entity.yBodyRot, entity.yHeadRot, bodyLagStill, bodyMax);
        }
    }

    private float approach(float current, float target, float factor, float maxDelta) {
        float diff = Mth.clamp(Mth.degreesDifference(current, target), -maxDelta, maxDelta);
        return current + diff * factor;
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
