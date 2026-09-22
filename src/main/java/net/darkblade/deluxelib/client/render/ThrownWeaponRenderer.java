package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.darkblade.deluxelib.entity.projectile.ThrownWeapon;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * Renderer for any {@link ThrownWeapon}, mirroring vanilla's {@code ThrownTridentRenderer}: static
 * geometry rotated to face its flight direction, with the enchantment foil folded in. Supply the
 * baked layer and texture at construction:
 *
 * <pre>{@code
 * event.registerEntityRenderer(MY_SPEAR.get(),
 *         ctx -> new ThrownWeaponRenderer<>(ctx, MySpearModel.LAYER_LOCATION, MY_TEXTURE));
 * }</pre>
 *
 * <p>Uses {@code entityCutoutNoCull} rather than {@code entitySolid}, and that is not incidental: the
 * latter ignores the texture's alpha channel entirely, so transparent pixels around a blade (stored
 * as black RGB) render as solid black instead of being discarded. And no-cull, not plain
 * {@code entityCutout}: 26.1's {@code entityCutout} pipeline is built {@code withCull(false)}, while
 * 1.20.1's culls — so zero-thickness blade planes would vanish from one side.
 *
 * <p>Two differences from the 26.1 branch, both because the render pipeline it targets does not
 * exist here. It submits two ordered passes — base geometry, then a separate foil model — through a
 * {@code SubmitNodeCollector}; 1.20.1 has {@link ItemRenderer#getFoilBufferDirect}, which wraps both
 * in one vertex consumer, so there is one pass. And it wraps the baked layer in a {@code
 * Model.Simple}, a type added later; here {@code bakeLayer} already yields a {@link ModelPart} that
 * draws itself, so no wrapper is needed.
 */
@OnlyIn(Dist.CLIENT)
public class ThrownWeaponRenderer<T extends ThrownWeapon> extends EntityRenderer<T> {

    private final ModelPart model;
    private final ResourceLocation texture;

    public ThrownWeaponRenderer(EntityRendererProvider.Context context, ModelLayerLocation layer,
                                ResourceLocation texture) {
        super(context);
        this.model = context.bakeLayer(layer);
        this.texture = texture;
    }

    @Override
    public void render(@NotNull T entity, float entityYaw, float partialTicks, @NotNull PoseStack poseStack,
                       @NotNull MultiBufferSource buffer, int packedLight) {
        poseStack.pushPose();
        // Interpolated from the previous tick's rotation, as vanilla's trident renderer does: the
        // entity's own getYRot() alone would make a fast weapon visibly step once per tick.
        poseStack.mulPose(Axis.YP.rotationDegrees(Mth.lerp(partialTicks, entity.yRotO, entity.getYRot()) - 90.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(partialTicks, entity.xRotO, entity.getXRot()) + 90.0F));

        VertexConsumer consumer = ItemRenderer.getFoilBufferDirect(
                buffer, RenderType.entityCutoutNoCull(this.texture), false, entity.isFoil());
        this.model.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull T entity) {
        return this.texture;
    }
}
