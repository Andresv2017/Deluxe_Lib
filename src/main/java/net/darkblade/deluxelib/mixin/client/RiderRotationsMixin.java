package net.darkblade.deluxelib.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.darkblade.deluxelib.client.render.RiderPoseHandler;
import net.darkblade.deluxelib.client.render.RiderRotationEvent;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Posts {@link RiderRotationEvent} at the head of every {@code LivingEntityRenderer#setupRotations}
 * call and cancels the method when the event comes back cancelled — i.e. when the ridden vehicle's
 * renderer is an {@link RiderPoseHandler} that claims this
 * passenger. That suppresses vanilla's own yaw/lean rotation setup so
 * {@link RiderPoseHandler#applyRiderTransform} is the only
 * thing orienting the rider.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(LivingEntityRenderer.class)
public abstract class RiderRotationsMixin<T extends LivingEntity, M extends EntityModel<T>>
        extends EntityRenderer<T> implements RenderLayerParent<T, M> {

    protected RiderRotationsMixin(@NotNull EntityRendererProvider.Context context) {
        super(context);
    }

    // remap = false: the refmap tries to translate "setupRotations" to its SRG name (m_7523_) and
    // search for THAT instead, but once this mixin loads from a dependency jar in another project's
    // dev environment, that translated name doesn't match anything (Forge always presents official/
    // Mojang names to mods, dev or not) and the injection fails outright — this is the same class of
    // bug LivingEntityRendererMixin works around with require = 0. Matching the literal name directly
    // sidesteps the broken translation instead of just tolerating its failure.
    @Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true, remap = false)
    private void deluxelib$onSetupRotations(@NotNull T entity, @NotNull PoseStack poseStack, float ageInTicks,
                                             float rotationYaw, float partialTicks, @NotNull CallbackInfo ci) {
        RiderRotationEvent<T> event = new RiderRotationEvent<>(entity, this.getModel(), poseStack);
        MinecraftForge.EVENT_BUS.post(event);
        if (event.isCanceled()) {
            ci.cancel();
        }
    }
}
