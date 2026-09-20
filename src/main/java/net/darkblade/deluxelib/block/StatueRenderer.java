package net.darkblade.deluxelib.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws a placed statue: the authored resting pose, turned to face the block's facing.
 *
 * <p>Two shape differences from the 26.1 branch, both because the render pipeline it targets does
 * not exist here. It splits the work across {@code createRenderState}/{@code extractRenderState}/
 * {@code submit} and carries a {@code StatueRenderState}; 1.20.1's {@link BlockEntityRenderer} has
 * one {@code render} that receives the block entity, so D2 applies and the state is gone — every
 * value it carried is read straight off the block entity here. And it submits through a
 * {@code SubmitNodeCollector}; here the model draws into a {@link MultiBufferSource} buffer
 * directly.
 *
 * <p>Models are baked lazily and cached per config rather than per block entity: a world can hold
 * many statues of the same type, and they all share one mesh and one pose.
 */
@OnlyIn(Dist.CLIENT)
public class StatueRenderer implements BlockEntityRenderer<StatueBlockEntity> {

    private final BlockEntityRendererProvider.Context context;
    private final Map<StatueConfig, StatueModel> models = new HashMap<>();

    public StatueRenderer(BlockEntityRendererProvider.Context context) {
        this.context = context;
    }

    private StatueModel modelFor(StatueConfig config) {
        return this.models.computeIfAbsent(config, c -> new StatueModel(this.context.bakeLayer(c.modelLayer())));
    }

    @Override
    public void render(@NotNull StatueBlockEntity blockEntity, float partialTick, @NotNull PoseStack poseStack,
                       @NotNull MultiBufferSource buffer, int packedLight, int packedOverlay) {
        StatueConfig config = StatueRegistry.configFor(blockEntity.statueType());
        if (config == null) {
            return;
        }
        StatueModel model = modelFor(config);
        model.applyRestingPose(config.restingPose());

        Direction facing = blockEntity.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);

        poseStack.pushPose();
        poseStack.translate(StatueTuner.x(config), StatueTuner.y(config), StatueTuner.z(config));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - facing.toYRot()));
        // Into model space (Y down), which is what entity models are authored in.
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        float scale = StatueTuner.scale(config);
        poseStack.scale(scale, scale, scale);

        // entityCutout, not entitySolid: the latter ignores the texture's alpha, so transparent
        // pixels stored as black RGB would render as solid black instead of being discarded.
        // NoCull, and this DIVERGES from 26.1, which culls here.
        //
        // A statue and its living counterpart are the same baked model drawn down two paths, and
        // LivingEntityRenderer picks entityCutoutNoCull for the living one. Culling only the statue
        // makes every zero-thickness box in the model vanish from one side — for the copper owl that
        // is both wings, the tail, both eyes, both brows and both legs, so the statue loses its
        // silhouette from the front while keeping it from behind.
        //
        // 26.1 has the same asymmetry; this is a fix, not a port artefact.
        model.renderToBuffer(poseStack, buffer.getBuffer(RenderType.entityCutoutNoCull(config.texture())),
                packedLight, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
        poseStack.popPose();
    }
}
