package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * MobRenderer that applies {@link AbstractFlyingEntity#flightPitch} / {@code flightRoll} to the
 * whole model: nose-up/nose-down when climbing or diving, banking roll when turning. Rotating
 * the pose stack here (instead of a bone in the model) keeps the flight lean independent of the
 * keyframe animations, so authored poses never fight the physics-driven tilt.
 *
 * <p>The lean turns about a pivot {@link #getTiltPivotHeight} blocks above the feet, roughly
 * the middle of the body. Turning about the feet swung the whole creature sideways like a
 * pendulum on every bank instead of rolling it about itself.
 *
 * <p>Extend this instead of {@code MobRenderer} for any {@link AbstractFlyingEntity} (only
 * {@code getTextureLocation} is left to implement). If an axis looks inverted for a particular
 * rig, override {@link #setupRotations} and flip the sign.
 *
 * <p>Extends {@link CustomMobRenderer} so the vanilla 90° death-flip stays off: authored death
 * variants (ground deaths, the falling→impact chain) own the corpse pose, and the flip would
 * rotate the model sideways into the ground on top of them.
 */
@OnlyIn(Dist.CLIENT)
public abstract class FlyingMobRenderer<T extends AbstractFlyingEntity, M extends EntityModel<T>>
        extends CustomMobRenderer<T, M> {

    public FlyingMobRenderer(EntityRendererProvider.Context context, M model, float shadowRadius) {
        super(context, model, shadowRadius);
    }

    /**
     * Blocks above the feet about which the flight lean turns. Default: half the hitbox height.
     * Override when the body sits elsewhere in the flight pose (the cormorant's is 0.6); 0
     * turns about the feet, as before this pivot existed.
     */
    protected float getTiltPivotHeight(T entity) {
        return entity.getBbHeight() * 0.5F;
    }

    @Override
    public void render(@NotNull T entity, float entityYaw, float partialTicks, @NotNull PoseStack poseStack,
                       @NotNull MultiBufferSource buffer, int packedLight) {
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
        if (FlightTiltProbe.isActive()) {
            FlightTiltProbe.sample(entity, getModel(), getTiltPivotHeight(entity), partialTicks);
        }
    }

    @Override
    protected void setupRotations(@NotNull T entity, @NotNull PoseStack poseStack,
                                  float ageInTicks, float rotationYaw, float partialTicks) {
        super.setupRotations(entity, poseStack, ageInTicks, rotationYaw, partialTicks);
        float pitch = Mth.lerp(partialTicks, entity.prevFlightPitch, entity.flightPitch);
        float roll = Mth.lerp(partialTicks, entity.prevFlightRoll, entity.flightRoll);
        if (pitch == 0.0F && roll == 0.0F) {
            return;
        }
        float pivot = getTiltPivotHeight(entity);
        poseStack.translate(0.0F, pivot, 0.0F);
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.mulPose(Axis.ZP.rotationDegrees(-roll));
        poseStack.translate(0.0F, -pivot, 0.0F);
    }
}
