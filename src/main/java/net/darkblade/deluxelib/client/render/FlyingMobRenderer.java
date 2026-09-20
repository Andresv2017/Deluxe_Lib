package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.minecraft.client.model.EntityModel;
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

    @Override
    protected void setupRotations(@NotNull T entity, @NotNull PoseStack poseStack,
                                  float ageInTicks, float rotationYaw, float partialTicks) {
        super.setupRotations(entity, poseStack, ageInTicks, rotationYaw, partialTicks);
        float pitch = Mth.lerp(partialTicks, entity.prevFlightPitch, entity.flightPitch);
        float roll = Mth.lerp(partialTicks, entity.prevFlightRoll, entity.flightRoll);
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.mulPose(Axis.ZP.rotationDegrees(-roll));
    }
}
