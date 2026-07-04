package net.darkblade.deluxelib.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * A hit's origin as a full offset in the mob's local space (forward / side / height), rotated
 * by the body yaw into world space — so the strike is born where the weapon visually is (a
 * giant's axe hangs off its right hand) without reading any bone. Tune it with the particle
 * debug ({@link AttackHitbox#toggleDebug()}) while watching the animation.
 */
public record AttackAnchor(float forward, float side, float height) {

    public static @NotNull AttackAnchor of(float forward, float side, float height) {
        return new AttackAnchor(forward, side, height);
    }

    /**
     * Resolves the world-space origin. Uses {@link Vec3#directionFromRotation} for both axes so
     * the anchor and the sweep's facing share one convention. {@code side > 0} = left of the mob,
     * {@code side < 0} = right (confirm the sign visually with the hitbox debug).
     */
    public @NotNull Vec3 resolve(@NotNull LivingEntity entity) {
        float yaw = entity.getYRot();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, yaw);
        Vec3 left = Vec3.directionFromRotation(0.0F, yaw - 90.0F);
        return entity.position()
                .add(fwd.scale(this.forward))
                .add(left.scale(this.side))
                .add(0.0, this.height, 0.0);
    }
}
