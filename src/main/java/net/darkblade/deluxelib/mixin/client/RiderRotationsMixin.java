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

    // remap defaults to true (do NOT set it false): the refmap bakes setupRotations -> its SRG name
    // (m_7523_), which resolves natively in production and is translated back to Mojang names in a
    // consuming project's dev environment via `mixin.env.remapRefMap=true` +
    // `mixin.env.refMapRemappingFile` (createSrgToMcp output) on BOTH its client and server run
    // configs. remap=false matched the literal "setupRotations" in dev but silently no-op'd in
    // production, so rider rotation overrides never applied outside dev — same failure as
    // HumanoidModelMixin.
    //
    // require = 0: separate concern from remap — mods that heavily rewrite entity model/rendering
    // (e.g. Entity Model Features) can make this injection point unresolvable in their presence,
    // confirmed in the wild as a hard crash (InvalidInjectionException: could not find any targets
    // matching 'setupRotations') that took down the whole game over a cosmetic feature. Soft-failing
    // means rider rotation overrides just don't apply for affected players instead of the game
    // refusing to start.
    @Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true, require = 0)
    private void deluxelib$onSetupRotations(@NotNull T entity, @NotNull PoseStack poseStack, float ageInTicks,
                                             float rotationYaw, float partialTicks, @NotNull CallbackInfo ci) {
        RiderRotationEvent<T> event = new RiderRotationEvent<>(entity, this.getModel(), poseStack);
        MinecraftForge.EVENT_BUS.post(event);
        if (event.isCanceled()) {
            ci.cancel();
        }
    }
}
