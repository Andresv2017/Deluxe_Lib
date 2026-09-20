package net.darkblade.deluxelib.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

/**
 * A baked statue mesh, held in the shape 1.20.1's animation helpers expect.
 *
 * <p>26.1 wraps the baked layer in {@code Model.Simple}, a type that does not exist here, and drives
 * its resting pose through {@code KeyframeBlender.apply(ModelPart, AnimationDefinition, …)}. This
 * branch's {@code KeyframeBlender} has a different job — it blends a list of live samples for an
 * animated mob — and takes a {@link HierarchicalModel}. A statue needs neither: it holds one static
 * authored pose forever. So this wraps the root in the minimal {@link HierarchicalModel} vanilla's
 * own {@link KeyframeAnimations} accepts, and applies that pose at time zero.
 *
 * <p>Generic over {@link Entity} only because {@link HierarchicalModel} demands an entity type; no
 * entity is ever passed, and {@link #setupAnim} is deliberately empty — a statue has no per-frame
 * animation to set up.
 */
@OnlyIn(Dist.CLIENT)
public final class StatueModel extends HierarchicalModel<Entity> {

    private final ModelPart root;
    private final Vector3f scratch = new Vector3f();

    public StatueModel(@NotNull ModelPart root) {
        this.root = root;
    }

    @Override
    public @NotNull ModelPart root() {
        return this.root;
    }

    /** Puts every bone back where the layer definition left it, then applies the authored pose. */
    public void applyRestingPose(net.minecraft.client.animation.AnimationDefinition pose) {
        this.root.getAllParts().forEach(ModelPart::resetPose);
        KeyframeAnimations.animate(this, pose, 0L, 1.0F, this.scratch);
    }

    @Override
    public void setupAnim(@NotNull Entity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                          float netHeadYaw, float headPitch) {
        // A statue never animates per frame; its pose is set once in applyRestingPose.
    }

    @Override
    public void renderToBuffer(@NotNull PoseStack poseStack, @NotNull VertexConsumer buffer, int packedLight,
                               int packedOverlay, float red, float green, float blue, float alpha) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, red, green, blue, alpha);
    }
}
