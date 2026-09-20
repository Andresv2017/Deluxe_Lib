package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.NotNull;

/**
 * Fired from {@link net.darkblade.deluxelib.mixin.client.RiderRotationsMixin} at the head of every
 * {@code LivingEntityRenderer#setupRotations} call. Cancelling it skips vanilla's own yaw/lean
 * rotation setup for that entity, so an {@link RiderPoseHandler}'s
 * {@link RiderPoseHandler#applyRiderTransform} is the only thing orienting a handled rider.
 */
@OnlyIn(Dist.CLIENT)
@Cancelable
public class RiderRotationEvent<T extends LivingEntity> extends Event {
    public final T entity;
    public final EntityModel<T> model;
    public final PoseStack poseStack;

    public RiderRotationEvent(@NotNull T entity, @NotNull EntityModel<T> model, @NotNull PoseStack poseStack) {
        this.entity = entity;
        this.model = model;
        this.poseStack = poseStack;
    }
}
