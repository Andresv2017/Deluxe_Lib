package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * Implemented by a mob's {@code LivingEntityRenderer} to take full control of how a rider looks
 * while mounted, in place of vanilla's default "sit on top facing forward" passenger placement.
 * {@link RiderRenderEvents} discovers this by checking {@code instanceof} on the vehicle's
 * registered renderer — there is no separate registration step.
 */
@OnlyIn(Dist.CLIENT)
public interface RiderPoseHandler {

    /**
     * Called after the rider's own {@code HumanoidModel#setupAnim} has run, so bone values set
     * here overwrite vanilla's walk/idle pose rather than fight it.
     */
    <T extends LivingEntity> void applyRiderPose(@NotNull LivingEntity vehicle, @NotNull HumanoidModel<T> model, @NotNull T rider);

    /**
     * Called on the vehicle's own pose stack, already positioned/rotated for the current frame,
     * before the rider is drawn into it. Walk the vehicle's bone chain
     * ({@code part.translateAndRotate(poseStack)}) and translate to the seat point — the rider's
     * FEET land at wherever the origin ends up, standing upright and facing the vehicle's front.
     * Frame axes at that point: +Y is DOWN, +Z is toward the vehicle's TAIL. Do NOT add a Y-180
     * "flip" like other rider libraries need — {@link RiderPassengerLayer} already compensates
     * the nested render's flip, so any extra rotation here should only be for leaning poses.
     */
    <T extends LivingEntity> void applyRiderTransform(@NotNull T vehicle, @NotNull PoseStack poseStack);

    /**
     * Whether this handler wants to take over rendering for this specific passenger. Returning
     * {@code false} leaves that passenger on vanilla's default render path.
     */
    <T extends LivingEntity> boolean canApplyTo(@NotNull T vehicle, @NotNull T passenger);
}
