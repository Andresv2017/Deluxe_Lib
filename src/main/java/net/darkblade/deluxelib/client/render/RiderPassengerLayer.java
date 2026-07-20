package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

/**
 * Auto-attached by {@code RiderRenderEvents.ModEvents} to every renderer that implements
 * {@link RiderPoseHandler} (see {@link RiderRenderEvents}). Draws each qualifying passenger
 * manually, inside the vehicle's own render pass, using the handler's transform instead of
 * vanilla's default seat placement.
 *
 * <p>{@code RiderRenderEvents.ForgeEvents#onRenderPassengerPre} cancels the dispatcher's normal,
 * independent render of that same passenger so it isn't drawn twice; see {@link RiderRenderState}
 * for how the two are kept in sync.
 */
@OnlyIn(Dist.CLIENT)
public final class RiderPassengerLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final RenderLayerParent<T, M> parent;

    public RiderPassengerLayer(@NotNull RenderLayerParent<T, M> parent) {
        super(parent);
        this.parent = parent;
    }

    @Override
    public void render(@NotNull PoseStack poseStack, @NotNull MultiBufferSource buffer, int packedLight,
                        @NotNull T vehicle, float limbSwing, float limbSwingAmount, float partialTick,
                        float ageInTicks, float netHeadYaw, float headPitch) {
        if (!(this.parent instanceof RiderPoseHandler handler)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        for (Entity passenger : vehicle.getPassengers()) {
            if (!(passenger instanceof LivingEntity rider) || !handler.canApplyTo(vehicle, rider)) {
                continue;
            }
            // The local player's own body is never drawn by vanilla's normal per-entity pass while
            // in first person (the camera entity is skipped there) — this manual nested render is
            // the only thing that would otherwise put it on screen anyway, right in front of the
            // camera. Skip it here so first person is left exactly as if this whole pipeline didn't
            // exist; other clients watching this rider are unaffected, since camera mode is local.
            if (rider == mc.player && mc.options.getCameraType().isFirstPerson()) {
                continue;
            }

            EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
            EntityRenderer<? super LivingEntity> riderRenderer = dispatcher.getRenderer(rider);

            poseStack.pushPose();
            handler.applyRiderTransform(vehicle, poseStack);
            if (rider == mc.player) {
                RiderPoseTuner.apply(poseStack);
            }
            // riderRenderer.render() below is EntityRenderer#render()'s full body, which itself
            // does its own poseStack.scale(-1, -1, 1) — the standard flip every LivingEntityRenderer
            // applies once per call. We're invoking it a second time nested inside the vehicle's own
            // (already-flipped) render pass, so without undoing that first flip here, the two would
            // cancel out and the rider would draw net-unflipped: upside down and mirrored.
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            RiderRenderState.markPending(rider.getUUID());
            try {
                riderRenderer.render(rider, 0.0F, partialTick, poseStack, buffer, packedLight);
            } catch (Throwable t) {
                LOGGER.error("Failed to render rider {} on vehicle {}", rider, vehicle, t);
            } finally {
                poseStack.popPose();
            }
        }
    }
}
